"""Offline regression checks for publishing boundaries; never contacts Telegram/GitHub."""

from email import policy
from email.parser import BytesParser
import io
import json
import os
import subprocess
from pathlib import Path
import tempfile
import unittest
from unittest.mock import MagicMock, call, patch
import urllib.error

import telegram_ci

class TelegramTests(unittest.TestCase):
    package_names = (
        "nngGram-1.0.0-windows-x64.zip", "nngGram-1.0.0-windows-x64.msi",
        "nngGram-1.0.0-linux-x64.deb", "nngGram-1.0.0-macos-arm64.dmg", "nngGram-1.0.0-macos-x64.dmg",
    )

    def setUp(self):
        self.info = {
            "projectName": "澎湃记", "runNumber": "42", "versionName": "1.0.0", "branch": "master",
            "commit": "a" * 40, "commitMessage": "<b>用户 & 提交</b> " + "😀" * 700,
            "runUrl": "https://github.com/test/repo/actions/runs/42",
        }
        self.bot_credentials = {"TELEGRAM_BOT_TOKEN": "test-token", "TELEGRAM_CHAT_ID": "@test"}

    def stage_packages(self, root):
        windows, posix = Path(root) / "Windows packages", Path(root) / "POSIX packages"
        windows.mkdir()
        posix.mkdir()
        paths = [directory / filename for directory, filename in zip([windows] * 2 + [posix] * 3, self.package_names)]
        metadata = {**self.info, "artifacts": {
            "zip": {"file": paths[0].name}, "installer": {"file": paths[1].name},
        }}
        (windows / "build-info.json").write_text(json.dumps(metadata), encoding="utf-8")
        (windows / "payload-sha256.json").write_text("[]", encoding="utf-8")
        for path in paths:
            path.write_bytes(b"synthetic package")
        for path in paths[2:]:
            path.with_suffix(f"{path.suffix}.sha256").write_text("synthetic checksum", encoding="utf-8")
        return windows, posix, paths

    def test_caption_escapes_untrusted_commit_text(self):
        text = telegram_ci.caption(self.info)
        self.assertIn("&lt;b&gt;用户 &amp; 提交&lt;/b&gt;", text)
        self.assertLess(len(text.encode("utf-16-le")) // 2, 1024)

    def test_message_template_keeps_layout_and_accepts_other_project_names(self):
        with patch.dict(os.environ, {"TELEGRAM_CHAT_ID": "@test"}):
            info = {**self.info, "projectName": "模组 <CI> & 测试", "commitMessage": "修复采样"}
            fields = telegram_ci.notification_fields(info)
        self.assertEqual(fields["caption"], (
            "<b>模组 &lt;CI&gt; &amp; 测试 | CI Build #42</b>\n"
            "Version: 1.0.0\nBranch: master\nCommit: <code>aaaaaaa</code>\n\n"
            "Commit message:\n<pre>修复采样</pre>"
        ))
        self.assertEqual(json.loads(fields["reply_markup"])["inline_keyboard"], [[
            {"text": "下载 Actions 产物", "url": f"{self.info['runUrl']}#artifacts"},
            {"text": "构建详情", "url": self.info["runUrl"]},
        ]])

    def test_chat_id_accepts_ids_and_normalizes_public_channel_links(self):
        for value, expected in (
            ("@channel_name", "@channel_name"), (" -1001234567890\n", "-1001234567890"),
            ("123456789", "123456789"), ("https://t.me/channel_name", "@channel_name"),
            ("t.me/channel_name/", "@channel_name"), ("https://telegram.me/channel_name", "@channel_name"),
        ):
            with self.subTest(value=value), patch.dict(os.environ, {
                "TELEGRAM_BOT_TOKEN": "test-token", "TELEGRAM_CHAT_ID": value,
                "TELEGRAM_API_ID": "", "TELEGRAM_API_HASH": "",
            }):
                self.assertEqual(telegram_ci.validate_config(), "cloud")
                fields = telegram_ci.notification_fields(self.info)
                self.assertEqual(fields["chat_id"], expected)

    def test_chat_id_rejects_display_names_and_invite_links_without_echoing_them(self):
        for value in ("我的构建频道", "https://t.me/+PRIVATE_INVITE", "https://t.me/joinchat/PRIVATE_INVITE",
                      "https://t.me/c/1234567890/42", "https://example.com/channel_name", "channel_name"):
            with self.subTest(value=value), patch.dict(os.environ, {
                "TELEGRAM_BOT_TOKEN": "test-token", "TELEGRAM_CHAT_ID": value,
            }), patch.object(telegram_ci, "api_call") as api:
                with self.assertRaisesRegex(ValueError, "TELEGRAM_CHAT_ID") as captured:
                    telegram_ci.validate_config()
                self.assertNotIn(value, str(captured.exception))
                api.assert_not_called()

    def test_http_400_reports_the_known_cause_without_exposing_the_response(self):
        for description, hint in (
            ("Bad Request: chat not found", "destination chat not found"),
            ("Bad Request: not enough rights to send text messages to the chat", "bot cannot post"),
            ("Bad Request: can't parse entities", "HTML caption"),
            ("Bad Request: caption is too long", "message length"),
            ("Bad Request: BUTTON_URL_INVALID", "rejected a URL"),
        ):
            token = "DO_NOT_LOG_THIS_TOKEN"
            raw_description = description + " " + token
            body = json.dumps({"ok": False, "error_code": 400, "description": raw_description}).encode()
            error = urllib.error.HTTPError(
                f"https://api.telegram.org/bot{token}/sendDocument", 400, raw_description, {}, io.BytesIO(body)
            )
            opener = MagicMock()
            opener.open.side_effect = error
            with self.subTest(description=description), \
                    patch.object(telegram_ci.urllib.request, "build_opener", return_value=opener):
                with self.assertRaises(telegram_ci.TelegramAPIError) as captured:
                    telegram_ci.api_call(token, "sendDocument", endpoint=telegram_ci.CLOUD_API)
            self.assertIn(hint, str(captured.exception))
            self.assertNotIn(token, str(captured.exception))
            self.assertNotIn(raw_description, str(captured.exception))
            opener.open.assert_called_once()

    def test_json_api_error_reports_the_known_cause_and_keeps_unknown_details_private(self):
        for description, hint in (("Bad Request: chat not found", "destination chat not found"),
                                  ("UNKNOWN_PRIVATE_RESPONSE", "check credentials")):
            opener = MagicMock()
            opener.open.return_value.__enter__.return_value = io.BytesIO(json.dumps({
                "ok": False, "error_code": 400, "description": description, "parameters": None,
            }).encode())
            with self.subTest(description=description), \
                    patch.object(telegram_ci.urllib.request, "build_opener", return_value=opener):
                with self.assertRaises(telegram_ci.TelegramAPIError) as captured:
                    telegram_ci.api_call("test-token", "sendDocument", endpoint=telegram_ci.CLOUD_API)
            self.assertIn(hint, str(captured.exception))
            self.assertNotIn(description, str(captured.exception))

    def test_http_error_does_not_expose_token(self):
        token = "DO_NOT_LOG_THIS_TOKEN"
        error = urllib.error.HTTPError(f"https://api.telegram.org/bot{token}/sendDocument", 403, token, {}, io.BytesIO(b'{}'))
        opener = MagicMock()
        opener.open.side_effect = error
        with patch.object(telegram_ci.urllib.request, "build_opener", return_value=opener):
            with self.assertRaises(RuntimeError) as captured:
                telegram_ci.api_call(token, "sendDocument", {"document": "file:///tmp/build.archive"})
        self.assertNotIn(token, str(captured.exception))
        self.assertIn("403", str(captured.exception))

    def test_api_posts_only_json_to_loopback(self):
        opener = MagicMock()
        opener.open.return_value.__enter__.return_value = io.BytesIO(b'{"ok":true,"result":{"message_id":1}}')
        with patch.object(telegram_ci.urllib.request, "build_opener", return_value=opener) as build_opener:
            result = telegram_ci.api_call("test-token", "sendDocument", {"document": "file:///tmp/a.archive"})
        request = opener.open.call_args.args[0]
        self.assertEqual(request.full_url, "http://127.0.0.1:8081/bottest-token/sendDocument")
        self.assertEqual(json.loads(request.data)["document"], "file:///tmp/a.archive")
        self.assertEqual(build_opener.call_args.args[0].proxies, {})
        self.assertEqual(result["message_id"], 1)

    def test_hosted_api_uploads_actual_multipart_document(self):
        opener = MagicMock()
        with tempfile.TemporaryDirectory() as temporary, patch.dict(os.environ, self.bot_credentials), \
                patch.object(telegram_ci.urllib.request, "build_opener", return_value=opener):
            fields = telegram_ci.notification_fields(self.info)
            for extension, mime_type in (
                (".zip", "application/zip"), (".msi", "application/x-msdownload"),
                (".deb", "application/vnd.debian.binary-package"), (".dmg", "application/x-apple-diskimage"),
            ):
                with self.subTest(extension=extension):
                    opener.open.return_value.__enter__.return_value = io.BytesIO(b'{"ok":true,"result":{"message_id":2}}')
                    archive = Path(temporary) / f"test build{extension}"
                    archive.write_bytes(b"ZIP\x00\xff\r\nbytes")
                    telegram_ci.api_call("test-token", "sendDocument", fields,
                                         endpoint=telegram_ci.CLOUD_API, document=archive)
                    request = opener.open.call_args.args[0]
                    self.assertEqual(request.full_url, "https://api.telegram.org/bottest-token/sendDocument")
                    message = BytesParser(policy=policy.default).parsebytes(
                        f"Content-Type: {request.get_header('Content-type')}\r\n\r\n".encode() + request.data
                    )
                    parts = {part.get_param("name", header="content-disposition"): part for part in message.iter_parts()}
                    self.assertEqual(parts["document"].get_filename(), archive.name)
                    self.assertEqual(parts["document"].get_content_type(), mime_type)
                    self.assertEqual(parts["document"].get_payload(decode=True), archive.read_bytes())
                    self.assertEqual(parts["parse_mode"].get_payload(decode=True), b"HTML")
                    self.assertEqual(parts["caption"].get_payload(decode=True).decode(), telegram_ci.caption(self.info))
                    self.assertIn(f"{self.info['runUrl']}#artifacts".encode(), parts["reply_markup"].get_payload(decode=True))

    def test_cloud_sends_all_five_packages_and_has_no_local_server_dependency(self):
        with tempfile.TemporaryDirectory() as temporary, patch.dict(os.environ, self.bot_credentials, clear=True), \
                patch.object(telegram_ci, "api_call") as api, patch.object(telegram_ci, "local_server") as server, \
                patch.object(telegram_ci.time, "sleep") as sleep:
            windows, posix, paths = self.stage_packages(temporary)
            telegram_ci.main(windows, posix)
            server.assert_not_called()
            summary = telegram_ci.notification_fields(self.info)
            expected = [call("test-token", "sendDocument", summary if index == 0 else {"chat_id": "@test"},
                             endpoint=telegram_ci.CLOUD_API, timeout=1200, document=path)
                        for index, path in enumerate(paths)]
            self.assertEqual(api.call_args_list, expected)
            self.assertEqual(sleep.call_args_list, [call(1)] * 4)

    def test_oversized_packages_share_one_link_notice_and_fitting_packages_still_upload(self):
        with patch.dict(os.environ, self.bot_credentials):
            fields = telegram_ci.notification_fields(self.info)
            paths = tuple(Path(name) for name in self.package_names)
            for endpoint, limit, label in (
                (telegram_ci.CLOUD_API, 50_000_000, "50 MB"), (telegram_ci.LOCAL_API, 2_000_000_000, "2000 MB"),
            ):
                with self.subTest(endpoint=endpoint), patch.object(telegram_ci, "api_call") as api, \
                        patch.object(telegram_ci.time, "sleep") as sleep, patch.object(Path, "read_bytes") as read:
                    sizes = (limit + 1, limit, limit + 1, 20, 20)
                    telegram_ci.publish_documents("test-token", fields, list(zip(paths, sizes)), endpoint)
                    methods = [request.args[1] for request in api.call_args_list]
                    self.assertEqual(methods, ["sendMessage", "sendDocument", "sendDocument", "sendDocument"])
                    summary = api.call_args_list[0].args[2]
                    self.assertIn(label, summary["text"])
                    self.assertIn("需登录 GitHub", summary["text"])
                    self.assertNotIn("caption", summary)
                    self.assertIn(paths[0].name, summary["text"])
                    self.assertIn(paths[2].name, summary["text"])
                    self.assertIn(f"{self.info['runUrl']}#artifacts", summary["reply_markup"])
                    for request, path in zip(api.call_args_list[1:], (paths[1], paths[3], paths[4])):
                        self.assertNotIn(path.name, summary["text"])
                        self.assertNotIn("caption", request.args[2])
                        if endpoint == telegram_ci.CLOUD_API:
                            self.assertEqual(request.kwargs["document"], path)
                        else:
                            self.assertEqual(request.args[2]["document"], path.resolve().as_uri())
                            self.assertNotIn("document", request.kwargs)
                    self.assertEqual(sleep.call_args_list, [call(1)] * 3)
                    read.assert_not_called()

    def test_all_packages_over_cloud_limit_send_only_one_notification(self):
        with patch.dict(os.environ, self.bot_credentials), patch.object(telegram_ci, "api_call") as api, \
                patch.object(telegram_ci.time, "sleep") as sleep:
            fields = telegram_ci.notification_fields(self.info)
            packages = [(Path(name), 50_000_001) for name in self.package_names]
            telegram_ci.publish_documents("test-token", fields, packages, telegram_ci.CLOUD_API)
            api.assert_called_once()
            self.assertEqual(api.call_args.args[1], "sendMessage")
            self.assertTrue(all(name in api.call_args.args[2]["text"] for name in self.package_names))
            sleep.assert_not_called()

    def test_preflight_rejects_missing_or_empty_packages_before_any_post(self):
        for issue in ("missing", "nonempty", "regular file"):
            with self.subTest(issue=issue), tempfile.TemporaryDirectory() as temporary, \
                    patch.dict(os.environ, self.bot_credentials, clear=True), patch.object(telegram_ci, "api_call") as api:
                windows, posix, paths = self.stage_packages(temporary)
                paths[-1].unlink()
                if issue == "nonempty":
                    paths[-1].touch()
                elif issue == "regular file":
                    paths[-1].mkdir()
                with self.assertRaisesRegex(ValueError, issue):
                    telegram_ci.main(windows, posix)
                api.assert_not_called()

    def test_preflight_rejects_wrong_version_or_path_in_windows_metadata(self):
        with tempfile.TemporaryDirectory() as temporary:
            windows, posix, _ = self.stage_packages(temporary)
            metadata = windows / "build-info.json"
            info = json.loads(metadata.read_text(encoding="utf-8"))
            originals = info["artifacts"]
            for name in ("../nngGram-1.0.0-windows-x64.zip", "nngGram-2.0.0-windows-x64.zip"):
                with self.subTest(name=name):
                    info["artifacts"] = {**originals, "zip": {"file": name}}
                    metadata.write_text(json.dumps(info), encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, "package metadata"):
                        telegram_ci.read_packages(windows, posix)

    def test_cloud_failure_is_not_retried_or_replaced_with_another_message(self):
        for size, method in ((10, "sendDocument"), (50_000_001, "sendMessage")):
            with self.subTest(size=size), patch.dict(os.environ, self.bot_credentials), \
                    patch.object(telegram_ci, "api_call", side_effect=telegram_ci.TelegramAPIError(method, 0)) as api:
                fields = telegram_ci.notification_fields(self.info)
                packages = [(Path(self.package_names[0]), size), (Path(self.package_names[1]), 10)]
                with self.assertRaisesRegex(RuntimeError, f"Telegram {method} failed"):
                    telegram_ci.publish_documents("test-token", fields, packages, telegram_ci.CLOUD_API)
                api.assert_called_once()
                self.assertEqual(api.call_args.args[1], method)

    def test_cloud_logout_tolerates_only_already_logged_out_or_cooldown(self):
        for code in (401, 429, 403, 500, 0):
            with self.subTest(code=code), patch.object(telegram_ci, "api_call", side_effect=telegram_ci.TelegramAPIError("logOut", code)):
                if code in (401, 429):
                    telegram_ci.logout_cloud("test-token")
                else:
                    with self.assertRaises(telegram_ci.TelegramAPIError):
                        telegram_ci.logout_cloud("test-token")

    def test_local_batch_uses_one_server_and_logs_out_even_after_a_partial_upload(self):
        process = MagicMock()
        process.poll.return_value = None
        for failed in (True, False):
            with self.subTest(failed=failed):
                def send(token, method, fields=None, **kwargs):
                    if failed and method == "sendDocument" and fields["document"].endswith(self.package_names[1]):
                        raise telegram_ci.TelegramAPIError(method, 0)
                    return True

                with tempfile.TemporaryDirectory() as temporary, patch.dict(os.environ, self.bot_credentials), \
                        patch.object(telegram_ci, "local_server") as server, \
                        patch.object(telegram_ci, "logout_cloud") as logout, patch.object(telegram_ci, "wait_ready") as ready, \
                        patch.object(telegram_ci, "api_call", side_effect=send) as api, \
                        patch.object(telegram_ci.time, "sleep"), patch.object(Path, "read_bytes") as read:
                    windows, posix, paths = self.stage_packages(temporary)
                    info, packages = telegram_ci.read_packages(windows, posix)
                    fields = telegram_ci.notification_fields(info)
                    server.return_value.__enter__.return_value = process
                    if failed:
                        with self.assertRaisesRegex(RuntimeError, "windows-x64.msi: Telegram sendDocument failed"):
                            telegram_ci.publish_local(Path("server"), "test-token", fields, packages)
                        paths = paths[:2]
                    else:
                        telegram_ci.publish_local(Path("server"), "test-token", fields, packages)
                    server.assert_called_once_with(Path("server"))
                    logout.assert_called_once_with("test-token")
                    ready.assert_called_once_with("test-token", process)
                    read.assert_not_called()
                    self.assertEqual([item.args[1] for item in api.call_args_list], ["sendDocument"] * len(paths) + ["logOut"])
                    self.assertEqual([item.args[2]["document"] for item in api.call_args_list[:-1]],
                                     [path.resolve().as_uri() for path in paths])

    def test_native_process_is_stopped_and_session_directory_removed_on_failure(self):
        process = MagicMock()
        process.poll.return_value = None
        with tempfile.TemporaryDirectory() as temporary, patch.dict(os.environ, {
            "RUNNER_TEMP": temporary, "TELEGRAM_BOT_TOKEN": "secret-token", "TELEGRAM_API_HASH": "b" * 32,
        }), patch.object(telegram_ci.subprocess, "Popen", return_value=process) as start:
            with self.assertRaisesRegex(RuntimeError, "upload failed"):
                with telegram_ci.local_server(Path("server")):
                    self.assertEqual(len(list(Path(temporary).iterdir())), 1)
                    raise RuntimeError("upload failed")
            self.assertEqual(list(Path(temporary).iterdir()), [])
        process.terminate.assert_called_once()
        process.wait.assert_called_once()
        self.assertIn("--local", start.call_args.args[0])
        self.assertIn("--http-ip-address=127.0.0.1", start.call_args.args[0])
        self.assertNotIn("TELEGRAM_BOT_TOKEN", start.call_args.kwargs["env"])

    def test_readiness_checks_authentication_and_detects_process_exit(self):
        process = MagicMock()
        process.poll.return_value = None
        with patch.object(telegram_ci, "api_call", side_effect=[telegram_ci.TelegramAPIError("getMe", 0), {"id": 1}]) as api, \
                patch.object(telegram_ci.time, "sleep"):
            telegram_ci.wait_ready("test-token", process)
            self.assertEqual(api.call_count, 2)
        process.poll.return_value = 1
        with self.assertRaisesRegex(RuntimeError, "exited"):
            telegram_ci.wait_ready("test-token", process)

    def test_readiness_does_not_retry_before_telegram_cooldown(self):
        process = MagicMock()
        process.poll.return_value = None
        with patch.object(telegram_ci, "api_call", side_effect=telegram_ci.TelegramAPIError("getMe", 429, 600)) as api, \
                patch.object(telegram_ci.time, "sleep") as sleep:
            with self.assertRaisesRegex(RuntimeError, "timed out"):
                telegram_ci.wait_ready("test-token", process, timeout=10)
            api.assert_called_once()
            sleep.assert_not_called()

    def test_stalled_server_is_killed_after_graceful_shutdown_timeout(self):
        process = MagicMock()
        process.poll.return_value = None
        process.wait.side_effect = [subprocess.TimeoutExpired("server", 30), 0]
        with tempfile.TemporaryDirectory() as temporary, patch.dict(os.environ, {"RUNNER_TEMP": temporary}), \
                patch.object(telegram_ci.subprocess, "Popen", return_value=process):
            with telegram_ci.local_server(Path("server")):
                pass
            self.assertEqual(list(Path(temporary).iterdir()), [])
        process.terminate.assert_called_once()
        process.kill.assert_called_once()

    def test_configuration_falls_back_when_application_credentials_are_incomplete(self):
        base = {"TELEGRAM_BOT_TOKEN": "secret-token", "TELEGRAM_CHAT_ID": "@test"}
        for app_config in ({}, {"TELEGRAM_API_ID": "12345"}, {"TELEGRAM_API_HASH": "b" * 32},
                           {"TELEGRAM_API_ID": "", "TELEGRAM_API_HASH": ""},
                           {"TELEGRAM_API_ID": " \t", "TELEGRAM_API_HASH": "b" * 32},
                           {"TELEGRAM_API_ID": "12345", "TELEGRAM_API_HASH": "\n"}):
            with self.subTest(app_config=app_config), patch.dict(os.environ, {**base, **app_config}, clear=True):
                self.assertEqual(telegram_ci.validate_config(), "cloud")

    def test_missing_bot_credentials_still_fail_for_both_modes(self):
        for app_config in ({}, {"TELEGRAM_API_ID": "12345", "TELEGRAM_API_HASH": "b" * 32}):
            for missing in ("TELEGRAM_BOT_TOKEN", "TELEGRAM_CHAT_ID"):
                with self.subTest(app_config=app_config, missing=missing), patch.dict(os.environ, {
                    "TELEGRAM_BOT_TOKEN": "secret-token", "TELEGRAM_CHAT_ID": "@test", **app_config, missing: " ",
                }, clear=True):
                    with self.assertRaisesRegex(ValueError, missing):
                        telegram_ci.validate_config()

    def test_config_check_exports_mode_without_credentials(self):
        for mode in ("cloud", "local"):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as temporary:
                output = Path(temporary) / "outputs"
                output.write_text("previous=value\n", encoding="utf-8")
                config = {"TELEGRAM_BOT_TOKEN": "secret-token", "TELEGRAM_CHAT_ID": "@test",
                          "GITHUB_OUTPUT": str(output)}
                if mode == "local":
                    config.update(TELEGRAM_API_ID="12345", TELEGRAM_API_HASH="b" * 32)
                with patch.dict(os.environ, config, clear=True), patch("sys.stdout", new_callable=io.StringIO) as stdout:
                    self.assertEqual(telegram_ci.check_config(), mode)
                self.assertEqual(output.read_text(encoding="utf-8"), f"previous=value\napi_mode={mode}\n")
                for secret in ("secret-token", "12345", "b" * 32):
                    self.assertNotIn(secret, stdout.getvalue())

    def test_complete_application_credentials_are_validated_without_echoing_values(self):
        config = {"TELEGRAM_BOT_TOKEN": "secret-token", "TELEGRAM_CHAT_ID": "@test",
                  "TELEGRAM_API_ID": "12345", "TELEGRAM_API_HASH": "b" * 32}
        with patch.dict(os.environ, config, clear=True):
            self.assertEqual(telegram_ci.validate_config(), "local")
            for name in ("TELEGRAM_API_ID", "TELEGRAM_API_HASH"):
                with patch.dict(os.environ, {name: "secret-invalid-value"}):
                    with self.assertRaises(ValueError) as captured:
                        telegram_ci.validate_config()
                    self.assertIn(name, str(captured.exception))
                    self.assertNotIn("secret-invalid-value", str(captured.exception))


if __name__ == "__main__":
    unittest.main()

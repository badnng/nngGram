"""Send the CI installers through the configured Telegram Bot API."""

import argparse
from contextlib import contextmanager
import html
import json
import os
from pathlib import Path
import re
import signal
import stat
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid

from build_mode import valid_version


MAX_DOCUMENT_BYTES = 2_000_000_000  # 官方 local 模式上限为 2000 MB。
CLOUD_MAX_DOCUMENT_BYTES = 50_000_000  # 官方托管 Bot API 的保守 50 MB 阈值。
LOCAL_API = "http://127.0.0.1:8081"
CLOUD_API = "https://api.telegram.org"
DOCUMENT_CONTENT_TYPES = {
    ".zip": "application/zip",
    ".msi": "application/x-msdownload",
    ".deb": "application/vnd.debian.binary-package",
    ".dmg": "application/x-apple-diskimage",
}


class TelegramAPIError(RuntimeError):
    def __init__(self, method, code, retry_after=0, *, description=""):
        self.code = int(code) if str(code).isdigit() else 0
        self.retry_after = int(retry_after) if str(retry_after).isdigit() else 0
        # 仅将已识别的错误转换为固定提示，不回显服务端正文、URL 或凭据。
        reason = description.casefold() if isinstance(description, str) else ""
        if "chat not found" in reason or "chat_id is empty" in reason:
            hint = "destination chat not found; check TELEGRAM_CHAT_ID and add the bot to that channel"
        elif any(text in reason for text in ("not enough rights", "administrator rights", "bot is not a member", "bot was kicked", "bot was blocked")):
            hint = "bot cannot post to this chat; add it as a channel administrator with permission to post messages"
        elif "can't parse entities" in reason or "can't find end tag" in reason:
            hint = "Telegram rejected the HTML caption; check message formatting"
        elif "caption is too long" in reason or "message is too long" in reason:
            hint = "Telegram rejected the message length; shorten the caption"
        elif "button_url_invalid" in reason or "wrong http url" in reason:
            hint = "Telegram rejected a URL; check the artifact and build links"
        elif self.code == 401:
            hint = "bot authentication failed; check TELEGRAM_BOT_TOKEN and any local-to-cloud login cooldown"
        elif self.code == 429:
            hint = "Telegram rate limit or login cooldown; wait before rerunning the notification job"
        else:
            hint = "check credentials, permissions and network"
        super().__init__(f"Telegram {method} failed (code {self.code}); {hint}")


def normalize_chat_id(value):
    value = value.strip()
    if re.fullmatch(r"-?[1-9][0-9]*|@[A-Za-z0-9_]+", value):
        return value
    public_link = re.fullmatch(
        r"(?:https?://)?(?:www\.)?(?:t\.me|telegram\.me)/([A-Za-z0-9_]+)/?", value, re.IGNORECASE
    )
    if public_link and public_link[1].casefold() not in ("joinchat", "share", "proxy", "addlist", "addstickers", "setlanguage"):
        return "@" + public_link[1]
    raise ValueError(
        "TELEGRAM_CHAT_ID must be @channel_username or a numeric chat ID "
        "(private channels use -100...); a channel display name or invite link is not a chat ID"
    )


def validate_config():
    for name in ("TELEGRAM_BOT_TOKEN", "TELEGRAM_CHAT_ID"):
        if not os.environ.get(name, "").strip():
            raise ValueError(f"Configure {name} in repository Actions secrets")
    normalize_chat_id(os.environ["TELEGRAM_CHAT_ID"])
    if any(not os.environ.get(name, "").strip() for name in ("TELEGRAM_API_ID", "TELEGRAM_API_HASH")):
        return "cloud"
    api_id = os.environ["TELEGRAM_API_ID"]
    if not api_id.isascii() or not api_id.isdigit() or not 0 < int(api_id) < 2**31:
        raise ValueError("TELEGRAM_API_ID must be the numeric api_id from my.telegram.org")
    if not re.fullmatch(r"[0-9a-fA-F]{32}", os.environ["TELEGRAM_API_HASH"]):
        raise ValueError("TELEGRAM_API_HASH must be the api_hash from my.telegram.org")
    return "local"


def check_config():
    mode = validate_config()
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            output.write(f"api_mode={mode}\n")
    if mode == "cloud":
        print("Application API ID/Hash is incomplete; falling back to hosted Bot API (50 MB upload limit)")
    else:
        print("Telegram application credentials configured; using temporary local Bot API")
    return mode


def caption(info):
    def escape(value, limit):
        # Telegram 按 UTF-16 计数；先截断再 HTML 转义，避免截断实体/标签。
        text = str(value).encode("utf-16-le")[:limit * 2].decode("utf-16-le", errors="ignore")
        return html.escape(text)

    return (
        f"<b>{escape(info['projectName'], 80)} | CI Build #{escape(info['runNumber'], 20)}</b>\n"
        f"Version: {escape(info['versionName'], 80)}\n"
        f"Branch: {escape(info['branch'], 80)}\n"
        f"Commit: <code>{escape(info['commit'][:7], 7)}</code>\n\n"
        f"Commit message:\n<pre>{escape(info['commitMessage'], 500)}</pre>"
    )


def notification_fields(info):
    run_url = info["runUrl"]
    return {
        "chat_id": normalize_chat_id(os.environ["TELEGRAM_CHAT_ID"]),
        "parse_mode": "HTML",
        "caption": caption(info),
        "reply_markup": json.dumps({"inline_keyboard": [[
            {"text": "下载 Actions 产物", "url": f"{run_url}#artifacts"},
            {"text": "构建详情", "url": run_url},
        ]]}, ensure_ascii=False),
    }


def nonempty_file_size(path):
    try:
        entry = path.lstat()
    except OSError:
        raise ValueError(f"Distribution file is missing or unreadable: {path.name}") from None
    if not stat.S_ISREG(entry.st_mode) or getattr(entry, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT:
        raise ValueError(f"Distribution file must be a regular file: {path.name}")
    if entry.st_size <= 0:
        raise ValueError(f"Distribution file must be nonempty: {path.name}")
    return entry.st_size


def read_packages(windows_directory, posix_directory):
    metadata = windows_directory / "build-info.json"
    nonempty_file_size(metadata)
    info = json.loads(metadata.read_text(encoding="utf-8"))
    if not isinstance(info, dict) or not isinstance(info.get("versionName"), str):
        raise ValueError("Build metadata requires a numeric package version")
    version = valid_version(info["versionName"])
    windows = (
        ("zip", f"nngGram-{version}-windows-x64.zip"),
        ("installer", f"nngGram-{version}-windows-x64.msi"),
    )
    artifacts = info.get("artifacts")
    if not isinstance(artifacts, dict) or any(
        not isinstance(artifacts.get(kind), dict) or artifacts[kind].get("file") != name
        for kind, name in windows
    ):
        raise ValueError("Windows package metadata must match the ZIP and MSI for the build version")
    paths = [windows_directory / name for _, name in windows]
    paths.extend(posix_directory / f"nngGram-{version}-{target}" for target in (
        "linux-x64.deb", "macos-arm64.dmg", "macos-x64.dmg",
    ))
    return info, [(path, nonempty_file_size(path)) for path in paths]


def api_call(token, method, fields=None, *, endpoint=LOCAL_API, timeout=30, document=None):
    if document is None:
        body = json.dumps(fields or {}).encode("utf-8")
        content_type = "application/json"
    else:
        # 仅用于不超过 50 MB 的云端附件；大包继续交给 local 服务按文件 URI 读取。
        if not 0 < document.stat().st_size <= CLOUD_MAX_DOCUMENT_BYTES:
            raise ValueError("Hosted Bot API attachment must be nonempty and no larger than 50 MB")
        boundary = uuid.uuid4().hex
        parts = [
            f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode("utf-8")
            for name, value in (fields or {}).items()
        ]
        filename = document.name.replace('"', "%22").replace("\r", "%0D").replace("\n", "%0A")
        document_type = DOCUMENT_CONTENT_TYPES[document.suffix]
        parts.append(
            f'--{boundary}\r\nContent-Disposition: form-data; name="document"; filename="{filename}"\r\n'
            f'Content-Type: {document_type}\r\n\r\n'.encode("utf-8")
        )
        parts.extend([document.read_bytes(), f"\r\n--{boundary}--\r\n".encode("utf-8")])
        body = b"".join(parts)
        content_type = f"multipart/form-data; boundary={boundary}"
    request = urllib.request.Request(
        f"{endpoint}/bot{token}/{method}", data=body,
        headers={"Content-Type": content_type}, method="POST",
    )
    # 本地文件路径与 Bot Token 只发送到 loopback，不经过环境中的 HTTP 代理。
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({})) if endpoint == LOCAL_API else urllib.request.build_opener()
    try:
        with opener.open(request, timeout=timeout) as response:
            result = json.load(response)
    except urllib.error.HTTPError as error:
        description = ""
        try:
            result = json.loads(error.read(65536))
            description = result.get("description", "")
            retry_after = int((result.get("parameters") or {}).get("retry_after", 0))
        except (ValueError, TypeError, AttributeError):
            retry_after = 0
        raise TelegramAPIError(method, error.code, retry_after, description=description) from None
    except (urllib.error.URLError, TimeoutError, OSError):
        raise TelegramAPIError(method, 0) from None
    except (ValueError, TypeError):
        raise RuntimeError(f"Telegram {method} returned an invalid response") from None
    if not isinstance(result, dict):
        raise RuntimeError(f"Telegram {method} returned an invalid response")
    if not result.get("ok"):
        raise TelegramAPIError(
            method, result.get("error_code", 0), (result.get("parameters") or {}).get("retry_after", 0),
            description=result.get("description", ""),
        )
    return result.get("result")


def logout_cloud(token):
    try:
        api_call(token, "logOut", endpoint=CLOUD_API)
    except TelegramAPIError as error:
        # 前一次已退出 cloud，10 分钟内再次访问可返回 401/429。
        # 后续 local getMe 会再次验证 Token；不能把网络或服务故障当作迁移成功。
        if error.code not in (401, 429):
            raise
        print("Cloud Bot API already logged out or in cooldown; verifying local login next")


def wait_ready(token, process, timeout=180):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError("Local Bot API server exited before becoming ready")
        try:
            api_call(token, "getMe", timeout=10)
            return
        except TelegramAPIError as error:
            if error.code not in (0, 429, 500, 502, 503, 504):
                raise
            delay = max(error.retry_after, 2)
            if delay >= deadline - time.monotonic():
                break
            time.sleep(delay)
    raise RuntimeError("Local Bot API login timed out; check TELEGRAM_API_ID, TELEGRAM_API_HASH and network")


@contextmanager
def local_server(binary):
    # 只缓存服务程序；包含登录状态的目录不能进入 Actions cache/artifact。
    with tempfile.TemporaryDirectory(prefix="telegram-bot-api-state-", dir=os.environ["RUNNER_TEMP"]) as temporary:
        root = Path(temporary)
        (root / "data").mkdir()
        (root / "temp").mkdir()
        server_env = {key: value for key, value in os.environ.items()
                      if key not in ("TELEGRAM_BOT_TOKEN", "TELEGRAM_CHAT_ID")}
        process = subprocess.Popen([
            str(binary), "--local", "--http-ip-address=127.0.0.1", "--http-port=8081",
            f"--dir={root / 'data'}", f"--temp-dir={root / 'temp'}", "--verbosity=0",
        ], cwd=root, env=server_env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            yield process
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=30)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=10)


def publish_documents(token, fields, packages, endpoint):
    cloud = endpoint == CLOUD_API
    limit = CLOUD_MAX_DOCUMENT_BYTES if cloud else MAX_DOCUMENT_BYTES
    attachments = [path for path, size in packages if size <= limit]
    oversized = [path.name for path, size in packages if size > limit]
    chat = {"chat_id": fields["chat_id"]}

    if oversized:
        summary = fields.copy()
        reason = ("未配置完整的 Telegram App API，已回退到普通 Bot API。\n"
                  "以下安装包超过 50 MB 上传限制" if cloud else "以下安装包超过 2000 MB 上传限制")
        filenames = "\n".join(f"<code>{html.escape(name)}</code>" for name in oversized)
        summary["text"] = (
            f"{summary.pop('caption')}\n\n{reason}，请从 Actions 下载（需登录 GitHub）。\n{filenames}"
        )
        api_call(token, "sendMessage", summary, endpoint=endpoint)
        print(f"Telegram CI download link sent for {len(oversized)} oversized packages")

    for index, path in enumerate(attachments):
        if oversized or index:
            time.sleep(1)
        document_fields = fields if index == 0 and not oversized else chat
        try:
            # 网络超时后不自动重发。Local Bot API 在同一 runner 上直接读取文件。
            if cloud:
                api_call(token, "sendDocument", document_fields, endpoint=endpoint, timeout=1200, document=path)
            else:
                api_call(token, "sendDocument", {**document_fields, "document": path.resolve().as_uri()},
                         endpoint=endpoint, timeout=1200)
        except RuntimeError as error:
            raise RuntimeError(f"{path.name}: {error}") from None
        print(f"Telegram CI package uploaded: {path.name}")


def publish_local(binary, token, fields, packages):
    with local_server(binary) as process:
        local_started = False
        try:
            logout_cloud(token)
            local_started = True
            wait_ready(token, process)
            publish_documents(token, fields, packages, LOCAL_API)
        finally:
            if local_started and process.poll() is None:
                try:
                    # 临时 runner 下次会换机器，用 logOut 注销，不调用有 10 分钟限制的 close。
                    api_call(token, "logOut", timeout=15)
                except RuntimeError:
                    print("::warning::Local Bot API logout failed; the temporary server will still be stopped")


def main(windows_directory, posix_directory):
    mode = validate_config()
    token = os.environ["TELEGRAM_BOT_TOKEN"]
    info, packages = read_packages(windows_directory, posix_directory)
    fields = notification_fields(info)
    if mode == "cloud":
        publish_documents(token, fields, packages, CLOUD_API)
    else:
        binary = Path(os.environ["TELEGRAM_BOT_API_BINARY"]).resolve()
        if not binary.is_file() or not os.access(binary, os.X_OK):
            raise ValueError("Local Bot API server binary is missing or not executable")
        publish_local(binary, token, fields, packages)


if __name__ == "__main__":
    def interrupted(signum, frame):
        raise SystemExit(128 + signum)

    signal.signal(signal.SIGTERM, interrupted)
    signal.signal(signal.SIGINT, interrupted)
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path, nargs="?")
    parser.add_argument("--posix-directory", type=Path)
    parser.add_argument("--check-config", action="store_true")
    args = parser.parse_args()
    try:
        if args.check_config:
            check_config()
        elif args.directory is not None and args.posix_directory is not None:
            main(args.directory, args.posix_directory)
        else:
            parser.error("the Windows directory and --posix-directory are required for upload")
    except (ValueError, RuntimeError, KeyError) as error:
        print(f"Telegram notification failed: {error}", file=sys.stderr)
        sys.exit(1)

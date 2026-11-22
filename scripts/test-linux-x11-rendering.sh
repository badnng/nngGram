#!/usr/bin/env bash
# Exercise the installed DEB launcher through X11 with real pixels and no account data.
set -Eeuo pipefail
trap 'echo "X11 smoke check failed at line $LINENO (exit $?)" >&2' ERR

if [ "$#" -ne 2 ] || [ ! -x "$1" ]; then
    echo "Usage: bash $0 /path/to/opt/nnggram/bin/nngGram /path/to/evidence-dir" >&2
    exit 2
fi
launcher=$(realpath "$1")
mkdir -p "$2"
evidence=$(realpath "$2")
scripts=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
for tool in Xvfb xdotool import convert python3 cc sudo unshare timeout; do
    command -v "$tool" >/dev/null || { echo "Missing required tool: $tool" >&2; exit 2; }
done

work=$(mktemp -d)
xvfb_pid=
app_pid_file=
app_job=
stop_app() {
    if [ -n "$app_pid_file" ] && [ -s "$app_pid_file" ]; then
        python3 - "$app_pid_file" <<'PY'
import os
import pathlib
import signal
import sys

pid, started = pathlib.Path(sys.argv[1]).read_text().split()
try:
    descriptor = os.pidfd_open(int(pid))
    try:
        fields = pathlib.Path(f"/proc/{pid}/stat").read_text().rsplit(")", 1)[1].split()
        if fields[19] == started:
            signal.pidfd_send_signal(descriptor, signal.SIGTERM)
    finally:
        os.close(descriptor)
except FileNotFoundError:
    pass
except ProcessLookupError:
    pass
PY
    fi
    if [ -n "$app_job" ]; then
        wait "$app_job" 2>/dev/null || true
    fi
    app_pid_file=
    app_job=
}
cleanup() {
    stop_app
    if [ -n "$xvfb_pid" ]; then
        kill "$xvfb_pid" 2>/dev/null || true
        wait "$xvfb_pid" 2>/dev/null || true
    fi
    rm -r -- "$work"
}
trap cleanup EXIT

cc -std=c11 -O2 -Wall -Wextra -Werror "$scripts/test-linux-x11-shm-probe.c" \
    -lxcb-shm -lxcb -o "$work/shm-probe"
Xvfb -displayfd 3 -screen 0 1280x960x24 -dpi 96 -nolisten tcp -ac \
    3>"$work/display" >"$evidence/xvfb.log" 2>&1 &
xvfb_pid=$!
# Wait for the complete -displayfd line after Xvfb finishes initializing its screen.
deadline=$((SECONDS + 60))
display_number=
while (( SECONDS < deadline )); do
    if [ -s "$work/display" ] && IFS= read -r candidate <"$work/display" && [[ $candidate =~ ^[0-9]+$ ]]; then
        display_number=$candidate
        break
    fi
    if ! kill -0 "$xvfb_pid" 2>/dev/null; then break; fi
    sleep 0.1
done
if [ -z "$display_number" ]; then
    echo "Xvfb did not publish its display number." >&2
    cat "$evidence/xvfb.log" >&2
    exit 1
fi
export DISPLAY=":$display_number"
unset XAUTHORITY

capture_window() {
    local window=$1 image=$2 geometry x y width height
    geometry=$(xdotool getwindowgeometry --shell "$window") || return 1
    read -r x y width height < <(printf '%s\n' "$geometry" | awk -F= '
        $1 == "X" {x = $2} $1 == "Y" {y = $2}
        $1 == "WIDTH" {w = $2} $1 == "HEIGHT" {h = $2}
        END {print x, y, w, h}')
    import -silent -window root -crop "${width}x${height}+${x}+${y}" +repage "$image" || return 1
    printf '%s %s\n' "$width" "$height"
}

# The welcome screen has a blue paper-plane tile above a wide blue action.
# Locate both inside the client area rather than counting window decorations.
welcome_button() {
    local image=$1 width=$2 height=$3
    convert "$image" -depth 8 rgb:"$work/pixels.rgb" || return 1
    python3 - "$work/pixels.rgb" "$width" "$height" "${4:-any}" <<'PY'
import pathlib
import sys

pixels = pathlib.Path(sys.argv[1]).read_bytes()
width, height = map(int, sys.argv[2:4])
if len(pixels) != width * height * 3:
    sys.exit(1)

def blue_at(x, y):
    offset = (y * width + x) * 3
    r, g, b = pixels[offset:offset + 3]
    return b > r + 45 and b > g + 25

rows = range(height // 6, height * 9 // 10)
counts = [(sum(blue_at(x, y) for x in range(width // 5, width * 4 // 5, 3)), y) for y in rows]
button_rows = [y for count, y in counts if count >= 65]
if len(button_rows) < 18:
    sys.exit(1)
tile_rows = [y for count, y in counts if 12 <= count <= 46 and y < button_rows[0] - 45]
if len(tile_rows) < 25:
    sys.exit(1)
button_y = button_rows[len(button_rows) // 2]
blue_columns = [x for x in range(width) if blue_at(x, button_y)]
button_x = (blue_columns[0] + blue_columns[-1]) // 2
# X11 can report the new geometry while still displaying a crop of the old frame.
# The welcome page centers its action after Compose has laid it out at the new size.
if sys.argv[4] == "centered" and abs(button_x - width // 2) > 3:
    sys.exit(1)
print(button_x, button_y)
PY
}

wait_for_welcome() {
    local window=$1 image=$2 expected_size=${3:-} size width height coordinates
    for attempt in {1..40}; do
        if size=$(capture_window "$window" "$image") && { [ -z "$expected_size" ] || [ "$size" = "$expected_size" ]; }; then
            read -r width height <<<"$size"
            if coordinates=$(welcome_button "$image" "$width" "$height" centered); then
                printf '%s\n' "$coordinates"
                return 0
            fi
        fi
        sleep 0.4
    done
    return 1
}

test_launch() {
    local name=$1 expected_shm=$2 trial="$work/$1" window resized button_x button_y
    shift 2
    mkdir -p "$trial"/{home,config,data,cache,runtime,tmp}
    chmod 700 "$trial/runtime"
    # A partial local identity bypasses bundled credentials and opens the setup route offline.
    printf 'api_id=1\n' >"$trial/tdlib.properties"
    app_pid_file="$trial/pid"
    "$@" env -i "PATH=$PATH" "HOME=$trial/home" LANG=C.UTF-8 \
        "JAVA_TOOL_OPTIONS=-Djava.io.tmpdir=\"$trial/tmp\" -Duser.home=\"$trial/home\"" \
        "DISPLAY=$DISPLAY" GDK_BACKEND=x11 GDK_SCALE=1 LIBGL_ALWAYS_SOFTWARE=1 \
        "XDG_CONFIG_HOME=$trial/config" "XDG_DATA_HOME=$trial/data" "XDG_CACHE_HOME=$trial/cache" \
        "XDG_RUNTIME_DIR=$trial/runtime" "NNGGRAM_CONFIG=$trial/tdlib.properties" \
        timeout -k 5s 90s bash -ec 'started=$(sed "s/.*) //" "/proc/$$/stat" | cut -d " " -f 20)
            printf "%s %s\n" "$$" "$started" > "$1"
            readlink /proc/self/ns/ipc > "$2"
            "$3" "$4" > "$5"
            exec "$6"' bash "$app_pid_file" "$trial/ipc" "$work/shm-probe" "$expected_shm" \
        "$evidence/$name-shm.log" "$launcher" \
        >"$evidence/$name.log" 2>&1 &
    app_job=$!

    window=$(timeout 30s xdotool search --sync --onlyvisible --limit 1 --name '^nngGram') || {
        cat "$evidence/$name.log" "$evidence/$name-shm.log" >&2
        return 1
    }
    local server_namespace app_namespace
    server_namespace=$(readlink "/proc/$xvfb_pid/ns/ipc")
    app_namespace=$(cat "$trial/ipc")
    printf 'Xvfb %s\nnngGram %s\n' "$server_namespace" "$app_namespace" >"$evidence/$name-ipc.log"
    if [ "$name" = split-ipc ]; then
        test "$server_namespace" != "$app_namespace"
    else
        test "$server_namespace" = "$app_namespace"
    fi

    wait_for_welcome "$window" "$evidence/$name-welcome.png" >/dev/null || {
        echo "The $name window did not paint the first-use screen." >&2
        return 1
    }
    timeout 5s xdotool windowsize --sync "$window" 896 704
    resized=$(wait_for_welcome "$window" "$evidence/$name-resized.png" '896 704') || {
        echo "The $name window did not repaint after resizing." >&2
        return 1
    }
    read -r button_x button_y <<<"$resized"
    timeout 5s xdotool windowfocus --sync "$window" mousemove --window "$window" "$button_x" "$button_y" click 1

    local size width height
    for attempt in {1..30}; do
        sleep 0.3
        size=$(capture_window "$window" "$evidence/$name-setup.png")
        read -r width height <<<"$size"
        if ! welcome_button "$evidence/$name-setup.png" "$width" "$height" >/dev/null; then
            # Ignore the navigation animation and verify the distinct destination is painted.
            sleep 0.4
            capture_window "$window" "$evidence/$name-setup.png" >/dev/null
            local colors
            colors=$(convert "$evidence/$name-setup.png" -format '%k' info:)
            if [ "$colors" -gt 40 ] && ! welcome_button "$evidence/$name-setup.png" "$width" "$height" >/dev/null; then
                stop_app
                timeout 5s bash -c 'while xdotool getwindowgeometry "$1" >/dev/null 2>&1; do sleep 0.1; done' bash "$window"
                if grep -E 'Failed to attach to x11 shm|unable to load Linux X11 shared-memory compatibility' "$evidence/$name.log" >&2; then
                    echo "The $name launch reported an X11 shared-memory failure." >&2
                    return 1
                fi
                echo "X11 welcome, resize, and setup navigation passed ($name)."
                return 0
            fi
        fi
    done
    echo "The setup action did not produce a painted destination in the $name case." >&2
    return 1
}

test_launch same-ipc attach
test_launch split-ipc reject sudo -n unshare --ipc --setgid "$(id -g)" --setuid "$(id -u)" --

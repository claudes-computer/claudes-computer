#!/bin/bash
# Moves the Drive backup onto your own Google client ID (docs/drive-client-id.md), off rclone's shared one that is
# being retired. Asks for the ID and secret in a box on the desktop (never in chat), then opens Google's sign-in in
# the desktop's Chrome. Your old sign-in is kept until the new one is proven to read your backups.
# Or give it the client's downloaded JSON file: drive-client-id.sh client_secret_....json
# Prints DRIVE_CLIENT_SET, CANCELLED or FAILED: <reason>.
D=/opt/ccrd
[ -f $D/proxy.env ] && . $D/proxy.env && export HTTPS_PROXY https_proxy="$HTTPS_PROXY"
CONF=${RCLONE_CONFIG:-/root/.config/rclone/rclone.conf}
S=$(pgrep -u desk -x xfce4-session | head -1) || { echo "FAILED: the desktop isn't running"; exit 1; }
E=$(tr '\0' '\n' < /proc/$S/environ | grep -E '^(DBUS_SESSION_BUS_ADDRESS|XDG_RUNTIME_DIR)=')
as() { runuser -u desk -- env -i DISPLAY=:1 HOME=/home/desk $E PATH=/usr/bin:/bin "$@"; }

if [ -f "${1:-}" ]; then   # the JSON from the Clients page's "Download JSON" (nothing to paste)
  ID=$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print((d.get("installed") or d.get("web"))["client_id"])' "$1" 2>/dev/null)
  SEC=$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print((d.get("installed") or d.get("web"))["client_secret"])' "$1" 2>/dev/null)
else
OUT=$(as zenity --forms --title="Google Drive backup" --width=760 --separator=$'\n' \
  --text="Paste the client ID and secret from the Google Cloud page (Clients, your Desktop app)." \
  --add-entry="Client ID" --add-password="Client secret" 2>/dev/null) || { echo "CANCELLED"; exit 1; }
ID=$(printf '%s' "$OUT" | sed -n 1p | tr -d '[:space:]'); SEC=$(printf '%s' "$OUT" | sed -n 2p | tr -d '[:space:]'); unset OUT
fi
case "$ID" in *.apps.googleusercontent.com) ;; *) echo "FAILED: that client ID doesn't look like one (it ends in .apps.googleusercontent.com)"; exit 1;; esac
[ -n "$SEC" ] || { echo "FAILED: no client secret"; exit 1; }

# Google's sign-in, in the desktop's Chrome; rclone waits for the answer on this machine (127.0.0.1:53682).
L=$(mktemp); chmod 600 "$L"
timeout 600 rclone authorize drive "$ID" "$SEC" --auth-no-open-browser >"$L" 2>&1 &
A=$!
for i in $(seq 1 30); do U=$(grep -o 'http://127.0.0.1:53682/auth?state=[^ ]*' "$L" | head -1); [ -n "$U" ] && break; sleep 1; done
[ -n "$U" ] || { kill $A 2>/dev/null; rm -f "$L"; echo "FAILED: rclone didn't start the sign-in"; exit 1; }
as setsid /opt/ccrd/chrome.sh --new-window "$U" >/dev/null 2>&1 &
wait $A
TOK=$(sed -n '/--->/,/<---/p' "$L" | sed '1d;$d' | tr -d '\n'); rm -f "$L"
[ -n "$TOK" ] || { echo "FAILED: the Google sign-in wasn't finished (or took over 10 minutes)"; exit 1; }

# Switch, prove it reads the backups, and go back to the old sign-in if it doesn't.
cp -p "$CONF" "$CONF.before-own-client"
rclone config update gdrive client_id="$ID" client_secret="$SEC" token="$TOK" >/dev/null 2>&1
unset SEC TOK
if rclone lsf gdrive:claude-desktop/home --max-depth 1 >/dev/null 2>&1 || rclone lsf gdrive: --max-depth 1 >/dev/null 2>&1; then
  echo "DRIVE_CLIENT_SET"
else
  cp -p "$CONF.before-own-client" "$CONF"; echo "FAILED: the new sign-in couldn't read your Drive; the old one is back in place"; exit 1
fi

#!/bin/bash
# Snaps a window to a half or quarter of the screen with XFCE's own tiling, and checks it landed there.
# XFCE's tile key on a window already tiled elsewhere only untiles it, so this presses again until it sticks.
# Usage (as root): tile.sh WINDOW left|right|top-left|top-right|bottom-left|bottom-right
#   WINDOW is a window id (0x...) from wmctrl -l, or part of its title.
W=${1:?usage: tile.sh WINDOW left|right|top-left|top-right|bottom-left|bottom-right}; WHERE=${2:?where?}
S=$(pgrep -u desk -x xfce4-session | head -1) || { echo "the desktop isn't running"; exit 1; }
E=$(tr '\0' '\n' < /proc/$S/environ | grep -E '^(DBUS_SESSION_BUS_ADDRESS|XDG_RUNTIME_DIR)=')
run() { sudo -u desk env DISPLAY=:1 $E "$@"; }
case $WHERE in
  # Each place has two forms of XFCE's shortcut and xdotool can send each one wrong (keypad keys arrive as number-pad
  # digits; super+shift+Right arrives as plain super+Right), so it tries both until the window lands.
  left) K="super+Left super+KP_Left";; right) K="super+Right super+KP_Right";;
  top-left) K="super+ctrl+Left super+KP_Home";; top-right) K="super+ctrl+Right super+KP_Page_Up";;
  bottom-left) K="super+shift+Left super+KP_End";; bottom-right) K="super+shift+Right super+KP_Next";;
  *) echo "unknown place: $WHERE"; exit 1;;
esac
case $W in 0x*) ID=$W;; *) ID=$(run wmctrl -l | grep -iF -- "$W" | head -1 | awk '{print $1}');; esac
[ -n "$ID" ] || { echo "no window matching: $W"; exit 1; }
read SW SH < <(run xdotool getdisplaygeometry)
landed() {   # is the window's centre in the right part of the screen, and is it about half wide?
  eval "$(run xdotool getwindowgeometry --shell "$((ID))")"
  local cx=$((X + WIDTH/2)) cy=$((Y + HEIGHT/2))
  [ "$WIDTH" -lt $((SW*6/10)) ] || return 1
  case $WHERE in *-*) [ "$HEIGHT" -lt $((SH*6/10)) ] || return 1;; esac   # quarters are about half high too
  case $WHERE in
    left) [ $cx -lt $((SW/2)) ] && [ "$HEIGHT" -gt $((SH*7/10)) ];;
    right) [ $cx -gt $((SW/2)) ] && [ "$HEIGHT" -gt $((SH*7/10)) ];;
    top-left) [ $cx -lt $((SW/2)) ] && [ $cy -lt $((SH/2)) ];;
    top-right) [ $cx -gt $((SW/2)) ] && [ $cy -lt $((SH/2)) ];;
    bottom-left) [ $cx -lt $((SW/2)) ] && [ $cy -gt $((SH/2)) ];;
    bottom-right) [ $cx -gt $((SW/2)) ] && [ $cy -gt $((SH/2)) ];;
  esac
}
run wmctrl -i -r "$ID" -b remove,maximized_vert,maximized_horz
for try in 1 2; do for k in $K; do
  run wmctrl -i -a "$ID"; sleep 0.3
  run xdotool key --clearmodifiers $k; sleep 0.5
  landed && { echo "TILED $ID $WHERE"; exit 0; }
done; done
echo "FAILED: $ID didn't snap to $WHERE"; exit 1

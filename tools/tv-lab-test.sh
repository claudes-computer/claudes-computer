#!/bin/bash
# The test lab: checks a build on an Android TV emulator (or any TV on adb), no person needed.
#   tools/tv-lab-test.sh <claudes-computer.apk> [output dir, default lab-out]
# Needs adb on PATH and one device attached. Installs the app and its helper, opens the app, applies the settings
# the helper setup uses, turns the TV off and on, restarts it, and looks for crashes. Writes screenshots, logs and
# summary.txt. Fails (exit 1) only when the app doesn't install, doesn't open, or crashes.
APK=$1; OUT=${2:-lab-out}; mkdir -p "$OUT"
[ -f "$APK" ] || { echo "usage: $0 <apk> [out dir]"; exit 2; }
PKG=${PKG:-dev.ccrd.tv}; H=dev.ccrd.helper; FAIL=0      # PKG=... for a build under another app id
# Every adb call has a time limit: an emulator that stops answering must not hang the whole run.
ADB=$(command -v adb); adb(){ timeout "${T:-120}" "$ADB" "$@"; }
sh(){ adb shell "$@" 2>&1 | tr -d '\r'; }
say(){ echo "$*" | tee -a "$OUT/summary.txt"; }
shot(){ adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; }
lps(){ sh dumpsys power | awk '/Low Power Standby Controller:/{p=1} p{print} p&&/mAllowedFeatures=|mAllowedReasons=/{n++} n>=1&&/^$/{exit}' | head -40; }
alive(){ [ -n "$(sh pidof $PKG)" ]; }
booted(){ T=600 adb wait-for-device; for i in $(seq 1 180); do [ "$(sh getprop sys.boot_completed)" = 1 ] && return 0; sleep 5; done; return 1; }

: > "$OUT/summary.txt"
REL=$(sh getprop ro.build.version.release); SDK=$(sh getprop ro.build.version.sdk)
say "TV: $(sh getprop ro.product.model), Android $REL (API $SDK), $(sh getprop ro.product.cpu.abi)"

# 1. Install and open. (Google Play Protect scans apps installed through adb and can sit on an install for minutes
# on an emulator; it isn't what's being tested here.)
sh settings put global verifier_verify_adb_installs 0 >/dev/null; sh settings put global package_verifier_enable 0 >/dev/null
unzip -p "$APK" assets/helper.apk > "$OUT/helper.apk" 2>/dev/null
r=$(adb install -r "$APK" 2>&1 | tail -1); say "install app: $r"; case "$r" in *Success*) ;; *) exit 1;; esac
if [ -s "$OUT/helper.apk" ]; then
  r=$(T=300 adb install -r --no-streaming "$OUT/helper.apk" 2>&1; echo "exit $?"); say "install helper: $(echo "$r" | grep -v '^$' | tail -2 | tr '\n' ' ')"
fi
rm -f "$OUT/helper.apk"
adb logcat -c
say "start: $(sh am start -W -n $PKG/dev.ccrd.tv.MainActivity | grep -E 'Status|Error|TotalTime' | tr '\n' ' ')"
sleep 20; shot 1-opened
if ! alive; then      # a TV that just started may restart Google Play services, and Android closes apps using it
  say "closed by Android: $(adb logcat -d | grep -m1 -o "Killing [0-9]*:$PKG.*" | cut -c1-160)"
  sh am start -W -n $PKG/dev.ccrd.tv.MainActivity >/dev/null; sleep 20; shot 1-opened
fi
if alive; then say "open: ok"; else
  say "open: FAILED (the app isn't running)"; FAIL=1
  adb logcat -d | grep -E "AndroidRuntime|$PKG|libgojni|DEBUG   :|Fatal signal" | tail -40 | cut -c1-300 >> "$OUT/summary.txt"
fi
say "in front: $(sh dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity' | grep -o '[a-z.]*/[A-Za-z.]*' | head -1)"

# 1b. "Off" that keeps the TV awake (helper action blank): black screen, TV still awake; a button brings it back.
say "--- blank (off that stays awake)"
# Average brightness 0-255 from a raw screencap (no image library needed): width, height, format, then RGBA pixels.
bright(){ shot "$1"; adb exec-out screencap > "$OUT/$1.raw" 2>/dev/null; python3 - "$OUT/$1.raw" <<'PY'
import struct, sys
d = open(sys.argv[1], "rb").read(); w, h = struct.unpack("<II", d[:8]); n = w * h * 4
off = len(d) - n if len(d) >= n else 12
px = d[off:off + n]; step = max(4, (len(px) // 4 // 4000) * 4)
v = [sum(px[i:i + 3]) // 3 for i in range(0, len(px) - 3, step)]
print(sum(v) // max(1, len(v)))
PY
rm -f "$OUT/$1.raw"; }
before=$(bright 1b-before)
sh am start -n $PKG/dev.ccrd.tv.MainActivity --es blank on >/dev/null; sleep 4
during=$(bright 1b-blank)
awake=$(sh dumpsys power | grep -m1 -o 'mWakefulness=[A-Za-z]*')
sh input keyevent DPAD_CENTER; sleep 3
after=$(bright 1b-after)
say "blank: brightness before=$before during=$during after-button=$after, $awake"
if [ -n "$during" ] && [ "$during" -le 3 ] && [ "$awake" = mWakefulness=Awake ] && [ "${after:-0}" -gt "$during" ]; then say "blank: ok"
else say "blank: FAILED"; FAIL=1; fi

# 1c. Screensaver over the app's own screens (sign-in / home card let it run; only the desktop holds the screen on).
# Does Android stop or freeze the app under the screensaver, and does a button bring it back? Reported, not failed:
# the screensaver differs per TV, and a frozen app is the known trade-off (PLAY-READINESS item 16).
say "--- screensaver over the home screen"
# Pick a screensaver the TV has (emulators ship none set), pretend to be on mains power (screensavers only run then),
# then start it; if no start command works, let the idle timeout start it like on a real TV.
DREAM=$(sh cmd package query-services -a android.service.dreams.DreamService | grep -o '[a-z][a-z0-9_]*\.[a-z0-9_.]*/[A-Za-z0-9_.$]*' | head -1)
# Does the app's own screen hold the TV awake? (Android's flag on the window; the desktop holds it on purpose.)
say "app holds the screen on (home screen): $(sh dumpsys window windows | grep -A8 "$PKG/" | grep -q KEEP_SCREEN_ON && echo yes || echo no)"
say "screensavers on this TV: ${DREAM:-none found}"
sh dumpsys battery set ac 1 >/dev/null; STAY=$(sh settings get global stay_on_while_plugged_in); sh settings put global stay_on_while_plugged_in 0
sh settings put secure screensaver_enabled 1 >/dev/null; sh settings put secure screensaver_activate_on_sleep 1 >/dev/null
[ -n "$DREAM" ] && { sh settings put secure screensaver_components "$DREAM" >/dev/null; sh settings put secure screensaver_default_component "$DREAM" >/dev/null; }
dreaming(){ sh dumpsys power | grep -m1 -o 'mWakefulness=[A-Za-z]*'; }
sh cmd dreams start-dreaming >/dev/null 2>&1; sleep 3
[ "$(dreaming)" = mWakefulness=Dreaming ] || { sh am start -n com.android.systemui/.Somnambulator >/dev/null 2>&1; sleep 3; }
how=command
if [ "$(dreaming)" != mWakefulness=Dreaming ]; then
  how="idle timeout"; OLDTO=$(sh settings get system screen_off_timeout); sh settings put system screen_off_timeout 15000; sleep 30
  sh settings put system screen_off_timeout "${OLDTO:-600000}"
fi
say "screensaver started ($how): $(dreaming)"; shot 1c-screensaver
sleep 60
say "still: $(dreaming)"
# The kernel's priority for the app's process: about 200 = kept like visible work (a foreground service), 900 and
# up = cached, which Android 12+ freezes. Works on every Android version.
pstate(){ p=$(sh pidof $PKG | awk '{print $1}'); a=$(sh cat /proc/$p/oom_score_adj 2>/dev/null)
  case "$a" in ''|*[!0-9-]*) echo "priority unreadable on this Android";; *) echo "priority $a ($([ "$a" -lt 900 ] && echo kept || echo 'CACHED: frozen on Android 12+'))";; esac; }
if alive; then say "app under screensaver (60 s): running, $(pstate)"; else say "app under screensaver (60 s): not running"; fi
# The app must keep a foreground service while it is away from the screen: without one Android 12+ files it as a
# cached app and freezes it, and a frozen app drops off the private network (Claude can't reach the TV).
fgs=$(sh dumpsys activity services $PKG | grep -c "isForeground=true")
say "stay-alive service under screensaver: $([ "$fgs" -gt 0 ] && echo running || echo 'NOT running')"
refused=$(adb logcat -d -s ClaudeDesktop:* | grep -m1 "keep playing:" | cut -c1-200)
[ -n "$refused" ] && say "service start refused: $refused"
[ "$fgs" -gt 0 ] || { say "screensaver: FAILED (the app would be frozen on Android 12+)"; FAIL=1; }
sh input keyevent DPAD_CENTER; sleep 4; shot 1c-after
say "after a button: $(alive && echo running || echo 'not running'), in front: $(sh dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity' | grep -o '[a-z.]*/[A-Za-z.]*' | head -1)"
sh dumpsys battery reset >/dev/null; sh settings put global stay_on_while_plugged_in "${STAY:-0}" >/dev/null; sh input keyevent WAKEUP
sh am start -n $PKG/dev.ccrd.tv.MainActivity >/dev/null; sleep 3

# 2. The settings the helper setup applies (cloud/tv-helper-setup.sh tune): do the commands work on this Android?
say "--- tune commands"
say "pairing expiry: $(sh settings put global adb_allowed_connection_time 0; sh settings get global adb_allowed_connection_time)"
say "helper settings permission: $(sh pm grant $H android.permission.WRITE_SECURE_SETTINGS; sh dumpsys package $H | grep -c 'WRITE_SECURE_SETTINGS: granted=true')"
say "helper opens the app directly: $(sh appops set $H SYSTEM_ALERT_WINDOW allow; sh appops get $H SYSTEM_ALERT_WINDOW | head -1)"
lps > "$OUT/standby-before.txt"
v(){ sed -n "s/^ *$1=//p" "$OUT/standby-before.txt" | head -1; }
say "standby cut-off: supported=$(v mSupportedConfig) enabled=$(v mIsEnabled) exempt-list=$(v mEnableCustomPolicy) mode=$(v mIdentifier)"
ID=$(v mIdentifier)
if [ -n "$ID" ]; then
  sh cmd device_config put low_power_standby "policy_${ID}_exempt_packages" "$PKG,$H" >/dev/null
  say "exempt list written: $(sh cmd device_config get low_power_standby policy_${ID}_exempt_packages)"
fi

# 3. Off and on again: the app must survive, and not be frozen
say "--- power off and on"
sh input keyevent SLEEP; sleep 45
say "screen: $(sh dumpsys power | grep -m1 -o 'mWakefulness=[A-Za-z]*')  standby active: $(lps | sed -n 's/^ *mIsActive=//p' | head -1)"
if alive; then say "app while off: running ($(pstate))"
else say "app while off: not running"; fi
say "stay-alive service while off: $([ "$(sh dumpsys activity services $PKG | grep -c "isForeground=true")" -gt 0 ] && echo running || echo 'NOT running')"
[ "$(sh dumpsys activity services $PKG | grep -c "isForeground=true")" -gt 0 ] || { say "power off: FAILED (the app would be frozen on Android 12+)"; FAIL=1; }
sh input keyevent WAKEUP; sleep 8; shot 2-woke
alive && say "after wake: running" || say "after wake: not running"

# 4. Restart: does the exempt list take, and does the helper's start-up run?
say "--- restart"
adb logcat -d > "$OUT/logcat-before-restart.txt" 2>/dev/null
adb reboot; sleep 10
if booted; then
  sleep 40; shot 3-restarted
  lps > "$OUT/standby-after-restart.txt"
  say "exempt after restart: $(sed -n 's/^ *mExemptPackages=//p' "$OUT/standby-after-restart.txt" | head -1)  allowed uids: $(sed -n 's/^ *Allowed UIDs=//p' "$OUT/standby-after-restart.txt" | head -1)"
  say "helper at start-up: $(adb logcat -d -s ClaudeHelper:* | grep -c 'boot') log lines"
  say "app after restart: $(alive && echo running || echo 'not running (expected unless the helper is paired)')"
else say "restart: the TV didn't come back in 15 minutes"; fi

# 5. Crashes
adb logcat -d > "$OUT/logcat.txt" 2>/dev/null
cat "$OUT/logcat-before-restart.txt" "$OUT/logcat.txt" > "$OUT/all.txt" 2>/dev/null
C=$(grep -c -E "FATAL EXCEPTION|Fatal signal" "$OUT/all.txt"); OURS=$(grep -A3 -E "FATAL EXCEPTION|Fatal signal" "$OUT/all.txt" | grep -c -E "$PKG|$H|ccrd")
say "--- crashes: $OURS ours, $C on the TV in total"
[ "$OURS" -gt 0 ] && { grep -A12 -E "FATAL EXCEPTION|Fatal signal" "$OUT/all.txt" | grep -B2 -A10 -E "$PKG|$H" | head -40 >> "$OUT/summary.txt"; FAIL=1; }
rm -f "$OUT/all.txt"
say "RESULT: $([ $FAIL = 0 ] && echo PASS || echo FAIL)"
exit $FAIL

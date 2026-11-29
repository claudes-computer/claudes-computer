# Changelog

All notable changes to Claude's Computer. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Fixed
- TV app: with a keyboard plugged in, the TV's own on-screen keyboard no longer pops up over the desktop, and no longer wipes what you typed into a box (for example a password) when it closed. Some keyboards weren't recognized as keyboards.
- Claude can snap windows to halves and quarters reliably: a new helper presses XFCE's tile shortcut and checks the window landed (moving an already-tiled window used to take a second press).
- Desktop: backups run every 2 hours on their own while the machine is awake. Before, they only ran while a TV
  was watching or Claude was busy, so a quiet night could go unsaved.
- Desktop: Google Drive backups say plainly when Google's sign-in stops working, instead of only "save FAILED".
  rclone's shared Google sign-in is being retired during 2026; `docs/drive-client-id.md` moves you onto your own in
  about 5 minutes (the ID and secret go in a box on the desktop).

## [1.3.2-alpha] - 2026-11-28

### Fixed
- TV app: stays reachable for Claude when the TV goes to its screensaver or is turned off from the app's home
  card. The small "standing by" service now runs the whole time the app does, so Android 12+ never freezes it.

## [1.3.1-alpha] - 2026-11-28

### Added
- TV app: a new banner on the Google TV home screen with the name in it, and a new app icon that fits every
  launcher's shape (round, squircle, themed). Both stay sharp on 4K TVs.
- TV app: the Back menu shows the version and build number in small print.
- TV app: every computer on your network shows up as a tile. Hold Back on a desktop, or press ◀ ▶, to switch.
- TV app: an "off" that keeps the TV awake for TVs that drop Wi-Fi in standby. The screen goes black, the backlight
  dims and the sound is muted. Any button brings it back.

### Changed
- TV app: waits name their stage ("Waking your computer", "Starting the desktop", "Connecting securely") and give an
  honest estimate. A long wait offers "Keep waiting" or "Ask Claude to look".
- TV app: each error is one plain sentence with one button and a small reference code (CCRD-…). The TV's report to
  the computer carries the same code.
- TV app: Back on the desktop opens a small menu, and Back again goes to the Home screen. It used to step back to a
  stale status page.
- TV app: the focused button or tile grows a little and glows, the Google TV way. Exactly one thing is in focus.
- TV app: the half-loaded desktop stays covered until its first picture arrives. Overlays stay inside the TV's safe
  area.
- TV app: the app is listed for TVs only, and TVs without Wi-Fi (Ethernet only) are no longer excluded. This matters
  only for app stores; installing from the file is unchanged.
- TV app: the sound notification uses a proper one-colour status-bar icon.
- TV app: built for Android 14 (target API 34), and it still runs on Android 5 and later. Updates, the sound that
  keeps playing in the background and the repair helper follow the newer Android rules.
- TV app: 64-bit TVs now run the app's 64-bit code. The download is larger (about 19 MB).
- TV app: the screen stays on only while your desktop is showing or the TV is waking it. On the home and status
  screens the TV's screensaver and Ambient Mode come on as usual.
- TV app: plain (unencrypted) web traffic is allowed only inside the TV itself. Traffic to your computer still
  goes over the private network.
- TV app: on Android 10 and later the home network check-up may no longer see devices' hardware addresses, so it
  may guess device makers less often.

### Fixed
- TV app: lifting the black screen always restores the TV's brightness. Before, it could stay dark.
- TV app: the TV can be reached as soon as it is on your network, even when every desktop is asleep.
- TV app: the app stays reachable after hanging up and in standby, so Android's app freezer no longer cuts it off.

## [1.0-alpha] - 2026-11-25

First public build.

- TV app for Android TV / Google TV with Tailscale built in: sign in with a QR code, no VPN app needed.
- The desktop: XFCE, Chrome, Firefox, LibreOffice, sound, 1080p at 30 frames a second (H.264).
- "desktop on" sets up a new cloud machine by itself and keeps it awake only while someone is watching.
- The TV is the house's node: home internet for the computer, home network for Claude when asked.
- Wake from the TV with a PIN. Google Drive backup and encrypted browser logins. Home network check-up.
- Each TV reports its state to the computer (version, screen, what's plugged in).
- The app updates itself: ask Claude to "update the TVs", then press Install on the TV. No computer needed.
- The desktop's sound keeps playing in the background, like a music app.
- Smoother sound over Wi-Fi (a quarter-second cushion), and two workspaces: yours and Claude's.
- The helper: a second small app. Updates install without pressing Install, the app reopens after an update or a
  crash, Claude can turn the TV on and off, and on Android 11+ gets a command line on the TV.
- Claude's light: the TV shows a notice whenever Claude looks at its screen, sends an update or checks the home
  network.

Known gaps: the microphone from the TV (Ctrl+Alt+M) is experimental; no camera. Coming soon: more than one
computer, managed from the TV.

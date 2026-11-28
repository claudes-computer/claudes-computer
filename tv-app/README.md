# The TV app

Android TV / Google TV app (`dev.ccrd.tv`): shows the cloud desktop and makes the TV the house's node on your
Tailscale network. No Gradle: `build.sh` builds it from nothing (`APP_ID=...` for another app id).

| Path | What |
|---|---|
| `src/dev/ccrd/tv/MainActivity.java` | The screen: home card, status page or desktop stream; reconnects, mic switch (Ctrl+Alt+M) |
| `src/dev/ccrd/tv/Wake.java` | Waking the computer from the TV with a PIN |
| `src/dev/ccrd/tv/ClaudePanel.java` | "Claude is fixing it" over the desktop stream |
| `src/dev/ccrd/tv/TvInfo.java` | The TV's report and screenshot for the desktop |
| `assets/status.html` | Status screens: home card, sign-in QR, no internet, PIN, "Claude is fixing it" |

## Home and Back

- **Home card:** shows when the app opens and the computer is asleep, and when the viewer picks **Home** in the
  Back menu. One card (name, Asleep / Waking… / On, when this TV last used it) and a row of buttons:
  - **Wake** (the PIN wake in `Wake.java`, or how to say "desktop on" when this TV has no wake token), or **Open**
    when the computer is on.
  - **Restart:** shown dimmed. Nothing on the TV or the desktop can restart the computer yet.
  - **Ask Claude:** when the computer is on, it sends a message to the desktop's message box (`talk.py`, port 6085).
    That wakes the Claude session through `inbox-watch.sh`. When the computer is asleep, it shows how to ask from
    the phone.
  - **Other computers:** only when there is more than one.

  Left and right move the one focus; up and down do nothing (there is one row).
- **Back:** on the desktop, Back opens the menu. Back again goes to the home card, and Back on the home card leaves
  the app. There is no exit confirmation and no on-screen Back button.

## "Claude is fixing it"

While Claude works on something the viewer can see, it can show a panel on the right of the TV (over the desktop
and over the status screens). It shows one line of what Claude is doing and a progress bar. To show it, add this
optional field to `/opt/ccrd/tv/tv-config.json` on the desktop:

```json
"claude_status": { "text": "Restarting the sound service…", "progress": 40 }
```

- `text`: one short, plain sentence, up to 140 characters.
- `progress`: 0–100. Leave it out (or use -1) for a bar that just moves.

The app reads the file every 5 seconds while it's in front. Remove the field (or set it to `null`) when you're done,
and the panel goes away. It also goes away if the file can't be read for about 15 seconds.
| `ccrdnet/` | Go (gomobile): the Tailscale node, the home route, the private service on port 6084 |

The first build makes a signing key in `tv-app/build/` (git ignores it). Keep it: Android only accepts updates
signed with the same key. Development switches (`am start ... --ez debug true`, `--es authkey ...`) work only
while the TV's USB debugging is on.

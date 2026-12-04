package dev.ccrd.tv;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

import ccrdnet.Ccrdnet;

public class MainActivity extends Activity implements Runnable {
    // The cloud desktop's name on your tailnet (set by cloud/tailscale-up.sh) and its stream port.
    private static final String DESKTOP_HOST = "ccrd";
    private static final String DESKTOP = DESKTOP_HOST + ":6081";
    // Ways to reach the desktop, tried in order: the Tailscale node built into this app (port 16082, see run()),
    // then a plain forwarder for a TV that also runs Tailscale's own app.
    private static final String[] HOSTS = { "http://127.0.0.1:16082/", "http://127.0.0.1:16081/" };
    private WebView web;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean opened = false;  // the desktop is on screen
    private boolean forwarding = false;
    private String shown = "";
    private android.widget.FrameLayout root;
    private Wake wake;               // waking the computer from this TV with a PIN (Wake.java)

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Off unless asked for ("am start ... --ez debug true"): with debugging on, anything on the home network that
        // can reach this TV's adb could look inside the pages this app shows.
        WebView.setWebContentsDebuggingEnabled(devExtra("debug"));
        // With a real keyboard connected, don't let Android pop its on-screen keyboard over the desktop every time
        // a text box gets focus. Typing still reaches the desktop through the real keyboard.
        // With one, the page gets no input connection at all: the TV's keyboard then can't open, and can't "sync" its
        // own empty box into the desktop's text field (that wiped what the person had typed). Real keys still reach
        // the page as ordinary key presses.
        web = new WebView(this) {
            @Override public boolean onCheckIsTextEditor() { return !hasRealKeyboard(); }
            @Override public android.view.inputmethod.InputConnection onCreateInputConnection(
                    android.view.inputmethod.EditorInfo o) {
                return hasRealKeyboard() ? null : super.onCreateInputConnection(o);
            }
        };
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setWebViewClient(new DesktopClient(this));
        // The desktop page may use this TV's microphone, but only when the user switches it on (Ctrl+Alt+M) and only
        // for our own desktop page; Android asks the user once for permission.
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onPermissionRequest(final android.webkit.PermissionRequest r) {
                String host = r.getOrigin() == null ? "" : r.getOrigin().getHost();
                boolean ours = "127.0.0.1".equals(host);
                boolean wantsMic = java.util.Arrays.asList(r.getResources()).contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE);
                if (ours && wantsMic && mic && hasMicPermission())
                    r.grant(new String[] { android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE });
                else r.deny();
            }
            // No grey "play" placeholder while the stream starts: an empty picture instead.
            @Override public android.graphics.Bitmap getDefaultVideoPoster() {
                return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
            }
        });
        new LocalForwarder(16081, DESKTOP_HOST, 6081).start();
        root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(web);
        picker = new ComputerPicker(this, root, handler);
        sound = new BackgroundSound(this, handler, speakersLost);
        // A system broadcast: Android 14's exported/not-exported flag isn't needed for it.
        registerReceiver(screenOff, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF));
        // Small pills in the top-right corner: Claude's notice, and the microphone while it's on.
        android.widget.LinearLayout pills = new android.widget.LinearLayout(this);
        pills.setOrientation(android.widget.LinearLayout.VERTICAL);
        pills.setGravity(android.view.Gravity.END);
        claudeBadge = Ui.pill(this, Ui.CORAL);
        claudeBadge.setVisibility(View.GONE);
        micBadge = Ui.pill(this, 0xFFE5484D);
        micBadge.setText("Microphone on");
        micBadge.setVisibility(View.GONE);
        android.widget.LinearLayout.LayoutParams gap = new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.setMargins(0, 0, 0, Ui.dp(this, 10));
        pills.addView(claudeBadge, gap);
        pills.addView(micBadge, new android.widget.LinearLayout.LayoutParams(gap));
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.TOP | android.view.Gravity.END);
        lp.setMargins(0, Ui.dp(this, Ui.SAFE_Y), Ui.dp(this, Ui.SAFE_X), 0);   // inside the TV's safe area
        root.addView(pills, lp);
        curtain = new Curtain(this, root);
        menu = new StreamMenu(this, root);
        claudePanel = new ClaudePanel(this, root);
        setContentView(root);
        host = MANY_COMPUTERS ? getSharedPreferences("desktop", 0).getString("host", "ccrd") : "ccrd";
        String forced = launchedFor(getIntent());   // a home-screen tile for one computer (activity-alias, e.g. Obvious)
        if (forced != null) { host = forced; getSharedPreferences("desktop", 0).edit().putString("host", host).apply(); }
        Ccrdnet.setDesktop(host);
        wake = new Wake(this, web, handler, host);
        hideBars();
        go.Seq.setContext(getApplicationContext());
        Ccrdnet.setInterfaces(NetInfo.describe(), NetInfo.defaultInterface(this));
        android.util.Log.i("ClaudeDesktop", "bound to home network: " + NetInfo.bindToHomeNetwork(this));
        Ccrdnet.setDNS(NetInfo.dnsServers(this));
        String tailnetDir = getFilesDir().getAbsolutePath() + "/tailnet";
        writeAuthKey(tailnetDir, devMode() ? getIntent().getStringExtra("authkey") : null);
        if (devExtra("profile")) Ccrdnet.startProfiler();
        Ccrdnet.start(tailnetDir, "ccrd-tv");
        Ccrdnet.setTVInfo(new TvInfo(this, handler));   // the TV describing itself to the desktop (TvInfo.java)
        web.loadUrl("file:///android_asset/status.html");
        handler.postDelayed(this, 700);
    }

    /** The development switches (tv-app/README.md) only work while the TV's own "USB debugging" setting is on:
     *  any app on the TV can start this screen with extras, but only the TV's owner can turn that setting on. */
    private boolean devMode() {
        return getIntent() != null
            && android.provider.Settings.Global.getInt(getContentResolver(), android.provider.Settings.Global.ADB_ENABLED, 0) == 1;
    }
    private boolean devExtra(String name) { return devMode() && getIntent().getBooleanExtra(name, false); }

    /** For setting up a TV from a computer: an auth key passed with "am start --es authkey ..." signs the
     *  built-in node in without the QR code. ccrdnet reads it once and deletes it. */
    static void writeAuthKey(String dir, String key) {
        if (key == null || !key.startsWith("tskey-")) return;
        try {
            new java.io.File(dir).mkdirs();
            java.io.FileOutputStream f = new java.io.FileOutputStream(dir + "/authkey");
            f.write(key.trim().getBytes("UTF-8")); f.close();
        } catch (Exception e) { android.util.Log.w("ClaudeDesktop", "authkey: " + e); }
    }

    private static boolean extrasStarted = false;
    private long pausedAt = 0;

    @Override protected void onPause() {
        super.onPause(); pausedAt = System.currentTimeMillis(); resumed = false;
        handler.removeCallbacks(claudePoll);
    }
    private boolean resumed = false;
    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i); setIntent(i);
        String forced = launchedFor(i);
        if (forced != null && !forced.equals(host)) switchTo(forced);
    }

    /** Home-screen tiles for one computer: an activity-alias whose name ends in that computer's name
     *  (dev.ccrd.tv.Obvious opens ccrd-obvious). null for the main tile. */
    static String launchedFor(android.content.Intent i) {
        if (i == null || i.getComponent() == null) return null;
        String c = i.getComponent().getClassName();
        if (c.endsWith(".Obvious")) return "ccrd-obvious";
        return null;
    }
    boolean inFront() { return resumed; }

    // ---- "Off" that keeps the TV awake (TvInfo helper action "blank") -------------------------------------
    // Some TVs (the Sony A95L) turn their Wi-Fi off a few minutes into standby, and then nothing can turn them on
    // again from the network. So "off" from Claude shows pure black (on an OLED the pixels are off) and mutes
    // the sound (it never touches brightness), while the TV stays awake and reachable. Any button, or "blank off", undoes it.
    private android.view.View blank;
    private int mutedFrom = -1;
    void blankOn() {
        if (blank != null) return;
        blank = new android.view.View(this);
        blank.setBackgroundColor(0xFF000000);
        root.addView(blank, new android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && !am.isStreamMute(android.media.AudioManager.STREAM_MUSIC)) {
            am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_MUTE, 0); mutedFrom = 1; }
        holdScreen();
        android.util.Log.i("ClaudeDesktop", "blank on");
    }
    void unblank() {
        // Always undo any brightness override, even when nothing is blanked (a build before this one left the
        // screen at brightness 0 after the black screen was lifted).
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; getWindow().setAttributes(lp);
        if (blank == null) return;
        root.removeView(blank); blank = null;
        lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; getWindow().setAttributes(lp);
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && mutedFrom == 1) am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_UNMUTE, 0);
        mutedFrom = -1;
        holdScreen();
        android.util.Log.i("ClaudeDesktop", "blank off");
    }
    boolean blanked() { return blank != null; }

    // ---- the screen stays on only while something is happening on it: the desktop on screen, a wake on its way,
    // or the black "off" above (which exists to keep the TV awake). On the home card and the status and error
    // screens the TV's own screensaver (Ambient Mode) and sleep timer work as usual. ----
    private boolean screenHeld = false;
    private void holdScreen() {
        boolean want = opened || blank != null || (wake != null && wake.waking());
        if (want == screenHeld) return;
        screenHeld = want;
        if (want) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    // ---- sound in the background, like a music app: leave the app and the desktop keeps playing, until another
    // app takes the speakers (Android's audio focus). Then the desktop steps aside and disconnects, so the
    // computer can sleep as usual; coming back opens it again. ----
    private boolean away = false, steppedAside = false;
    private BackgroundSound sound;
    private final Runnable speakersLost = new Runnable() { public void run() {
        if (!away || !opened || steppedAside) return;
        hangUp("another app took the speakers");
    } };
    /** Hang up: no sound, no stream, so the computer can sleep. The app keeps running quietly so it stays on the
     *  private network. Coming back to the app opens the desktop again. */
    private void hangUp(String why) {
        steppedAside = true;
        KeepPlaying.start(this, true);                 // stay alive (and reachable) without sound or stream
        web.loadUrl("about:blank");
        android.util.Log.i("ClaudeDesktop", why + ": desktop stepped aside");
    }
    /** Power off is "goodnight", not "keep playing in the background": hang up, even if the desktop was playing
     *  sound behind another app. The app itself stays on the private network, so Claude can still reach the TV. */
    private final android.content.BroadcastReceiver screenOff = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) {
            if (opened && !steppedAside) { away = true; hangUp("the TV turned off"); }
        }
    };
    private boolean screenIsOn() {
        return ((android.os.PowerManager) getSystemService(POWER_SERVICE)).isInteractive();
    }

    private final Runnable heartbeat = new Runnable() { public void run() {
        HelperLink.beat(MainActivity.this, true);
        handler.postDelayed(this, 30000);
    } };

    @Override protected void onStop() {
        super.onStop();
        handler.removeCallbacks(heartbeat); HelperLink.beat(this, false);
        if (opened) noteUsed();
        if (opened && !steppedAside) {
            away = true;
            if (!screenIsOn()) hangUp("the TV turned off");
            else { sound.take(); KeepPlaying.start(this); }
        }
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(screenOff); } catch (Exception e) { }
        super.onDestroy();
    }

    @Override protected void onStart() {
        super.onStart();
        handler.removeCallbacks(heartbeat); handler.post(heartbeat);
        if (away && !steppedAside) pausedAt = 0;   // it kept playing, still connected: no reconnect needed
        away = false;
        // The stay-reachable service runs the whole time the app does. It is started here, while the app is on screen
        // (Android always allows that), so leaving by the screensaver, Home or the power button never needs a start
        // from the background, which Android 12+ can refuse at exactly that moment (then the app is frozen and
        // Claude can't reach the TV).
        KeepPlaying.start(this, true);
        if (steppedAside) {                                              // it hung up while away: open it again
            steppedAside = false; pausedAt = 0;
            if (current != null) open(current);
        }
        if (opened) sound.take();
    }

    /** Back from the home screen or the screensaver: the stream may have dropped while away, so reconnect. */
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        // Testing (adb on): "am start --es blank on|off" switches the "off" that keeps the TV awake, as Claude does
        // over the private network, so the TV lab can test it on emulators that aren't on a tailnet.
        if (devMode() && getIntent().getStringExtra("blank") != null) {
            if ("off".equals(getIntent().getStringExtra("blank"))) unblank(); else blankOn();
            getIntent().removeExtra("blank");
        }
        if (opened && pausedAt > 0 && System.currentTimeMillis() - pausedAt > 10000) {
            web.reload();
            curtain.show(Screen.COLD, 2, "Bringing your computer's screen back.", "Almost there.");
            watchFirstFrame();
        }
        if (!opened) { shown = ""; handler.post(this); }
        handler.removeCallbacks(claudePoll); handler.post(claudePoll);
    }

    /** Polls until the desktop can be opened, telling the viewer what it is waiting for: the TV's internet,
     *  the Tailscale sign-in, or the cloud computer itself (asleep until someone tells Claude "desktop on").
     *  Never needs a button press: it keeps checking by itself. */
    @Override
    public void run() {
        handler.removeCallbacks(this);
        if (opened || probing) return;
        if (wake.busy()) { handler.postDelayed(this, 1000); return; }      // a setup or PIN screen is up
        if (!NetInfo.online(this)) { status("offline", "", ""); handler.postDelayed(this, 2000); return; }
        String state = Ccrdnet.state();
        if (!"Running".equals(state)) {
            status(state, Ccrdnet.authURL(), Ccrdnet.lastError());
            handler.postDelayed(this, 1000);
            return;
        }
        if (!forwarding) { forwarding = Ccrdnet.forward(16082, DESKTOP).isEmpty(); }
        // The TV's own service (report, updates, helper, "off" that keeps it awake) starts as soon as the TV is on
        // the private network, not only after a desktop opens: with every desktop asleep, Claude still reaches the TV.
        startExtras();
        if (!asleep && !stayHome) status("checking", "", "");
        probing = true;
        new Thread(new Runnable() { public void run() {
            // "--ez fakeasleep true" (testing): behave as if the computer were asleep without stopping it for everyone.
            final String url = devExtra("fakeasleep") ? null : findDesktop();
            handler.post(new Runnable() { public void run() {
                probing = false;
                if (url != null && stayHome) {           // on the home card by choice: say it's on, don't open it
                    asleep = false; homeUrl = url; reconnecting = false;
                    if (MANY_COMPUTERS) picker.recount();
                    status("home", "", "");
                    handler.postDelayed(MainActivity.this, RETRY_MS);
                    return;
                }
                if (url != null) { asleep = false; open(url); return; }
                asleep = true; reconnecting = false;
                if (MANY_COMPUTERS) picker.recount();
                status("asleep", "", "");
                handler.postDelayed(MainActivity.this, RETRY_MS);
            } });
        } }, "probe").start();
    }

    private static final int RETRY_MS = 10000;
    private boolean probing = false, asleep = false;

    /** The first address that answers: the built-in node, then the plain forwarder (for a TV that also runs
     *  Tailscale's own app). null when the desktop doesn't answer (the cloud computer is asleep). */
    static String findDesktop() {
        for (String u : HOSTS) if (answers(u, 8000)) return u;
        return null;
    }

    static boolean answers(String u, int timeoutMs) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
            c.setConnectTimeout(timeoutMs); c.setReadTimeout(timeoutMs); c.setUseCaches(false);
            int code = c.getResponseCode();
            return code >= 200 && code < 500;
        } catch (Exception e) {
            return false;
        } finally { if (c != null) c.disconnect(); }
    }

    // ---- the status screens (Screen.java, drawn by assets/status.html) ----
    // Every wait names its stage and says how long it usually takes; a wait that runs long offers "Keep waiting /
    // Ask Claude to look"; every error is one sentence, one button and a small reference code. The codes:
    //   CCRD-N1 no internet · CCRD-T1 couldn't join the private network · CCRD-T2 waiting for approval in Tailscale
    //   CCRD-T3 joining the private network is taking long · CCRD-W1..W5 waking from the TV (Wake.java)
    //   CCRD-D1 the desktop stopped answering · CCRD-D2 its picture never started · CCRD-D3 its page didn't load
    private Screen screen;                  // the one on the status page now (its buttons take up/down/OK)
    private String waitKind = "", loggedErr = "";
    private long waitSince = 0;
    private int slow = 0;                   // the current wait: 0 as usual, 1 "taking longer than usual", 2 "ask Claude"
    private boolean reconnecting = false;   // the desktop just dropped; looking for it again
    private String lostRef = "";
    private static final long SLOW_MS = 45000;

    private void status(String kind, String url, String detail) {
        // The node's own error text is for Claude (the log, the TV report), never the screen.
        if (!detail.isEmpty() && !detail.equals(loggedErr)) { loggedErr = detail; android.util.Log.w("ClaudeDesktop", "node: " + detail); }
        if (wake.busy()) return;
        // While waking, keep the waking screens unless something else went wrong.
        if (wake.waking()) { if (kind.equals("asleep") || kind.equals("checking")) { wake.tick(); return; } wake.reset(); }
        long now = System.currentTimeMillis();
        String wk = waitGroup(kind, url);
        if (!wk.equals(waitKind)) { waitKind = wk; waitSince = now; slow = 0; }
        if (slow == 0 && !wk.isEmpty() && now - waitSince > SLOW_MS) slow = 1;
        String key = keyFor(kind, url);
        if (key.equals(shown)) return;
        shown = key;
        show(screenFor(kind, url));
    }

    /** What the screen would show: the same key, the same screen (status() redraws only when it changes). */
    private String keyFor(String kind, String url) {
        boolean home = kind.equals("asleep") || kind.equals("home");
        return kind + "|" + url + "|" + slow + "|" + (reconnecting ? lostRef : "") + "|"
            + (home ? homeState() + "|" + homeHint() + "|" + lastUsedText() + "|" + picker.count() : "");
    }

    /** Which waits can run long: joining the private network. ("" for screens that aren't a wait.) */
    private static String waitGroup(String kind, String url) {
        if (kind.equals("offline") || kind.equals("asleep") || kind.equals("home") || kind.equals("checking") || kind.equals("Error")
            || kind.equals("NeedsMachineAuth") || (kind.equals("NeedsLogin") && !url.isEmpty())) return "";
        return "connecting";
    }

    private Screen screenFor(String kind, String url) {
        if (kind.equals("offline"))
            return Screen.error("No internet connection", "This TV isn't connected to the internet.", "CCRD-N1",
                "Open network settings", new Runnable() { public void run() { openNetworkSettings(); } })
                .icon("offline").small("This screen continues by itself once it's back.");
        if (kind.equals("NeedsLogin") && !url.isEmpty()) {
            Screen s = new Screen("Connect this TV", "Scan the code with your phone and sign in to Tailscale, the private "
                + "network between this TV and your computer. You only do this once.");
            s.qr = url; s.url = "Or open " + url;
            return s;
        }
        if (kind.equals("NeedsMachineAuth"))
            return new Screen("Waiting for approval", "Approve this TV in your Tailscale admin console.")
                .icon("lock").ref("CCRD-T2").small("It continues by itself once it's approved.").button("Check again", recheck);
        if (kind.equals("Error"))
            return Screen.error("Couldn't connect securely", "This TV couldn't join your private network, and it keeps trying.",
                "CCRD-T1", "Try again", recheck);
        if (kind.equals("checking")) {
            if (reconnecting)
                return new Screen("Reconnecting…", "The connection dropped. If your computer is still on, your apps are where you left them.")
                    .icon("busy").ref(lostRef);
            return Screen.stage(Screen.COLD, 1, "Connected to your private network.", "Usually a few seconds.");
        }
        if (kind.equals("asleep") || kind.equals("home")) return homeScreen();
        // Joining the private network (the node is starting, or getting a sign-in code).
        if (slow == 1)
            return new Screen("This is taking longer than usual", "This TV is still joining your private network. It keeps trying by itself.")
                .icon("busy").ref("CCRD-T3")
                .button("Keep waiting", keepWaiting)
                .button("Ask Claude to look", new Runnable() { public void run() { slow = 2; shown = ""; handler.post(MainActivity.this); } });
        if (slow == 2)
            return new Screen("Ask Claude to look", "In the Claude app, tell your Claude's Computer session what this TV shows.")
                .icon("claude").ref("CCRD-T3")
                .hint("For example: “the TV says ref CCRD-T3”. Claude can check your private network from there.")
                .button("Keep waiting", keepWaiting);
        return Screen.stage(Screen.COLD, 0, kind.equals("NeedsLogin") ? "Getting a sign-in code from Tailscale." : "Joining your private network.",
            "Usually a few seconds.");
    }

    private final Runnable recheck = new Runnable() { public void run() { shown = ""; handler.post(MainActivity.this); } };
    private final Runnable keepWaiting = new Runnable() { public void run() {
        slow = 0; waitSince = System.currentTimeMillis(); shown = ""; handler.post(MainActivity.this); } };

    private void openNetworkSettings() {
        try { startActivity(new android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); }
        catch (Exception e) {
            try { startActivity(new android.content.Intent(android.provider.Settings.ACTION_SETTINGS)); } catch (Exception e2) { }
        }
    }

    /** Puts a screen on the status page. Wake.java uses it too. */
    void show(Screen s) {
        holdScreen();       // every status screen comes through here: waking ones keep the screen on, the rest don't
        if (opened) return;
        // A redraw of the same buttons (the home card's "Last used" ticking on) keeps the focus where it was.
        Screen was = screen;
        if (was != null && was != s && was.isHome() && s.isHome() && was.labels.equals(s.labels) && was.off.equals(s.off))
            s.focus = was.focus;
        screen = s; sub = false;
        web.evaluateJavascript("screen(" + s.json() + ");claudeStatus(" + claudeJson() + ")", null);
    }

    /** A screen reached from the home card (how to wake it, how to ask Claude): Back returns to the card. */
    private void showSub(Screen s) { show(s); sub = true; }
    private boolean sub = false;

    /** The reference code on the screen now, for the TV report (so Claude sees what the viewer sees). */
    String ref() { Screen s = screen; return opened || s == null ? "" : s.ref; }

    // ---- the home screen: one computer card (Screen.home, drawn by status.html) ----
    // It shows when the app opens and the computer is asleep, and when the viewer picks Home from the Back menu (or
    // presses Back twice on the desktop). Its actions use only what the app already has: the wake request (Wake.java),
    // the desktop's own address (Open), and the desktop's message box (talk.py on port 6085) for Ask Claude.
    // Back on the card leaves the app, with no "are you sure?".
    private boolean stayHome = false;     // the viewer chose Home: don't open the desktop by itself when it's on
    private String homeUrl = null;        // the desktop's address while it's on behind the home card
    private String homeNote = "";         // what just happened ("Sent to Claude."), under the card for a minute
    private final Runnable clearNote = new Runnable() { public void run() { homeNote = ""; refreshHint(); } };

    /** "asleep", "waking" (this TV asked Claude to wake it a moment ago) or "on". */
    private String homeState() {
        if (!asleep) return "on";
        return wake.recentlySent() ? "waking" : "asleep";
    }

    private Screen homeScreen() {
        final String state = homeState();
        Screen s = Screen.home(ComputerPicker.label(host), state, lastUsedText());
        if (state.equals("on")) {
            s.button("Open", new Runnable() { public void run() {
                stayHome = false;
                if (homeUrl != null) open(homeUrl); else recheck.run();
            } });
        } else if (state.equals("waking")) {
            s.button("Show progress", new Runnable() { public void run() { stayHome = false; wake.resume(); } });
        } else {
            s.button("Wake", new Runnable() { public void run() {
                stayHome = false;
                if (wake.canWake()) wake.begin(); else showSub(howToWake());
            } });
        }
        s.button("Ask Claude", new Runnable() { public void run() {
            if (state.equals("on")) askClaude(); else showSub(askFromPhone());
        } });
        if (MANY_COMPUTERS && picker.count() > 1)
            s.button("Other computers", new Runnable() { public void run() { picker.show(); } });
        return s.hint(homeHint());
    }

    /** The line under the card: what just happened, else how to wake it from here (when this TV can't yet). */
    private String homeHint() {
        if (!homeNote.isEmpty()) return homeNote;
        return asleep ? wake.hint() : "";
    }

    /** Wake on a TV that can't wake the computer itself (no wake token yet): how to do it from the phone. */
    private Screen howToWake() {
        Screen s = new Screen("Wake your computer", "Ask Claude to turn it on:").icon("asleep");
        s.steps = true;
        s.hint("To wake it from this TV next time, ask Claude once: “set up waking from the TV”.");
        s.small("This TV opens the desktop by itself as soon as it's on.");
        return s.button("Done", backHome);
    }

    /** Ask Claude while the computer is asleep: Claude can't hear the TV yet, so it's the phone. */
    private Screen askFromPhone() {
        return new Screen("Ask Claude from your phone", "Your computer is asleep, so Claude can't hear this TV yet.")
            .icon("claude")
            .steps("Open Claude on your phone or computer.", "Go to your Claude's Computer session.", "Tell Claude what's wrong.")
            .button("Done", backHome);
    }

    private final Runnable backHome = new Runnable() { public void run() {
        sub = false; shown = ""; status(asleep ? "asleep" : "home", "", "");
    } };

    /** Ask Claude while the computer is on: a message into the desktop's message box (talk.py, port 6085), which
     *  wakes the Claude session that runs the desktop (inbox-watch.sh). What Claude then does shows in the
     *  "Claude is fixing it" panel, if Claude writes claude_status (tv-app/README.md). */
    private boolean talkForwarding = false;
    private void askClaude() {
        setNote("Sending to Claude…");
        final String ref = lostRef;
        new Thread(new Runnable() { public void run() {
            if (!talkForwarding) talkForwarding = Ccrdnet.forward(16085, "ccrd:6085").isEmpty();
            int code = 0;
            java.net.HttpURLConnection c = null;
            try {
                String msg = "From the TV: please take a look at this computer, something isn't working right."
                    + (ref.isEmpty() ? "" : " The TV last showed ref " + ref + ".");
                c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:16085/send").openConnection();
                c.setConnectTimeout(6000); c.setReadTimeout(10000); c.setUseCaches(false);
                c.setRequestMethod("POST"); c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
                c.setRequestProperty("X-From", "the TV");
                c.getOutputStream().write(msg.getBytes("UTF-8"));
                code = c.getResponseCode();
            } catch (Exception e) {
                android.util.Log.w("ClaudeDesktop", "ask claude: " + e.getClass().getSimpleName());
            } finally { if (c != null) c.disconnect(); }
            final int got = code;
            handler.post(new Runnable() { public void run() {
                android.util.Log.i("ClaudeDesktop", "ask claude: HTTP " + got);
                setNote(got == 200 ? "Sent to Claude. When it starts on it, you'll see what it's doing here."
                    : "Couldn't reach Claude just now. You can also ask in the Claude app on your phone.");
            } });
        } }, "ask-claude").start();
    }

    private void setNote(String n) {
        homeNote = n;
        handler.removeCallbacks(clearNote);
        handler.postDelayed(clearNote, 60000);
        refreshHint();
    }

    /** Leave the desktop for the home card (Home in the Back menu, or Back twice). The computer stays on; the stream
     *  is closed, and Open brings it back. */
    void goHome() {
        if (!opened) return;
        noteUsed();
        opened = false; misses = 0; reloads = 0;
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(streamCheck);
        handler.removeCallbacks(firstFrame);
        curtain.hideNow(); menu.hide(); claudePanel.hide();
        mic = false; micBadge.setVisibility(View.GONE);
        stayHome = true; asleep = false; reconnecting = false; lostRef = ""; homeUrl = current;
        holdScreen();
        screen = homeScreen();
        shown = keyFor("home", "");
        web.loadUrl("file:///android_asset/status.html");     // statusPageReady() draws the card
        web.requestFocus();
        handler.removeCallbacks(this);
        handler.postDelayed(this, RETRY_MS);
    }

    /** "Last used here 2 hours ago": when this TV last had the desktop on screen (kept per computer). */
    private void noteUsed() { getSharedPreferences("desktop", 0).edit().putLong("used-" + host, System.currentTimeMillis()).apply(); }
    private String lastUsedText() {
        if (opened) return "";
        long t = getSharedPreferences("desktop", 0).getLong("used-" + host, 0);
        if (t == 0) return "Not opened on this TV yet";
        long min = (System.currentTimeMillis() - t) / 60000;
        if (min < 2) return "Last used here just now";
        if (min < 60) return "Last used here " + min + " minutes ago";
        long h = min / 60;
        if (h < 24) return "Last used here " + (h == 1 ? "an hour" : h + " hours") + " ago";
        long d = h / 24;
        return "Last used here " + (d == 1 ? "yesterday" : d + " days ago");
    }

    // ---- "Claude is fixing it": claude_status from the desktop's tv-config.json (tv-app/README.md) ----
    // Read every 5 s while the app is in front, over the private network (port 6083, the same file the house name
    // comes from). Shown on the status screens by status.html, over the desktop by ClaudePanel. Hidden when absent.
    private ClaudePanel claudePanel;
    private String claudeText = "";
    private double claudeProgress = -1;
    private boolean configForwarding = false, claudeReading = false;
    private int claudeMisses = 0;
    private final Runnable claudePoll = new Runnable() { public void run() {
        handler.postDelayed(this, 5000);
        if (claudeReading || !"Running".equals(Ccrdnet.state())) return;
        claudeReading = true;
        new Thread(new Runnable() { public void run() {
            String text = null; double progress = -1;
            java.net.HttpURLConnection c = null;
            try {
                if (!configForwarding) configForwarding = Ccrdnet.forward(16083, "ccrd:6083").isEmpty();
                c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:16083/tv-config.json").openConnection();
                c.setConnectTimeout(4000); c.setReadTimeout(4000); c.setUseCaches(false);
                if (c.getResponseCode() == 200) {
                    java.io.InputStream in = c.getInputStream();
                    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) > 0 && b.size() < 65536) b.write(buf, 0, n);
                    in.close();
                    // The file also holds the house name's key: only claude_status is read, and nothing is logged.
                    org.json.JSONObject cs = new org.json.JSONObject(b.toString("UTF-8")).optJSONObject("claude_status");
                    text = cs == null ? "" : cs.optString("text", "").trim();
                    progress = cs == null ? -1 : cs.optDouble("progress", -1);
                    if (Double.isNaN(progress)) progress = -1;
                }
            } catch (Exception e) { text = null; }
            finally { if (c != null) c.disconnect(); }
            final String t = text; final double p = progress;
            handler.post(new Runnable() { public void run() {
                claudeReading = false;
                // A missed read or two (the desktop busy, a blip) doesn't hide the panel; a steady silence does.
                if (t == null) { if (++claudeMisses < 3) return; setClaude("", -1); return; }
                claudeMisses = 0;
                setClaude(t.length() > 140 ? t.substring(0, 139) + "…" : t, p);
            } });
        } }, "claude-status").start();
    } };

    private void setClaude(String text, double progress) {
        if (text.equals(claudeText) && progress == claudeProgress) return;
        claudeText = text; claudeProgress = progress;
        if (opened) claudePanel.update(text, progress);
        else web.evaluateJavascript("claudeStatus(" + claudeJson() + ")", null);
    }

    private String claudeJson() {
        if (claudeText.isEmpty()) return "null";
        try { return new org.json.JSONObject().put("text", claudeText).put("progress", claudeProgress).toString(); }
        catch (Exception e) { return "null"; }
    }

    // ---- used by Wake.java ----
    boolean isAsleep() { return asleep && !opened; }
    void refreshHint() {
        if (!opened && !sub && (shown.startsWith("asleep|") || shown.startsWith("home|")) && !wake.busy() && !wake.waking()) {
            shown = ""; status(asleep ? "asleep" : "home", "", "");
        }
    }
    void refreshStatus() {
        shown = "";
        if (asleep && !opened && !wake.busy() && !wake.waking()) status("asleep", "", "");   // straight back, not after the next check
        handler.post(this);
    }
    void wakeRequested() { holdScreen(); handler.removeCallbacks(this); handler.postDelayed(this, 5000); }

    private void open(String url) {
        boolean woke = wake.waking();
        wake.reset();
        opened = true; reconnecting = false; screen = null; stayHome = false; sub = false;
        current = url;
        holdScreen();
        noteUsed();
        claudePanel.update(claudeText, claudeProgress);
        mic = false; micBadge.setVisibility(View.GONE);   // a freshly opened desktop page starts with the mic off
        web.loadUrl(url);
        // The last stage covers the half-loaded page until the first picture arrives.
        curtain.show(woke ? Screen.WAKE : Screen.COLD, 2, woke ? "Your computer is on. Bringing up its screen."
            : "Bringing up your computer's screen.", "Almost there.");
        watchFirstFrame();
        handler.postDelayed(watchdog, 30000);
        reloads = 0;
        handler.removeCallbacks(streamCheck);
        handler.postDelayed(streamCheck, 20000);
        startExtras();
    }

    private String current = null;
    private int misses = 0;

    /** Lifts the curtain once the stream's first picture has arrived (checked twice a second). The stream check
     *  below still reloads or gives up as before; after 90 s the curtain goes anyway, so it can never hide a
     *  desktop that is working. */
    private int frameTries = 0;
    private void watchFirstFrame() {
        handler.removeCallbacks(firstFrame);
        frameTries = 0;
        handler.postDelayed(firstFrame, 500);
    }
    private final Runnable firstFrame = new Runnable() { public void run() {
        if (!opened || !curtain.showing()) { curtain.hideNow(); return; }
        web.evaluateJavascript("String(window.videoChunksReceived||0)",
            new android.webkit.ValueCallback<String>() { public void onReceiveValue(String v) {
                if (!opened) return;
                long chunks = 0;
                try { chunks = Long.parseLong(v.replace("\"", "")); } catch (Exception e) { }
                if (chunks > 0 || ++frameTries > 180) { curtain.lift(); return; }
                handler.postDelayed(firstFrame, 500);
            } });
    } };

    /** While the desktop is on screen: if it stops answering for about half a minute (the cloud computer went to
     *  sleep), go back to the status screen, which reopens the desktop as soon as it is back. */
    private final Runnable watchdog = new Runnable() { public void run() {
        if (!opened) return;
        final String u = current;
        new Thread(new Runnable() { public void run() {
            final boolean ok = answers(u, 8000);
            handler.post(new Runnable() { public void run() {
                if (!opened) return;
                misses = ok ? 0 : misses + 1;
                if (misses >= 2) { lost("CCRD-D1"); return; }
                handler.postDelayed(watchdog, ok ? 15000 : 8000);
            } });
        } }, "watchdog").start();
    } };

    private int reloads = 0;

    /** The page can answer while the stream itself never starts (the TV showed a blank page with the desktop up and
     *  nobody watching). 20 s after the page loads, ask it whether any video has arrived; reload if not, and after
     *  three failed reloads go back to the status screen, which keeps retrying. Once video has arrived, Selkies
     *  reconnects by itself and the watchdog covers the desktop going away. (A still desktop sends no new
     *  frames, so a stalled counter later on proves nothing; only the first frame is checked.) */
    private final Runnable streamCheck = new Runnable() { public void run() {
        if (!opened) return;
        web.evaluateJavascript("String(window.videoChunksReceived||0)",
            new android.webkit.ValueCallback<String>() { public void onReceiveValue(String v) {
                if (!opened) return;
                long chunks = 0;
                try { chunks = Long.parseLong(v.replace("\"", "")); } catch (Exception e) { }
                if (chunks > 0) { reloads = 0; return; }
                if (++reloads > 3) { lost("CCRD-D2"); return; }
                android.util.Log.i("ClaudeDesktop", "no video yet, reloading (" + reloads + ")");
                web.reload();
                handler.postDelayed(streamCheck, 20000);
            } });
    } };

    /** The status page has (re)loaded: send it the current status again. */
    void statusPageReady() {
        if (opened) return;
        if (screen != null) show(screen);
    }

    /** The desktop page failed to load (CCRD-D3), stopped answering (D1), or its picture never started (D2).
     *  The status page says "Reconnecting…" while it looks for the computer again. */
    void lost(String ref) {
        if (!opened) return;
        opened = false; misses = 0; shown = ""; asleep = false; reconnecting = true; lostRef = ref;
        holdScreen();
        android.util.Log.i("ClaudeDesktop", "lost the desktop: " + ref);
        noteUsed();
        curtain.hideNow(); menu.hide(); claudePanel.hide();
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(streamCheck);
        handler.removeCallbacks(firstFrame);
        screen = new Screen("Reconnecting…", "The connection dropped. If your computer is still on, your apps are where you left them.")
            .icon("busy").ref(ref);
        web.loadUrl("file:///android_asset/status.html");
        handler.postDelayed(this, 1500);
    }

    private void startExtras() {
        if (extrasStarted) return;
        extrasStarted = true;
        final android.content.Context ctx = getApplicationContext();
        new Thread(new Runnable() { public void run() {
            // While the app runs, the TV is the house's node: home internet address + home network.
            // Offer the home network only if no other VPN on the TV would capture that traffic.
            String share = Ccrdnet.shareHome(NetInfo.otherVpnActive(ctx) ? "" : NetInfo.homeSubnet(ctx));
            if (!share.isEmpty()) android.util.Log.w("ClaudeDesktop", "shareHome: " + share);
            // Keep the house name (DuckDNS) pointed at this home, using the settings Claude put on the desktop.
            Ccrdnet.keepHouseName(DESKTOP_HOST);
            // For the house check-up: which network is home, and permission to hear what devices announce on it
            // (Android filters those announcements on Wi-Fi unless an app asks).
            Ccrdnet.setHome(NetInfo.homeSubnet(ctx), NetInfo.gateway(ctx));
            Ccrdnet.setTimeZone(java.util.TimeZone.getDefault().getID());
            try {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) ctx.getSystemService(android.content.Context.WIFI_SERVICE);
                android.net.wifi.WifiManager.MulticastLock lock = wm.createMulticastLock("ccrd-house");
                lock.setReferenceCounted(false); lock.acquire();
            } catch (Exception e) { android.util.Log.w("ClaudeDesktop", "multicast: " + e); }
            // A small safe for the desktop's sign-ins, so a replaced cloud machine gets them back from the TV.
            String keep = Ccrdnet.serveKeep(ctx.getFilesDir().getAbsolutePath() + "/keep");
            if (!keep.isEmpty()) android.util.Log.w("ClaudeDesktop", "keep: " + keep);
            String pref = Ccrdnet.preferHomeRelay();
            if (!pref.isEmpty()) android.util.Log.i("ClaudeDesktop", "home relay: " + pref);
            // And the house's fast relay, if the router gives this TV port 443.
            // (Not when another VPN runs on the TV: it would capture the router request and the mapping would go astray.)
            String relay = NetInfo.otherVpnActive(ctx) ? "another VPN is on" : Ccrdnet.startRelay(NetInfo.gateway(ctx));
            if (!relay.isEmpty()) android.util.Log.w("ClaudeDesktop", "relay: " + relay);
            handler.postDelayed(new Runnable() { public void run() {
                android.util.Log.i("ClaudeDesktop", "relay status: " + Ccrdnet.relayStatus());
                String[] lines = Ccrdnet.log().split("\n");
                for (int i = Math.max(0, lines.length - 4); i < lines.length; i++) android.util.Log.i("ClaudeDesktop", "log: " + lines[i]);
                handler.postDelayed(this, 30000);
            } }, 5000);
        } }, "house-node").start();
    }

    private void hideBars() {
        web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    /** Keys on the status screens are handled here, before the page gets them (a WebView swallows OK). */
    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        int code = ev.getKeyCode();
        // Blanked ("off" that keeps the TV awake): any button brings the picture back.
        if (blank != null) {
            if (ev.getAction() == KeyEvent.ACTION_UP) unblank();
            return true;
        }
        if (menu.showing()) {                                   // the Back menu is up: it takes every key
            boolean up = ev.getAction() == KeyEvent.ACTION_UP;
            boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
            if (code == KeyEvent.KEYCODE_BACK) { if (up) goHome(); return true; }   // Back again: the home card
            if (code == KeyEvent.KEYCODE_ESCAPE) { if (up) closeMenu(); return true; }
            if (!up && code == KeyEvent.KEYCODE_DPAD_UP) menu.move(-1);
            else if (!up && code == KeyEvent.KEYCODE_DPAD_DOWN) menu.move(1);
            else if (ok && !up && ev.getRepeatCount() == 0) menuOk = true;
            else if (ok && up && menuOk) { menuOk = false; menu.click(); }
            return true;
        }
        if (picker.showing()) {                                 // the computer picker is up: it takes the keys
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (backHeld) { if (ev.getAction() == KeyEvent.ACTION_UP) backHeld = false; return true; }   // the hold that opened it
                if (ev.getAction() == KeyEvent.ACTION_UP) picker.hide();
                return true;
            }
            return super.dispatchKeyEvent(ev);
        }
        // On the remote, hold Back on a desktop to choose another computer (a short press still goes back).
        if (MANY_COMPUTERS && opened && code == KeyEvent.KEYCODE_BACK) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() > 0) {
                if (!backHeld) { backHeld = true; picker.show(); }
                return true;
            }
            if (ev.getAction() == KeyEvent.ACTION_UP && backHeld) { backHeld = false; return true; }
        }
        // Ctrl+Alt+Tab: switch computers.
        if (MANY_COMPUTERS && code == KeyEvent.KEYCODE_TAB && ev.isCtrlPressed() && ev.isAltPressed()) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) picker.show();
            return true;
        }
        // On the status screens, left/right on the remote switch computers (when there is more than one). Not on the
        // home card: there they move along its buttons, and "Other computers" is one of them.
        Screen cur = screen;
        boolean row = !opened && !wake.busy() && cur != null && cur.row;
        if (MANY_COMPUTERS && !opened && !wake.busy() && !row && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && picker.count() > 1) picker.show();
            return true;
        }
        // Ctrl+Alt+M: the desktop's microphone (this TV's mic) on or off.
        if (opened && code == KeyEvent.KEYCODE_M && ev.isCtrlPressed() && ev.isAltPressed()) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) toggleMic();
            return true;
        }
        // On the desktop, a short Back opens the menu (Google TV: Back from playback opens an overlay; Back again
        // goes Home). The desktop page never gets Back.
        if (opened && code == KeyEvent.KEYCODE_BACK) {
            if (ev.getAction() == KeyEvent.ACTION_UP && !ev.isCanceled()) showMenu();
            return true;
        }
        if (opened || code == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(ev);   // Back: onBackPressed
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        if (down && wake.key(code)) { swallow = code; return true; }
        if (!down && code == swallow) { swallow = 0; return true; }
        // The screen's buttons: up/down (left/right on the home card's row) moves the one focus, OK does what the
        // focused one says. Arrows that lead nowhere do nothing.
        Screen s = screen;
        boolean vertical = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean horizontal = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (row && s == cur && s.hasButtons() && (vertical || horizontal)) {
            if (down && horizontal && s.move(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1)) web.evaluateJavascript("focusButton(" + s.focus + ")", null);
            return true;
        }
        if (!wake.busy() && s != null && s.hasButtons() && vertical) {
            if (down && s.move(code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1)) web.evaluateJavascript("focusButton(" + s.focus + ")", null);
            return true;
        }
        // OK: the focused button, or (a screen without buttons) check again right away; it also checks by itself.
        if (!wake.busy() && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            if (down && ev.getRepeatCount() == 0) {
                Runnable r = s == null ? null : s.focused();
                swallow = code;
                if (r != null) r.run(); else recheck.run();
            }
            return true;
        }
        return super.dispatchKeyEvent(ev);
    }
    private int swallow = 0;
    private boolean backHeld = false, menuOk = false;

    // ---- the Back menu on the desktop (StreamMenu.java) ----
    private StreamMenu menu;
    private Curtain curtain;
    private void showMenu() {
        if (!opened) return;
        menuOk = false;
        menu.show(ComputerPicker.label(host), MANY_COMPUTERS, mic);
    }
    void closeMenu() { menu.hide(); web.requestFocus(); }
    void showPicker() { picker.show(); }
    void menuMic() { toggleMic(); }


    // ---- more than one computer (ComputerPicker.java) ----
    // On: every desktop on the tailnet (Claude sessions, ChatGPT's, Muse's) is a tile; ◀ ▶ on the status screens or
    // Ctrl+Alt+Tab opens them.
    static final boolean MANY_COMPUTERS = true;
    private String host = "ccrd";            // the computer this TV shows
    private ComputerPicker picker;
    String host() { return host; }
    void computersChanged() { if (!opened) refreshHint(); }
    void focusDesktop() { web.requestFocus(); }

    /** Show another computer: the connection follows the new name; the desktop page starts over. */
    void switchTo(String h) {
        picker.hide();
        if (h.equals(host)) return;
        if (opened) noteUsed();
        host = h;
        getSharedPreferences("desktop", 0).edit().putString("host", h).apply();
        Ccrdnet.setDesktop(h);
        wake = new Wake(this, web, handler, h);
        android.util.Log.i("ClaudeDesktop", "switched to " + h);
        if (opened) {
            opened = false; misses = 0; reloads = 0;
            handler.removeCallbacks(watchdog);
            handler.removeCallbacks(streamCheck);
            handler.removeCallbacks(firstFrame);
        }
        curtain.hideNow(); menu.hide(); claudePanel.hide();
        holdScreen();
        claudeText = ""; claudeProgress = -1; claudeMisses = 0;   // the next read is the new computer's
        asleep = false; reconnecting = false; shown = ""; stayHome = false; sub = false;
        screen = Screen.stage(Screen.COLD, 1, "Switching to " + ComputerPicker.label(h) + ".", "Usually a few seconds.");
        web.loadUrl("file:///android_asset/status.html");
        handler.removeCallbacks(this);
        handler.postDelayed(this, 1200);
    }

    // ---- Claude's light: a short notice whenever Claude uses the TV itself (TvInfo.notice) ----
    private android.widget.TextView claudeBadge;
    private final Runnable hideClaude = new Runnable() { public void run() { Ui.fadeOut(claudeBadge); } };
    void claudeNotice(String what) {
        boolean shown = claudeBadge.getVisibility() == View.VISIBLE;
        claudeBadge.setText(what);
        if (!shown) Ui.fadeIn(claudeBadge);
        handler.removeCallbacks(hideClaude);
        handler.postDelayed(hideClaude, 5000);
    }

    // ---- the microphone ----
    private boolean mic = false, micPending = false;
    private android.widget.TextView micBadge;
    boolean micOn() { return mic; }
    private boolean hasMicPermission() {
        return android.os.Build.VERSION.SDK_INT < 23
            || checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    private void toggleMic() {
        if (!mic && !hasMicPermission()) {
            micPending = true;
            requestPermissions(new String[] { android.Manifest.permission.RECORD_AUDIO }, 1);
            return;
        }
        setMic(!mic);
    }
    private void setMic(boolean on) {
        mic = on;
        micBadge.setVisibility(on ? View.VISIBLE : View.GONE);
        web.evaluateJavascript("window.postMessage({type:'pipelineControl',pipeline:'microphone',enabled:" + on
            + "},window.location.origin)", null);
    }
    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == 1 && micPending) {
            micPending = false;
            if (res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) setMic(true);
        }
    }

    /** What the screen shows, for the TV report: "desktop", or the status screen's kind ("asleep", ...). */
    String showing() {
        if (opened) return "desktop";
        String k = shown;
        return k.isEmpty() ? "starting" : k.split("\\|", -1)[0];
    }

    @Override
    public void onBackPressed() {
        if (opened) { showMenu(); return; }
        if (wake.key(KeyEvent.KEYCODE_BACK)) return;                   // out of a PIN or waking screen
        if (sub) { backHome.run(); return; }                           // out of "how to wake" / "ask from your phone"
        if (slow != 0) { keepWaiting.run(); return; }                  // out of "taking longer" / "ask Claude"
        // Otherwise (the home card, or a wait) leave the app, with no "are you sure?". Never the page history: going
        // "back" in it showed a stale status page over a desktop that was still connected.
        super.onBackPressed();
    }

    /** True when a physical keyboard (Bluetooth or USB) is connected. TV remotes don't count. */
    private boolean hasRealKeyboard() {
        // Android's own "keyboard" setting missed some USB and 2.4 GHz keyboards (a BRAVIA with one plugged in still
        // said "no keys"), so look at the devices themselves, the same way the TV's report to the computer does.
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (d != null && !d.isVirtual() && d.getKeyboardType() == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC)
                return true;
        }
        android.content.res.Configuration c = getResources().getConfiguration();
        return c.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY
            && c.hardKeyboardHidden != android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES;
    }
}

package dev.ccrd.tv;

import android.content.SharedPreferences;
import android.os.Handler;
import android.view.KeyEvent;
import android.webkit.WebView;

import org.json.JSONObject;

/** Waking the computer from the TV, without a phone.
 *
 *  The cloud computer only wakes when its Claude session gets a message. Claude Code's scheduled tasks have an
 *  official way to do that from outside: an "API trigger", a web address plus a token that can do exactly one
 *  thing, start that one task (here: say "desktop on" to the session). The owner generates the token once on
 *  claude.ai; the desktop hands it to this app's safe (ccrdnet ServeKeep, file "wake.json": fire_url + token).
 *
 *  On the "asleep" screen: OK, a 4-digit PIN, and the app calls that address. The PIN is there because the token
 *  starts a live Claude session on someone's account: not everyone who picks up the remote should be able to. */
class Wake {
    private static final int NORMAL = 0, INTRO = 1, PIN_NEW = 3, PIN_AGAIN = 4, PIN_ENTER = 5, WAKING = 6, NOTE = 7,
        SLOW = 8, ASK = 9;   // waking is taking longer than usual: "Keep waiting / Ask Claude to look", and the latter's page
    /** How long waking usually takes before the screen offers what to do next (a first start after a long sleep can
     *  take a few minutes; the screen says "usually about a minute"). */
    private static final long PATIENCE_MS = 150000;

    private final MainActivity act;
    private final WebView status;      // the app's status page
    private final Handler handler;
    private final SharedPreferences prefs;
    private final java.io.File tokenFile;
    private int mode = NORMAL;
    private String digits = "", first = "";
    private int cur = -1;              // digit being chosen with up/down on a remote without number keys
    private long lastSent = 0;
    private int stage = 0;             // which of Screen.WAKE the wake is at
    private long patienceFrom = 0;
    private boolean noteRetry = false; // the error's button is "Try again" (back to the PIN), not "OK"

    /** host: which computer this wakes ("ccrd", "ccrd-work", ...). Each has its own token (the desktop puts it in
     *  its own folder of the keep store) and its own PIN. */
    Wake(MainActivity a, WebView statusView, Handler h, String host) {
        act = a; status = statusView; handler = h;
        boolean first = "ccrd".equals(host);
        prefs = a.getSharedPreferences(first ? "wake" : "wake-" + host, 0);
        tokenFile = new java.io.File(a.getFilesDir(), first ? "keep/wake.json" : "keep/" + host + "/wake.json");
    }

    /** True while one of this class's screens is up: the app's own status messages wait. */
    boolean busy() { return mode != NORMAL && !waking(); }
    /** Waking: the app keeps checking for the computer behind these screens and opens it as soon as it answers. */
    boolean waking() { return mode == WAKING || mode == SLOW || mode == ASK; }
    boolean canWake() { return hasToken(); }
    private boolean hasToken() { return tokenFile.length() > 20; }
    /** The PIN belongs to the token it was chosen for: a new token from the desktop asks for a new PIN. */
    private boolean hasPin() { return prefs.contains("pin") && prefs.getLong("pin_for", 0) == tokenFile.lastModified(); }

    /** The extra line on the asleep screen ("" when its button already says it). */
    String hint() {
        if (!hasToken()) return "To wake it from this TV instead, ask Claude once: “set up waking from the TV”.";
        return hasPin() ? "" : "No phone handy? Choose a PIN once, then this TV can wake it.";
    }

    /** The asleep screen's button, when this TV can wake the computer. */
    String button() { return hasPin() ? "Wake it from this TV" : "Choose a PIN for waking"; }

    /** The desktop came up, or the app is leaving: drop back to normal. */
    void reset() { mode = NORMAL; digits = ""; first = ""; cur = -1; }

    /** The asleep screen's button: the PIN, or (first time) what the PIN is for. */
    void begin() {
        if (!act.isAsleep() || !hasToken()) return;
        if (hasPin()) { startPin(PIN_ENTER); return; }
        mode = INTRO;
        act.show(new Screen("Wake it from this TV",
            "Choose a 4-digit PIN. After that, this TV can wake your computer without your phone.")
            .icon("lock").small("Back cancels.").button("Choose a PIN", null));
    }

    /** Claude took a wake request from this TV in the last few minutes (the home card says "Waking…"). */
    boolean recentlySent() { return lastSent > 0 && System.currentTimeMillis() - lastSent < PATIENCE_MS; }

    /** Back to the waking stages for a request already sent (from the home card), without asking for the PIN again. */
    void resume() {
        if (!recentlySent()) { begin(); return; }
        mode = WAKING; stage = 1; patienceFrom = lastSent;
        act.wakeRequested();
        drawWaking();
    }

    /** Called by the app's checking loop while waking: after a while, say so and offer what to do next. */
    void tick() {
        if (mode == WAKING && System.currentTimeMillis() - patienceFrom > PATIENCE_MS) { mode = SLOW; drawSlow(); }
    }

    // ---- keys (only called while the desktop is not on screen) ----

    /** Returns true if the key was used. */
    boolean key(int code) {
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        boolean back = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE;
        switch (mode) {
            case NORMAL:
                return false;   // the asleep screen's button (MainActivity) calls begin()
            case INTRO:
                if (ok) startPin(PIN_NEW); else if (back) leave();
                return ok || back;
            case NOTE:
                if (ok && noteRetry && hasPin()) startPin(PIN_ENTER);
                else if (ok || back) leave();
                return true;
            case WAKING:
                if (back) { leave(); return true; }   // back to the asleep screen; it still opens by itself
                return ok;   // nothing to do; the app is already checking
            case SLOW: case ASK:
                if (back) { leave(); return true; }
                return false;   // up/down/OK: the screen's buttons (MainActivity)
            default:
                return pinKey(code, ok, back);
        }
    }

    private boolean pinKey(int code, boolean ok, boolean back) {
        int d = -1;
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) d = code - KeyEvent.KEYCODE_0;
        else if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) d = code - KeyEvent.KEYCODE_NUMPAD_0;
        if (d >= 0) { digits += d; cur = -1; }
        else if (code == KeyEvent.KEYCODE_DPAD_UP) cur = cur < 0 ? 0 : (cur + 1) % 10;
        else if (code == KeyEvent.KEYCODE_DPAD_DOWN) cur = cur < 0 ? 9 : (cur + 9) % 10;
        else if ((ok || code == KeyEvent.KEYCODE_DPAD_RIGHT) && cur >= 0) { digits += cur; cur = -1; }
        else if (code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (cur >= 0) cur = -1; else if (!digits.isEmpty()) digits = digits.substring(0, digits.length() - 1);
        }
        else if (back) { leave(); return true; }
        else return false;
        if (digits.length() == 4) pinDone(); else drawPin("");
        return true;
    }

    private void startPin(int m) { mode = m; digits = ""; cur = -1; drawPin(""); }

    private void drawPin(String note) {
        String title = mode == PIN_ENTER ? "Enter your PIN" : mode == PIN_NEW ? "Choose a PIN" : "Type it again";
        String msg = mode == PIN_ENTER ? "To wake your computer from this TV."
            : mode == PIN_NEW ? "Four digits. You'll use it to wake your computer from this TV."
            : "Once more, to make sure.";
        String how = "Number keys, or up/down then OK on the remote. Back cancels.";
        status.evaluateJavascript("pin(" + JSONObject.quote(title) + "," + JSONObject.quote(msg) + "," + digits.length()
            + "," + cur + "," + JSONObject.quote(note.isEmpty() ? how : note) + ")", null);
    }

    private void pinDone() {
        String entered = digits; digits = ""; cur = -1;
        if (mode == PIN_NEW) { first = entered; mode = PIN_AGAIN; drawPin(""); return; }
        if (mode == PIN_AGAIN) {
            if (!entered.equals(first)) { mode = PIN_NEW; first = ""; drawPin("Those didn't match. Choose a PIN again."); return; }
            String salt = Long.toHexString(new java.security.SecureRandom().nextLong());
            prefs.edit().putString("salt", salt).putString("pin", hash(salt, entered)).putInt("tries", 0)
                .putLong("pin_for", tokenFile.lastModified()).apply();
            first = ""; mode = NOTE; noteRetry = false;
            act.show(new Screen("This TV can wake your computer",
                "Next time it's asleep, choose “Wake it from this TV” and enter your PIN.").icon("done").button("Done", null));
            return;
        }
        // PIN_ENTER
        long lockedUntil = prefs.getLong("locked", 0), now = System.currentTimeMillis();
        if (now < lockedUntil) { drawPin("Too many wrong tries. Wait " + ((lockedUntil - now) / 1000 + 1) + " s."); return; }
        if (hash(prefs.getString("salt", ""), entered).equals(prefs.getString("pin", ""))) {
            prefs.edit().putInt("tries", 0).putInt("locks", 0).apply();
            send();
        } else {
            int tries = prefs.getInt("tries", 0) + 1;
            SharedPreferences.Editor e = prefs.edit().putInt("tries", tries);
            // Each lockout is twice as long as the last (1, 2, 4 ... minutes, at most an hour), until the right PIN.
            int locks = prefs.getInt("locks", 0);
            long wait = Math.min(60000L << Math.min(locks, 6), 3600000L);
            if (tries >= 5) e.putLong("locked", now + wait).putInt("tries", 0).putInt("locks", locks + 1);
            e.apply();
            drawPin(tries >= 5 ? "Too many wrong tries. Wait " + (wait / 60000) + " min." : "Wrong PIN. Try again.");
        }
    }

    private static String hash(String salt, String pin) {
        try {
            byte[] b = (salt + ":" + pin).getBytes("UTF-8");
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < 5000; i++) b = md.digest(b);
            StringBuilder s = new StringBuilder();
            for (byte x : b) s.append(String.format("%02x", x));
            return s.toString();
        } catch (Exception e) { return ""; }
    }

    private void leave() { reset(); act.refreshStatus(); }

    // ---- waking: named stages, then (if it takes long) what to do next ----

    private void drawWaking() {
        act.show(Screen.stage(Screen.WAKE, stage, stage == 0 ? "Asking Claude to turn it on."
            : "Claude is starting it. The desktop opens by itself as soon as it's ready.", "Usually about a minute."));
    }

    private void drawSlow() {
        act.show(new Screen("This is taking longer than usual",
            "After a long sleep it can take a few minutes. The desktop still opens by itself when it's ready.")
            .icon("busy").ref("CCRD-W5")
            .button("Keep waiting", new Runnable() { public void run() {
                mode = WAKING; patienceFrom = System.currentTimeMillis(); drawWaking(); } })
            .button("Ask Claude to look", new Runnable() { public void run() { mode = ASK; drawAsk(); } }));
    }

    /** "Ask Claude to look": the TV can't start a conversation by itself, so it says how, in three steps. Saying
     *  "desktop on" makes Claude run the start again and read its log; the ref tells it what the TV saw. */
    private void drawAsk() {
        Screen s = new Screen("Ask Claude to look", "Claude can see what's holding your computer up and fix it.")
            .icon("claude").ref("CCRD-W5")
            .hint("Still stuck? Tell Claude “the TV says ref CCRD-W5”. This screen keeps checking meanwhile.")
            .button("Keep waiting", new Runnable() { public void run() {
                mode = WAKING; patienceFrom = System.currentTimeMillis(); drawWaking(); } });
        s.steps = true;
        act.show(s);
    }

    /** The wake didn't go through: one sentence, one button, a reference code. */
    private void failed(int code) {
        mode = NOTE;
        String sentence, ref, button = "OK";
        noteRetry = false;
        if (code == 401 || code == 403 || code == 404) {
            sentence = "This TV's permission to wake your computer has expired."; ref = "CCRD-W1";
        } else if (code == 429) {
            sentence = "Your computer has been woken too many times in the last hour."; ref = "CCRD-W2";
        } else if (code == 0) {
            sentence = "This TV couldn't reach Claude."; ref = "CCRD-W3"; button = "Try again"; noteRetry = true;
        } else {
            sentence = "Claude couldn't take the request just now."; ref = "CCRD-W4." + code; button = "Try again"; noteRetry = true;
        }
        act.show(Screen.error("Couldn't wake it from here", sentence, ref, button, null)
            .small(code == 401 || code == 403 || code == 404
                ? "Ask Claude to “set up waking from the TV” again. Meanwhile, say “desktop on” in the Claude app."
                : "You can also say “desktop on” in the Claude app on your phone."));
    }

    // ---- the wake call ----

    private void send() {
        mode = WAKING; stage = 0; patienceFrom = System.currentTimeMillis();
        act.wakeRequested();
        if (System.currentTimeMillis() - lastSent < 90000) { stage = 1; drawWaking(); return; }  // already asked a moment ago
        drawWaking();
        new Thread(new Runnable() { public void run() {
            final int code = fire();
            handler.post(new Runnable() { public void run() {
                android.util.Log.i("ClaudeDesktop", "wake: HTTP " + code);
                if (code >= 200 && code < 300) {
                    lastSent = System.currentTimeMillis();
                    if (mode == WAKING && stage == 0) { stage = 1; drawWaking(); }
                    return;
                }
                if (mode != WAKING && mode != SLOW && mode != ASK) return;
                failed(code);
            } });
        } }, "wake").start();
    }

    /** POSTs to the task's fire address. Returns the HTTP status, or 0 if the call couldn't be made. */
    private int fire() {
        java.net.HttpURLConnection c = null;
        try {
            byte[] raw = new byte[(int) tokenFile.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(tokenFile);
            try { int n = 0; while (n < raw.length) { int r = in.read(raw, n, raw.length - n); if (r < 0) break; n += r; } } finally { in.close(); }
            JSONObject j = new JSONObject(new String(raw, "UTF-8"));
            String url = j.getString("fire_url"), token = j.getString("token");
            if (!url.startsWith("https://api.anthropic.com/")) return 0;     // the token only ever goes to Anthropic
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setRequestMethod("POST"); c.setDoOutput(true);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("anthropic-beta", "experimental-cc-routine-2026-04-01");
            c.setRequestProperty("anthropic-version", "2023-06-01");
            c.setRequestProperty("Content-Type", "application/json");
            c.getOutputStream().write("{}".getBytes("UTF-8"));
            return c.getResponseCode();
        } catch (Exception e) {
            android.util.Log.w("ClaudeDesktop", "wake: " + e.getClass().getSimpleName());
            return 0;
        } finally { if (c != null) c.disconnect(); }
    }
}

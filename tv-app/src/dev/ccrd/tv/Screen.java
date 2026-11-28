package dev.ccrd.tv;

import org.json.JSONArray;
import org.json.JSONObject;

/** One status screen, the way Google TV's own "Alert" screens read: a title, one plain sentence, and at most a
 *  couple of buttons, exactly one of them focused. A wait names its stage ("Waking your computer…", then
 *  "Starting the desktop…") with an honest estimate; an error carries a small reference code ("ref CCRD-T3") that
 *  Claude can look up. The app builds these (MainActivity, Wake) and assets/status.html draws them. */
final class Screen {
    // The stages a viewer can be waiting through, in order. A screen shows the whole list with the current one lit.
    static final String[] COLD = { "Connecting securely", "Finding your computer", "Opening the desktop" };
    static final String[] WAKE = { "Waking your computer", "Starting the desktop", "Connecting securely" };

    String title = "", msg = "", hint = "", estimate = "", small = "", ref = "", icon = "", qr = "", url = "";
    String[] stages;
    int stage = -1;
    boolean steps;          // the three "desktop on" steps (open Claude, your session, say "desktop on")
    int countdownMs;        // the asleep screen's "Checking again in 10 s."
    final java.util.List<String> labels = new java.util.ArrayList<String>();
    final java.util.List<Runnable> actions = new java.util.ArrayList<Runnable>();
    final java.util.List<Boolean> off = new java.util.ArrayList<Boolean>();   // shown dimmed, never focused
    int focus = 0;
    String[] list;          // numbered steps of the screen's own (instead of the "desktop on" ones)
    String note = "";       // one short line under the buttons (why a button is dimmed, what just happened)

    // The home screen's computer card (Screen.home): its name, Asleep/Waking/On, and when it was last used here.
    String cardName = "", cardState = "", cardLast = "";
    boolean row;            // the buttons sit in a row: left/right move the focus, up/down have nowhere to go

    Screen(String title, String msg) { this.title = title; this.msg = msg; }

    /** A wait with named stages: the title is the current stage, the estimate says how long it usually takes. */
    static Screen stage(String[] stages, int i, String msg, String estimate) {
        Screen s = new Screen(stages[i] + "…", msg);
        s.stages = stages; s.stage = i; s.estimate = estimate; s.icon = "busy";
        return s;
    }

    /** One plain sentence, one button and a small reference code. */
    static Screen error(String title, String sentence, String ref, String button, Runnable action) {
        Screen s = new Screen(title, sentence);
        s.icon = "warning"; s.ref = ref;
        if (button != null) s.button(button, action);
        return s;
    }

    /** The home screen: one computer card with its actions in a row (Wake or Open, Ask Claude).
     *  state is "asleep", "waking" or "on". */
    static Screen home(String name, String state, String last) {
        Screen s = new Screen("", "");
        s.cardName = name; s.cardState = state; s.cardLast = last; s.row = true;
        return s;
    }

    /** action may be null when the screen's owner handles OK itself (Wake's panels). */
    Screen button(String label, Runnable action) {
        labels.add(label); actions.add(action); off.add(false); settle(); return this;
    }
    /** A button that can't do anything right now: drawn dimmed, skipped by the focus. Say why in note(). */
    Screen dimmed(String label) {
        labels.add(label); actions.add(null); off.add(true); settle(); return this;
    }
    /** The focus never rests on a dimmed button: the first one that can be used. */
    private void settle() {
        if (focus < off.size() && !off.get(focus)) return;
        for (int i = 0; i < off.size(); i++) if (!off.get(i)) { focus = i; return; }
    }
    Screen note(String n) { note = n; return this; }
    Screen steps(String... s) { list = s; return this; }
    Screen icon(String i) { icon = i; return this; }
    Screen ref(String r) { ref = r; return this; }
    Screen small(String s) { small = s; return this; }
    Screen hint(String h) { hint = h; return this; }

    boolean hasButtons() { return !labels.isEmpty(); }
    boolean isHome() { return !cardName.isEmpty(); }

    /** The remote's arrows: move the one focus to the next button that can be used, never off the ends.
     *  Returns true if it moved. */
    boolean move(int by) {
        int n = labels.size();
        for (int f = focus + by; f >= 0 && f < n; f += by)
            if (!off.get(f)) { focus = f; return true; }
        return false;
    }

    /** OK on the remote: what the focused button does (null: nothing here). */
    Runnable focused() { return labels.isEmpty() || focus >= labels.size() || off.get(focus) ? null : actions.get(focus); }

    String json() {
        try {
            JSONObject j = new JSONObject();
            j.put("title", title); j.put("msg", msg); j.put("hint", hint); j.put("estimate", estimate);
            j.put("small", small); j.put("ref", ref); j.put("icon", icon); j.put("qr", qr); j.put("url", url);
            j.put("steps", steps); j.put("countdown", countdownMs); j.put("stage", stage); j.put("focus", focus);
            JSONArray st = new JSONArray();
            if (stages != null) for (String x : stages) st.put(x);
            j.put("stages", st);
            JSONArray b = new JSONArray();
            for (String x : labels) b.put(x);
            j.put("buttons", b);
            JSONArray d = new JSONArray();
            for (Boolean x : off) d.put(x);
            j.put("off", d);
            j.put("row", row); j.put("note", note);
            if (list != null) { JSONArray l = new JSONArray(); for (String x : list) l.put(x); j.put("list", l); }
            if (isHome()) j.put("card", new JSONObject().put("name", cardName).put("state", cardState).put("last", cardLast));
            return j.toString();
        } catch (Exception e) { return "{}"; }
    }
}

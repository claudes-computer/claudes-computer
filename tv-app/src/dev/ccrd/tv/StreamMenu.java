package dev.ccrd.tv;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Back on the desktop: a small panel on the right instead of leaving abruptly (Google TV's navigation rules: Back
 *  from playback opens an overlay, Back again goes to the app's home card, never an "are you sure?"). Its first button
 *  goes straight back to the desktop. MainActivity gives it the keys while it is up, so exactly one of its buttons
 *  is in focus and the desktop behind gets nothing. */
class StreamMenu {
    private final MainActivity act;
    private final FrameLayout root;
    private View view;
    private final java.util.List<TextView> buttons = new java.util.ArrayList<TextView>();
    private int focus = 0;

    StreamMenu(MainActivity a, FrameLayout r) { act = a; root = r; }

    boolean showing() { return view != null; }

    void show(String computer, boolean manyComputers, boolean micOn) {
        hide();
        buttons.clear(); focus = 0;
        FrameLayout scrim = new FrameLayout(act);
        scrim.setBackgroundColor(0x99000000);
        scrim.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { act.closeMenu(); } });   // a mouse click beside it
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(act, Ui.PANEL, 24, Ui.EDGE));
        int pad = Ui.dp(act, 28);
        card.setPadding(pad, Ui.dp(act, 26), pad, Ui.dp(act, 24));
        card.setClipChildren(false); card.setClipToPadding(false);
        if (android.os.Build.VERSION.SDK_INT >= 21) card.setElevation(Ui.dp(act, 16));

        card.addView(Ui.text(act, "Claude's Computer", 24, Ui.TEXT, Ui.MEDIUM));
        TextView sub = Ui.text(act, "On screen: " + computer, 15, Ui.MUTED, Ui.REGULAR);
        sub.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 18));
        card.addView(sub);

        add(card, "Back to desktop", new View.OnClickListener() { public void onClick(View v) { act.closeMenu(); } });
        add(card, "Home", new View.OnClickListener() { public void onClick(View v) { act.goHome(); } });
        if (manyComputers)
            add(card, "Choose a computer", new View.OnClickListener() { public void onClick(View v) { act.closeMenu(); act.showPicker(); } });
        add(card, micOn ? "Turn the microphone off" : "Turn the microphone on",
            new View.OnClickListener() { public void onClick(View v) { act.closeMenu(); act.menuMic(); } });

        TextView foot = Ui.text(act, "Press Back again for Home. Your computer stays on.", 14, Ui.MUTED, Ui.REGULAR);
        foot.setPadding(0, Ui.dp(act, 18), 0, 0);
        card.addView(foot);
        TextView about = Ui.text(act, about(), 12, 0xFF80868B, Ui.REGULAR);   // the version, in small print
        about.setPadding(0, Ui.dp(act, 10), 0, 0);
        card.addView(about);

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(Ui.dp(act, 340), FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.END);
        cl.setMargins(Ui.dp(act, Ui.SAFE_X), Ui.dp(act, Ui.SAFE_Y), Ui.dp(act, Ui.SAFE_X), Ui.dp(act, Ui.SAFE_Y));
        scrim.addView(card, cl);
        root.addView(scrim, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        view = scrim;
        scrim.setAlpha(0f); scrim.animate().alpha(1f).setDuration(160).start();
        card.setTranslationX(Ui.dp(act, 24)); card.animate().translationX(0).setDuration(180).start();
        buttons.get(0).requestFocus();
    }

    /** "Version 1.0 · build 474321": the release name from the manifest and build.sh's build number (versionCode). */
    private String about() {
        try {
            android.content.pm.PackageInfo p = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            long build = android.os.Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
            return "Version " + p.versionName + " · build " + build;
        } catch (Exception e) { return ""; }
    }

    private void add(LinearLayout card, String label, View.OnClickListener click) {
        TextView b = Ui.button(act, label, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(act, 6), 0, Ui.dp(act, 6));
        card.addView(b, lp);
        buttons.add(b);
    }

    /** Up/down: one focus, never leaving the panel. */
    void move(int by) {
        int f = Math.max(0, Math.min(buttons.size() - 1, focus + by));
        focus = f;
        buttons.get(f).requestFocus();
    }

    void click() { if (!buttons.isEmpty()) buttons.get(focus).performClick(); }

    void hide() {
        if (view == null) return;
        root.removeView(view);
        view = null;
        buttons.clear();
    }
}

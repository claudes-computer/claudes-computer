package dev.ccrd.tv;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** "Claude is fixing it", over the desktop stream: a small panel on the right with one line of what Claude is doing
 *  and a progress bar. It looks like the same panel on the status screens (assets/status.html, claudeStatus()).
 *  Claude feeds it by writing claude_status into the desktop's tv-config.json (tv-app/README.md); MainActivity reads
 *  that file and calls update(). It never takes focus or keys: the desktop behind keeps working. */
class ClaudePanel {
    private final MainActivity act;
    private final LinearLayout card;
    private final TextView what, pct;
    private final View fill;
    private final FrameLayout track;
    private android.animation.ObjectAnimator moving;

    ClaudePanel(MainActivity a, FrameLayout root) {
        act = a;
        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(a, Ui.PANEL, 20, Ui.EDGE));
        card.setPadding(Ui.dp(a, 22), Ui.dp(a, 20), Ui.dp(a, 22), Ui.dp(a, 22));
        if (android.os.Build.VERSION.SDK_INT >= 21) card.setElevation(Ui.dp(a, 12));
        card.setFocusable(false);

        TextView who = Ui.text(a, "Claude is fixing it", 13, Ui.CORAL, Ui.MEDIUM);
        who.setCompoundDrawablesWithIntrinsicBounds(Ui.dot(a, Ui.CORAL, 8), null, null, null);
        who.setCompoundDrawablePadding(Ui.dp(a, 8));
        who.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.addView(who);

        what = Ui.text(a, "", 17, Ui.TEXT, Ui.REGULAR);
        what.setLineSpacing(0, 1.25f);
        what.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 16));
        card.addView(what);

        track = new FrameLayout(a);
        track.setBackground(Ui.round(a, 0xFF3C4043, 2, 0));
        track.setClipChildren(true);
        fill = new View(a);
        fill.setBackground(Ui.round(a, Ui.CORAL, 2, 0));
        track.addView(fill, new FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT));
        card.addView(track, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(a, 4)));

        pct = Ui.text(a, "", 12, Ui.MUTED, Ui.REGULAR);
        pct.setPadding(0, Ui.dp(a, 10), 0, 0);
        card.addView(pct);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(a, 300), FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.END);
        lp.setMargins(0, Ui.dp(a, Ui.SAFE_Y), Ui.dp(a, Ui.SAFE_X), Ui.dp(a, Ui.SAFE_Y));
        card.setVisibility(View.GONE);
        root.addView(card, lp);
    }

    /** text "" hides it. progress 0-100, or below 0 for "working on it" (the bar just moves). */
    void update(String text, double progress) {
        if (text == null || text.isEmpty()) { hide(); return; }
        boolean was = card.getVisibility() == View.VISIBLE;
        what.setText(text);
        final int w = Ui.dp(act, 300 - 44);
        FrameLayout.LayoutParams fl = (FrameLayout.LayoutParams) fill.getLayoutParams();
        if (progress < 0) {
            fl.width = w * 2 / 5; fill.setLayoutParams(fl);
            if (moving == null) {
                moving = android.animation.ObjectAnimator.ofFloat(fill, "translationX", -w * 2 / 5f, w);
                moving.setDuration(1400); moving.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                moving.start();
            }
            pct.setVisibility(View.GONE);
        } else {
            if (moving != null) { moving.cancel(); moving = null; fill.setTranslationX(0); }
            double p = Math.min(100, progress);
            fl.width = (int) (w * p / 100); fill.setLayoutParams(fl);
            pct.setText(p >= 100 ? "Done." : "About " + Math.round(p) + "% done");
            pct.setVisibility(View.VISIBLE);
        }
        if (!was) Ui.fadeIn(card);
    }

    void hide() {
        if (moving != null) { moving.cancel(); moving = null; }
        if (card.getVisibility() == View.VISIBLE) Ui.fadeOut(card);
    }
}

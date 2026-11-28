package dev.ccrd.tv;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The last waiting stage, drawn over the desktop page while its stream starts: the page itself shows a blank or
 *  half-loaded screen until the first video arrives, and a raw half-loaded page reads as broken. It looks like the
 *  status screens (assets/status.html): the same stages, the current one moving, inside the safe area. MainActivity
 *  lifts it as soon as the first frame arrives (and the stream check reloads or gives up as before). */
class Curtain {
    private final MainActivity act;
    private final FrameLayout root;
    private View view;

    Curtain(MainActivity a, FrameLayout r) { act = a; root = r; }

    boolean showing() { return view != null; }

    void show(String[] stages, int stage, String msg, String estimate) {
        hideNow();
        FrameLayout f = new FrameLayout(act);
        f.setBackgroundColor(0xFF131314);
        f.setClickable(true);
        // The wordmark, top left, as on the status screens.
        try {
            android.widget.ImageView logo = new android.widget.ImageView(act);
            logo.setImageBitmap(android.graphics.BitmapFactory.decodeStream(act.getAssets().open("logo-wide.png")));
            logo.setAdjustViewBounds(true); logo.setAlpha(0.9f);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, Ui.dp(act, 26),
                android.view.Gravity.TOP | android.view.Gravity.START);
            lp.setMargins(Ui.dp(act, Ui.SAFE_X), Ui.dp(act, Ui.SAFE_Y), 0, 0);
            f.addView(logo, lp);
        } catch (Exception e) { }

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(act, stages[stage] + "…", 30, 0xFFF1F3F4, Ui.REGULAR);
        col.addView(title);
        TextView m = Ui.text(act, msg, 15, 0xFFC4C7C5, Ui.REGULAR);
        m.setLineSpacing(0, 1.3f);
        m.setPadding(0, Ui.dp(act, 12), 0, Ui.dp(act, 14));
        col.addView(m);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < stages.length; i++) {
            LinearLayout seg = new LinearLayout(act);
            seg.setOrientation(LinearLayout.VERTICAL);
            View bar = new View(act);
            bar.setBackground(Ui.round(act, i <= stage ? 0xFFE8EAED : 0xFF3C4043, 2, 0));
            seg.addView(bar, new LinearLayout.LayoutParams(Ui.dp(act, 140), Ui.dp(act, 3)));
            TextView name = Ui.text(act, stages[i], 12, i == stage ? 0xFFF1F3F4 : 0xFF8E918F, Ui.REGULAR);
            name.setPadding(0, Ui.dp(act, 6), 0, 0);
            seg.addView(name);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sp.setMargins(0, 0, Ui.dp(act, 8), 0);
            row.addView(seg, sp);
            if (i == stage) {      // the current stage breathes, like the moving bar on the status screens
                android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(bar, "alpha", 1f, 0.3f);
                a.setDuration(700); a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                a.setRepeatCount(android.animation.ValueAnimator.INFINITE); a.start();
            }
        }
        col.addView(row);
        if (estimate != null && !estimate.isEmpty()) {
            TextView est = Ui.text(act, estimate, 13, 0xFFC4C7C5, Ui.REGULAR);
            est.setPadding(0, Ui.dp(act, 14), 0, 0);
            col.addView(est);
        }
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        cl.setMargins(Ui.dp(act, Ui.SAFE_X), Ui.dp(act, Ui.SAFE_Y), Ui.dp(act, Ui.SAFE_X), Ui.dp(act, Ui.SAFE_Y));
        f.addView(col, cl);
        root.addView(f, 1, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        view = f;
    }

    /** The stream is up: fade away to the desktop. */
    void lift() {
        final View v = view;
        if (v == null) return;
        view = null;
        v.animate().alpha(0f).setDuration(300).withEndAction(new Runnable() { public void run() { root.removeView(v); } }).start();
    }

    void hideNow() {
        if (view == null) return;
        root.removeView(view);
        view = null;
    }
}

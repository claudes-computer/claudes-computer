package dev.ccrd.tv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;

/** The app's look for things drawn over the desktop: soft dark panels, rounded corners, calm type. */
final class Ui {
    static final int PANEL = 0xF2202020;      // near-black, slightly see-through
    static final int EDGE = 0x1FFFFFFF;       // a hairline edge so panels read on dark desktops
    static final int TEXT = 0xFFF2F2F2;
    static final int MUTED = 0xFF9A9A9A;
    static final int CORAL = 0xFFD97757;      // the logo's color, used sparingly
    static final int ON = 0xFF6FCF97;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);

    private Ui() { }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable round(Context c, int color, float radiusDp, int edge) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        if (edge != 0) g.setStroke(Math.max(1, dp(c, 1)), edge);
        return g;
    }

    static GradientDrawable dot(Context c, int color, float sizeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setSize(dp(c, sizeDp), dp(c, sizeDp));
        return g;
    }

    static TextView text(Context c, String s, float sp, int color, Typeface face) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color); t.setTypeface(face);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A small pill: a colored dot and a short line of text. Used for Claude's notice and the microphone badge. */
    static TextView pill(Context c, int dotColor) {
        TextView t = text(c, "", 15, TEXT, MEDIUM);
        t.setBackground(round(c, PANEL, 999, EDGE));
        t.setPadding(dp(c, 14), dp(c, 9), dp(c, 18), dp(c, 9));
        t.setCompoundDrawablesWithIntrinsicBounds(dot(c, dotColor, 8), null, null, null);
        t.setCompoundDrawablePadding(dp(c, 10));
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        if (android.os.Build.VERSION.SDK_INT >= 21) t.setElevation(dp(c, 6));
        return t;
    }

    // Google TV's safe area: nothing the viewer must read sits closer to the edge than this (5% of 960x540 dp).
    static final int SAFE_X = 48, SAFE_Y = 27;
    static final int FOCUS_FILL = 0xFFF1F3F4;   // a focused button turns near-white, its text dark
    static final int FOCUS_TEXT = 0xFF1F1F1F;
    static final int IDLE_FILL = 0xFF2B2C2E;

    /** Google TV focus: the focused view grows 5%, lifts (its shadow reads as a glow on the dark panels) and takes
     *  the lit background. Exactly one view has focus at a time, so exactly one view looks like this. */
    static void focusEffect(final View v, final android.graphics.drawable.Drawable idle, final android.graphics.drawable.Drawable lit) {
        v.setFocusable(true);
        v.setBackground(idle);
        final View.OnFocusChangeListener before = v.getOnFocusChangeListener();
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() { public void onFocusChange(View x, boolean f) {
            x.setBackground(f ? lit : idle);
            x.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(150).start();
            if (android.os.Build.VERSION.SDK_INT >= 21) x.setTranslationZ(f ? dp(x.getContext(), 10) : 0);
            if (before != null) before.onFocusChange(x, f);
        } });
    }

    /** The lit background: the fill plus a soft white ring around it (the "glow" of Google TV's focus guide). */
    static android.graphics.drawable.Drawable glow(Context c, int fill, float radiusDp) {
        GradientDrawable ring = round(c, white(70), radiusDp + 3, 0);
        GradientDrawable body = round(c, fill, radiusDp, 0xFFFFFFFF);
        body.setStroke(dp(c, 2), 0xFFFFFFFF);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
            new android.graphics.drawable.Drawable[] { ring, body });
        int g = dp(c, 3);
        l.setLayerInset(1, g, g, g, g);
        return l;
    }

    /** A TV button: a rounded pill that turns white and grows when focused. */
    static TextView button(Context c, String label, View.OnClickListener click) {
        final TextView b = text(c, label, 18, TEXT, MEDIUM);
        b.setPadding(dp(c, 26), dp(c, 12), dp(c, 26), dp(c, 12));
        b.setGravity(android.view.Gravity.CENTER_VERTICAL);
        b.setClickable(true);
        b.setOnClickListener(click);
        focusEffect(b, round(c, IDLE_FILL, 999, 0), glow(c, FOCUS_FILL, 999));
        b.setOnFocusChangeListener(chain(b.getOnFocusChangeListener(), new View.OnFocusChangeListener() {
            public void onFocusChange(View x, boolean f) { b.setTextColor(f ? FOCUS_TEXT : TEXT); } }));
        return b;
    }

    private static View.OnFocusChangeListener chain(final View.OnFocusChangeListener a, final View.OnFocusChangeListener b) {
        return new View.OnFocusChangeListener() { public void onFocusChange(View v, boolean f) { a.onFocusChange(v, f); b.onFocusChange(v, f); } };
    }

    static void fadeIn(View v) {
        v.animate().cancel();
        v.setAlpha(0f); v.setTranslationY(-dp(v.getContext(), 6)); v.setVisibility(View.VISIBLE);
        v.animate().alpha(1f).translationY(0).setDuration(220).start();
    }

    static void fadeOut(final View v) {
        v.animate().cancel();
        v.animate().alpha(0f).setDuration(260).withEndAction(new Runnable() { public void run() { v.setVisibility(View.GONE); } }).start();
    }

    static int white(int alpha) { return Color.argb(alpha, 255, 255, 255); }
}

package br.com.pedroflix.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/**
 * Design tokens. Coordinates use a centred 1920 x 1080 space (tvOS points at 1080p).
 *
 * Materials follow Apple's dark "thick/regular" glass: bigger surfaces are heavier. Focus follows
 * tvOS: a focused control turns bright (white) with dark text and lifts; everything else stays
 * quiet. Type uses size-specific tracking (tighter as it grows) and weight for hierarchy.
 */
final class TvDesign {
    // tvOS / iOS dark-mode system colours.
    static final int WHITE = 0xFFFFFFFF, LABEL = 0xFFF5F5F7, SECONDARY = 0x99EBEBF5, TERTIARY = 0x4DEBEBF5;
    static final int BLUE = 0xFF0A84FF, GREEN = 0xFF30D158, INDIGO = 0xFF5E5CE6, ORANGE = 0xFFFF9F0A,
            PINK = 0xFFFF375F, RED = 0xFFFF453A, GRAY = 0xFF8E8E93, TEAL = 0xFF40C8E0, PURPLE = 0xFFBF5AF2,
            YELLOW = 0xFFFFD60A;
    static final int INK = 0xFF1C1C1E;      // text on a focused (white) control
    static final int INK_SECONDARY = 0x993C3C43;
    static final int RADIUS = 22, TILE_RADIUS = 18;

    final float scale;
    final Context context;
    final LauncherPreferences prefs;

    TvDesign(Context context, LauncherPreferences prefs) {
        this.context = context; this.prefs = prefs;
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        scale = Math.min(metrics.widthPixels / 1920f, metrics.heightPixels / 1080f);
        syncMotion();
    }

    int px(float value) { return Math.max(1, Math.round(value * scale)); }

    /** Reduce Motion: PedroTv switch or the system "remove animations" setting. */
    boolean reduceMotion() {
        return prefs.flag("reduceMotion", false) || Settings.Global.getFloat(context.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
    }
    boolean reduceTransparency() { return prefs.flag("reduceTransparency", false); }
    void syncMotion() { Spring.reduceMotion = reduceMotion(); }
    int duration(int value) { return reduceMotion() ? 0 : value; }

    /** Size-specific tracking (Apple's rule): large display type tighter, small type slightly open. */
    static float tracking(int size) {
        if (size >= 60) return -.022f;
        if (size >= 40) return -.016f;
        if (size >= 28) return -.008f;
        if (size >= 22) return 0f;
        return .012f;
    }

    TextView text(String label, int size, int weight) {
        TextView view = new TextView(context);
        view.setText(label); view.setTextColor(LABEL);
        float fontScale = Math.min(1.3f, context.getResources().getConfiguration().fontScale);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size) * fontScale);
        view.setTypeface(font(weight));
        view.setLetterSpacing(tracking(size));
        view.setIncludeFontPadding(false);
        // Leading tracks size inversely: tight on display type, comfortable on body copy.
        view.setLineSpacing(0, size >= 40 ? 1.02f : 1.18f);
        return view;
    }

    /** 300 light, 400 regular, 500 medium, 600 semibold, 700 bold (system font, no bundled faces). */
    static Typeface font(int weight) {
        if (android.os.Build.VERSION.SDK_INT >= 28) return Typeface.create(Typeface.DEFAULT, weight, false);
        if (weight >= 700) return Typeface.create("sans-serif", Typeface.BOLD);
        if (weight >= 500) return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        if (weight <= 300) return Typeface.create("sans-serif-light", Typeface.NORMAL);
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    /** Glass material. Heavier = more opaque; Reduce Transparency makes it solid. */
    GradientDrawable material(float radius, boolean thick) {
        int top, bottom;
        if (reduceTransparency()) { top = 0xFF2C2C2E; bottom = 0xFF1C1C1E; }
        // No live blur on this TV: a heavy, near-solid material keeps text legible over the grid.
        else if (thick) { top = 0xFF2A2A2E; bottom = 0xFF1A1A1D; }
        else { top = 0x5C3A3A3E; bottom = 0x4D2A2A2E; }
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        drawable.setCornerRadius(px(radius));
        // A faint bright edge: light catching the edge of the material.
        drawable.setStroke(Math.max(1, px(1)), reduceTransparency() ? 0x33FFFFFF : 0x24FFFFFF);
        return drawable;
    }

    GradientDrawable fill(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color); drawable.setCornerRadius(px(radius));
        return drawable;
    }

    /** iOS Settings-style glyph plate: white line icon on a coloured rounded square. */
    View glyph(int[] icon, int color, int size) {
        View view = new View(context);
        GradientDrawable plate = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(color, .12f), color});
        plate.setCornerRadius(px(size * .26f));
        view.setBackground(plate);
        LineIcon glyph = new LineIcon(icon);
        int inset = px(size * .2f);
        android.graphics.drawable.InsetDrawable inner = new android.graphics.drawable.InsetDrawable(glyph, inset);
        if (android.os.Build.VERSION.SDK_INT >= 23) view.setForeground(inner);
        else view.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{plate, inner}));
        return view;
    }

    static int lighten(int color, float amount) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        return Color.argb(Color.alpha(color), r + Math.round((255 - r) * amount),
                g + Math.round((255 - g) * amount), b + Math.round((255 - b) * amount));
    }

    /** A standalone tvOS button: glass at rest, white with dark text when focused, springs on focus. */
    TextView button(String label, Runnable action) {
        TextView view = text(label, 26, 600);
        view.setId(View.generateViewId()); view.setGravity(Gravity.CENTER);
        view.setPadding(px(36), px(18), px(36), px(18));
        view.setFocusable(true); view.setFocusableInTouchMode(true); view.setClickable(true);
        view.setContentDescription(label);
        if (android.os.Build.VERSION.SDK_INT >= 26) view.setDefaultFocusHighlightEnabled(false);
        GradientDrawable rest = material(40, false), focus = fill(WHITE, 40);
        view.setBackground(rest);
        Spring lift = new Spring(1f, Spring.LIVELY, .32f, .0005f, value -> { view.setScaleX(value); view.setScaleY(value); });
        view.setOnFocusChangeListener((v, focused) -> {
            view.setBackground(focused ? focus : rest);
            view.setTextColor(focused ? INK : LABEL);
            lift.animateTo(focused ? 1.06f : 1f);
        });
        pressFeedback(view, lift, 1.06f);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    /** Immediate response on key-down (not on release): the control dips, then springs back. */
    static void pressFeedback(View view, Spring lift, float focusedScale) {
        view.setOnKeyListener((v, code, event) -> {
            if (code != android.view.KeyEvent.KEYCODE_DPAD_CENTER && code != android.view.KeyEvent.KEYCODE_ENTER) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) lift.animateTo(focusedScale * .96f);
            else if (event.getAction() == android.view.KeyEvent.ACTION_UP) lift.animateTo(v.isFocused() ? focusedScale : 1f);
            return false;
        });
    }
}

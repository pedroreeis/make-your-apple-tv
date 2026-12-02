package br.com.pedroflix.home;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * tvOS Control Center: one modal sidebar window (it owns focus; the home underneath cannot steal
 * it) with a navigation stack inside. Sub-pages push in from the right and pop back out to the
 * right — the same path in both directions — instead of 2.0's "close the window, open a new
 * window" for every submenu. The window itself enters from, and exits to, the edge it lives on.
 */
final class ControlPanel {
    interface Builder { void build(Page page); }
    interface KeyHook { boolean key(KeyEvent event); }

    private final Activity activity;
    private final TvDesign design;
    private final KeyHook keyHook;
    private Dialog dialog;
    private FrameLayout pages, sheet;
    private Spring presence, transition;
    private boolean closing;
    private final List<Builder> stack = new ArrayList<>();
    private final List<Integer> focusMemory = new ArrayList<>();
    private Page current;

    ControlPanel(Activity activity, TvDesign design, KeyHook keyHook) {
        this.activity = activity; this.design = design; this.keyHook = keyHook;
    }

    boolean visible() { return dialog != null && dialog.isShowing() && !closing; }

    /** Opens the panel on a root page (clears the stack). */
    void root(Builder builder) {
        stack.clear(); focusMemory.clear();
        if (!visible()) show();
        stack.add(builder); focusMemory.add(0);
        swap(builder, 0, 0);
    }

    /** Pushes a sub-page; it slides in from the right. */
    void push(Builder builder) {
        if (!visible()) { root(builder); return; }
        if (!focusMemory.isEmpty()) focusMemory.set(focusMemory.size() - 1, focusedIndex());
        stack.add(builder); focusMemory.add(0);
        swap(builder, 1, 0);
    }

    /** Rebuilds the current page in place (after a toggle), keeping the focused row. */
    void refresh() {
        if (!visible() || stack.isEmpty()) return;
        int index = focusedIndex();
        Builder builder = stack.get(stack.size() - 1);
        if (transition != null) transition.stop();
        pages.removeAllViews();
        current = build(builder);
        pages.addView(current.root, new FrameLayout.LayoutParams(-1, -1));
        current.focus(index);
    }

    /** Back: pops a page (it exits to the right), or closes the panel at the root. */
    void back() {
        KeyRouter.learner = null;
        if (stack.size() <= 1) { dismiss(); return; }
        stack.remove(stack.size() - 1); focusMemory.remove(focusMemory.size() - 1);
        swap(stack.get(stack.size() - 1), -1, focusMemory.get(focusMemory.size() - 1));
    }

    /** Pops back to the previous page and rebuilds it (after a sub-page changed its data). */
    void popAndRefresh(int levels) {
        for (int i = 0; i < levels && stack.size() > 1; i++) { stack.remove(stack.size() - 1); focusMemory.remove(focusMemory.size() - 1); }
        swap(stack.get(stack.size() - 1), -1, focusMemory.get(focusMemory.size() - 1));
    }

    void dismiss() {
        KeyRouter.learner = null;
        if (dialog == null || closing) return;
        if (presence == null || Spring.reduceMotion) { finish(); return; }
        closing = true;
        // Input is never locked out by a transition: while the sheet slides away, the remote
        // already talks to the home underneath.
        Window window = dialog.getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        presence.animateTo(0);
    }

    private void finish() {
        closing = false;
        if (presence != null) presence.stop();
        if (dialog != null) { try { dialog.dismiss(); } catch (RuntimeException ignored) { } }
        dialog = null; stack.clear(); focusMemory.clear(); current = null;
    }

    private void show() {
        // Reopened while the previous sheet is still sliding away: retire it first, so its
        // end-of-animation cleanup can never close the new one.
        if (dialog != null) {
            if (presence != null) presence.stop();
            try { dialog.dismiss(); } catch (RuntimeException ignored) { }
            dialog = null;
        }
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet = new FrameLayout(activity);
        sheet.setBackground(design.material(44, true));
        sheet.setClipToOutline(true);
        pages = new FrameLayout(activity);
        sheet.addView(pages, new FrameLayout.LayoutParams(-1, -1));
        dialog.setContentView(sheet);
        dialog.setOnKeyListener((d, code, event) -> {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) back();
                return true;
            }
            return keyHook.key(event);
        });
        dialog.setOnDismissListener(d -> { if (dialog == d) { dialog = null; closing = false; } });
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setWindowAnimations(0); // our own spring owns the motion
            window.setLayout(design.px(660), design.px(1080 - 64));
            window.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            WindowManager.LayoutParams params = window.getAttributes();
            params.x = design.px(32); params.dimAmount = .42f;
            window.setAttributes(params); window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            // Real cross-window blur only where the device supports it AND has the RAM for it.
            android.app.ActivityManager.MemoryInfo memory = new android.app.ActivityManager.MemoryInfo();
            ((android.app.ActivityManager) activity.getSystemService(Activity.ACTIVITY_SERVICE)).getMemoryInfo(memory);
            if (android.os.Build.VERSION.SDK_INT >= 31 && memory.totalMem > 3L * 1024 * 1024 * 1024 &&
                    !design.reduceTransparency() && activity.getWindowManager().isCrossWindowBlurEnabled()) {
                window.setBackgroundBlurRadius(design.px(40));
            }
        }
        closing = false;
        float travel = design.px(90);
        presence = new Spring(0, Spring.CALM, .36f, .002f, value -> {
            sheet.setTranslationX((1 - value) * travel);
            sheet.setAlpha(Math.min(1, value * 1.4f));
            if (closing && value <= .01f) finish();
        });
        presence.animateTo(1);
    }

    private void swap(Builder builder, int direction, int focusIndex) {
        Page incoming = build(builder);
        View outgoing = current != null ? current.root : null;
        if (transition != null) transition.stop();
        // An interrupted transition: keep only the page on screen now; it leaves from where it is.
        for (int i = pages.getChildCount() - 1; i >= 0; i--) if (pages.getChildAt(i) != outgoing) pages.removeViewAt(i);
        current = incoming;
        pages.addView(incoming.root, new FrameLayout.LayoutParams(-1, -1));
        incoming.focus(focusIndex);
        if (direction == 0 || Spring.reduceMotion || outgoing == null) {
            if (outgoing != null) pages.removeView(outgoing);
            return;
        }
        float width = design.px(660);
        // One progress spring drives both pages, so a fast double "Back" retargets smoothly.
        final View out = outgoing;
        final float outStart = out.getTranslationX(), outAlpha = out.getAlpha();
        transition = new Spring(0, Spring.CALM, .34f, .002f, value -> {
            incoming.root.setTranslationX((1 - value) * width * .22f * direction);
            incoming.root.setAlpha(value);
            out.setTranslationX(outStart - value * width * .16f * direction);
            out.setAlpha(outAlpha * (1 - value));
            if (value >= .999f) pages.removeView(out);
        });
        incoming.root.setAlpha(0);
        transition.animateTo(1);
    }

    private Page build(Builder builder) {
        Page page = new Page();
        builder.build(page);
        return page;
    }

    private int focusedIndex() {
        if (current == null) return 0;
        for (int i = 0; i < current.focusables.size(); i++) if (current.focusables.get(i).hasFocus()) return i;
        return 0;
    }

    // ------------------------------------------------------------------------------------------

    final class Page {
        final ScrollView root = new ScrollView(activity);
        final LinearLayout content = new LinearLayout(activity);
        final List<View> focusables = new ArrayList<>();
        private LinearLayout moduleRow;

        Page() {
            content.setOrientation(LinearLayout.VERTICAL);
            content.setClipChildren(false); content.setClipToPadding(false);
            content.setPadding(design.px(36), design.px(40), design.px(36), design.px(48));
            root.setVerticalScrollBarEnabled(false); root.setClipChildren(false);
            root.setFillViewport(true); root.setSmoothScrollingEnabled(true);
            root.addView(content, new FrameLayout.LayoutParams(-1, -2));
        }

        Page header(String title, String subtitle) {
            TextView heading = design.text(title, 44, 700);
            content.addView(heading, new LinearLayout.LayoutParams(-1, -2));
            if (subtitle != null && !subtitle.isEmpty()) {
                TextView detail = design.text(subtitle, 21, 400); detail.setTextColor(TvDesign.SECONDARY);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = design.px(12);
                content.addView(detail, params);
            }
            spacer(26);
            return this;
        }

        /** Large clock header used by the Control Center root (tvOS shows the time up top). */
        Page clock(String date) {
            android.widget.TextClock clock = new android.widget.TextClock(activity);
            clock.setFormat12Hour("h:mm"); clock.setFormat24Hour("HH:mm");
            clock.setTextColor(TvDesign.LABEL); clock.setTypeface(TvDesign.font(300));
            clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, design.px(78));
            clock.setLetterSpacing(TvDesign.tracking(78)); clock.setIncludeFontPadding(false);
            content.addView(clock, new LinearLayout.LayoutParams(-1, -2));
            TextView day = design.text(date, 22, 500); day.setTextColor(TvDesign.SECONDARY);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.topMargin = design.px(6);
            content.addView(day, params);
            spacer(28);
            return this;
        }

        Page section(String title) {
            TextView label = design.text(title.toUpperCase(java.util.Locale.getDefault()), 18, 600);
            label.setTextColor(TvDesign.SECONDARY);
            label.setPadding(design.px(8), design.px(14), 0, design.px(12));
            content.addView(label, new LinearLayout.LayoutParams(-1, -2));
            return this;
        }

        Page note(String text) {
            TextView note = design.text(text, 20, 400); note.setTextColor(TvDesign.SECONDARY);
            note.setPadding(design.px(8), design.px(6), design.px(8), design.px(16));
            content.addView(note, new LinearLayout.LayoutParams(-1, -2));
            return this;
        }

        void spacer(int height) { content.addView(new View(activity), new LinearLayout.LayoutParams(1, design.px(height))); }

        /** Control Center module: a big rounded tile, two per row. */
        View module(String title, String detail, int[] icon, int color, Runnable action) {
            if (moduleRow == null || moduleRow.getChildCount() >= 2) {
                moduleRow = new LinearLayout(activity); moduleRow.setClipChildren(false);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, design.px(156));
                params.bottomMargin = design.px(16);
                content.addView(moduleRow, params);
            }
            LinearLayout tile = new LinearLayout(activity);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(design.px(22), design.px(20), design.px(22), design.px(18));
            View glyph = design.glyph(icon, color, 52);
            tile.addView(glyph, new LinearLayout.LayoutParams(design.px(52), design.px(52)));
            View fill = new View(activity); tile.addView(fill, new LinearLayout.LayoutParams(1, 0, 1));
            TextView name = design.text(title, 24, 600); name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
            tile.addView(name);
            TextView sub = design.text(detail, 18, 400); sub.setTextColor(TvDesign.SECONDARY); sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-2, -2); subParams.topMargin = design.px(4);
            tile.addView(sub, subParams);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
            if (moduleRow.getChildCount() == 1) params.leftMargin = design.px(16);
            moduleRow.addView(tile, params);
            focusable(tile, 30, action, new TextView[]{name}, new TextView[]{sub}, 1.045f);
            return tile;
        }

        /** iOS Settings-style row: glyph, label, value, chevron. */
        View row(int[] icon, int color, String label, String value, boolean chevron, Runnable action) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(design.px(icon != null ? 16 : 26), 0, design.px(22), 0);
            row.setMinimumHeight(design.px(78));
            if (icon != null) {
                View glyph = design.glyph(icon, color, 46);
                LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(design.px(46), design.px(46));
                g.rightMargin = design.px(18);
                row.addView(glyph, g);
            }
            TextView name = design.text(label, 25, 500); name.setSingleLine(false); name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView detail = null;
            if (value != null && !value.isEmpty()) {
                detail = design.text(value, 22, 400); detail.setTextColor(TvDesign.SECONDARY);
                detail.setSingleLine(true); detail.setEllipsize(TextUtils.TruncateAt.END);
                detail.setMaxWidth(design.px(230));
                LinearLayout.LayoutParams d = new LinearLayout.LayoutParams(-2, -2); d.leftMargin = design.px(14);
                row.addView(detail, d);
            }
            TextView arrow = null;
            if (chevron) {
                arrow = design.text("›", 34, 400); arrow.setTextColor(TvDesign.TERTIARY);
                LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(-2, -2); a.leftMargin = design.px(12);
                row.addView(arrow, a);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = design.px(10);
            content.addView(row, params);
            focusable(row, 22, action, new TextView[]{name}, new TextView[]{detail, arrow}, 1.03f);
            return row;
        }

        /** A switch row: the value reads Ativado/Desativado and the glyph turns green when on. */
        View toggle(String label, boolean on, Runnable flip) {
            return row(on ? LineIcon.CHECK : LineIcon.PLUS, on ? TvDesign.GREEN : TvDesign.GRAY, label,
                    on ? "Ativado" : "Desativado", false, flip);
        }

        private void focusable(View view, float radius, Runnable action, TextView[] primary, TextView[] secondary, float lifted) {
            view.setId(View.generateViewId());
            view.setFocusable(true); view.setFocusableInTouchMode(true); view.setClickable(true);
            if (android.os.Build.VERSION.SDK_INT >= 26) view.setDefaultFocusHighlightEnabled(false);
            GradientDrawable rest = design.fill(design.reduceTransparency() ? 0xFF3A3A3C : 0x1FFFFFFF, radius);
            GradientDrawable focus = design.fill(TvDesign.WHITE, radius);
            view.setBackground(rest);
            Spring lift = new Spring(1, Spring.LIVELY, .3f, .0005f, value -> { view.setScaleX(value); view.setScaleY(value); });
            view.setOnFocusChangeListener((v, focused) -> {
                view.setBackground(focused ? focus : rest);
                for (TextView text : primary) if (text != null) text.setTextColor(focused ? TvDesign.INK : TvDesign.LABEL);
                for (TextView text : secondary) if (text != null) text.setTextColor(focused ? TvDesign.INK_SECONDARY : TvDesign.SECONDARY);
                lift.animateTo(focused ? lifted : 1f);
                if (focused) reveal(view);
            });
            TvDesign.pressFeedback(view, lift, lifted);
            view.setOnClickListener(v -> action.run());
            focusables.add(view);
        }

        /** Keep the focused row comfortably inside the sheet, scrolling smoothly. */
        private void reveal(View view) {
            int top = 0; View walker = view;
            while (walker != null && walker != content) { top += walker.getTop(); walker = (View) walker.getParent(); }
            int margin = design.px(120);
            int y = root.getScrollY();
            if (top - margin < y) root.smoothScrollTo(0, Math.max(0, top - margin));
            else if (top + view.getHeight() + margin > y + root.getHeight()) root.smoothScrollTo(0, top + view.getHeight() + margin - root.getHeight());
        }

        void focus(int index) {
            if (focusables.isEmpty()) { root.requestFocus(); return; }
            View target = focusables.get(Math.max(0, Math.min(index, focusables.size() - 1)));
            target.post(target::requestFocus);
        }

        ViewGroup content() { return content; }
    }
}

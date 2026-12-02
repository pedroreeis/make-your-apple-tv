package br.com.pedroflix.home;

import android.animation.TimeAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * A tvOS-style app icon. Focus lifts it on a spring (with a touch of overshoot: the lift is the
 * one physical moment of the interaction), a specular sheen glides across the glass in the
 * direction focus travelled, and the top edge catches the light.
 *
 * Rounded corners come from a BitmapShader (anti-aliased, no clipPath/stencil per frame), the
 * bitmap is pre-sized to the tile, and nothing redraws while focus is still.
 */
final class AppTile extends View {
    interface FocusListener { void focus(AppTile tile, boolean focused, float progress); }

    static final float FOCUS_SCALE = 1.1f;
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix(), sheenMatrix = new Matrix();
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    { ringPaint.setStyle(Paint.Style.STROKE); ringPaint.setColor(0xFFFFFFFF); }
    private final float radius;
    private final Spring lift, sheen;
    private Bitmap art;
    private float progress, sheenPosition;
    private boolean focusedNow;
    private FocusListener listener;
    private TimeAnimator jiggle;
    private float jigglePhase;

    AppTile(Context context, float radius) {
        super(context);
        this.radius = radius;
        setFocusable(true); setFocusableInTouchMode(true); setClickable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false);
        fillPaint.setColor(0xFF2C2C2E);
        edgePaint.setStyle(Paint.Style.STROKE);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), AppTile.this.radius);
            }
        });
        lift = new Spring(0, Spring.LIVELY, .34f, .001f, value -> {
            progress = value;
            float scale = 1 + (FOCUS_SCALE - 1) * value;
            setScaleX(scale); setScaleY(scale);
            setTranslationZ(value * radius * 1.2f);
            if (listener != null) listener.focus(this, focusedNow, value);
            invalidate();
        });
        sheen = new Spring(0, Spring.CALM, .55f, .002f, value -> { sheenPosition = value; invalidate(); });
    }

    void listener(FocusListener listener) { this.listener = listener; }

    /** Text drawn on the tile while it has no art (a content card whose poster did not load). */
    void placeholder(String text) { placeholder = text; invalidate(); }
    private String placeholder;
    private final android.text.TextPaint textPaint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);

    /** "Continue watching" progress (0..1), drawn as a thin bar like the TV app; <= 0 hides it. */
    void playback(float fraction) { playback = fraction; invalidate(); }
    private float playback;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    float progress() { return progress; }

    void art(Bitmap bitmap) {
        art = bitmap;
        if (bitmap == null) { artPaint.setShader(null); invalidate(); return; }
        artPaint.setShader(new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        updateMatrix(); invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        rect.set(0, 0, w, h);
        edgePaint.setStrokeWidth(Math.max(1f, h / 120f));
        sheenPaint.setShader(new LinearGradient(0, 0, w * .55f, h, new int[]{0x00FFFFFF, 0x3DFFFFFF, 0x00FFFFFF},
                new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
        edgePaint.setShader(new LinearGradient(0, 0, 0, h * .5f, 0x99FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        updateMatrix();
    }

    private void updateMatrix() {
        if (art == null || getWidth() == 0) return;
        float scale = Math.max(getWidth() / (float) art.getWidth(), getHeight() / (float) art.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate((getWidth() - art.getWidth() * scale) / 2, (getHeight() - art.getHeight() * scale) / 2);
        artPaint.getShader().setLocalMatrix(matrix);
    }

    @Override protected void onFocusChanged(boolean gained, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(gained, direction, previous);
        focusedNow = gained;
        lift.animateTo(gained ? 1 : 0);
        if (gained) {
            // The highlight enters from the side focus came from and glides toward rest:
            // intermediate frames hint where the motion is going.
            float from = direction == View.FOCUS_LEFT ? .9f : direction == View.FOCUS_RIGHT ? -.9f :
                    direction == View.FOCUS_UP ? .45f : -.45f;
            sheen.snapTo(from); sheen.animateTo(-.15f);
        }
    }

    /** Immediate press response: dip on key-down, spring back on release. */
    void press(boolean down) { lift.animateTo(down ? .55f : (isFocused() ? 1 : 0)); }

    /** Refusal feedback (a move that is not allowed): a short horizontal shake. */
    void refuse() {
        Spring shake = new Spring(0, .25f, .18f, .2f, this::setTranslationX);
        shake.kick(radius * 60);
    }

    /** tvOS edit mode: the selected icon wiggles. Reduced motion shows a steady ring instead. */
    void jiggle(boolean on) {
        if (on && jiggle == null && !Spring.reduceMotion) {
            jiggle = new TimeAnimator();
            jigglePhase = (getId() % 7) / 7f;
            jiggle.setTimeListener((animation, total, delta) ->
                    setRotation((float) Math.sin((total / 1000f + jigglePhase) * Math.PI * 2 * 4.2) * 1.6f));
            jiggle.start();
        } else if (!on && jiggle != null) { jiggle.cancel(); jiggle = null; setRotation(0); }
        editing = on; invalidate();
    }
    private boolean editing;

    @Override protected void onDetachedFromWindow() { lift.stop(); sheen.stop(); jiggle(false); super.onDetachedFromWindow(); }

    @Override protected void onDraw(Canvas canvas) {
        if (art != null) canvas.drawRoundRect(rect, radius, radius, artPaint);
        else {
            canvas.drawRoundRect(rect, radius, radius, fillPaint);
            if (placeholder != null && getWidth() > 0) {
                textPaint.setColor(0xD9FFFFFF); textPaint.setTextSize(getHeight() * .13f);
                textPaint.setTypeface(TvDesign.font(600));
                CharSequence line = android.text.TextUtils.ellipsize(placeholder, textPaint, getWidth() * .84f, android.text.TextUtils.TruncateAt.END);
                canvas.drawText(line, 0, line.length(), getWidth() * .08f, getHeight() * .88f, textPaint);
            }
        }
        if (progress > .01f) {
            // The band moves inside the shader, while the geometry stays the tile itself:
            // the sheen can never paint outside the rounded icon.
            sheenMatrix.setTranslate(sheenPosition * getWidth(), 0);
            sheenPaint.getShader().setLocalMatrix(sheenMatrix);
            sheenPaint.setAlpha(Math.round(255 * Math.min(1, progress)));
            canvas.drawRoundRect(rect, radius, radius, sheenPaint);
            edgePaint.setAlpha(Math.round(200 * Math.min(1, progress)));
            float inset = edgePaint.getStrokeWidth() / 2;
            canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset, radius, radius, edgePaint);
        }
        if (playback > 0) {
            float inset = getWidth() * .06f, bar = Math.max(3f, getHeight() / 34f);
            float y = getHeight() - inset * .8f - bar, width = getWidth() - inset * 2;
            trackPaint.setColor(0x8C000000);
            canvas.drawRoundRect(inset, y, inset + width, y + bar, bar, bar, trackPaint);
            trackPaint.setColor(0xF2FFFFFF);
            canvas.drawRoundRect(inset, y, inset + width * Math.min(1, playback), y + bar, bar, bar, trackPaint);
        }
        if (editing && Spring.reduceMotion) {
            ringPaint.setStrokeWidth(Math.max(2f, getHeight() / 45f));
            float inset = ringPaint.getStrokeWidth() / 2;
            canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset, radius, radius, ringPaint);
        }
    }
}

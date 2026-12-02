package br.com.pedroflix.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Full-screen backdrop and Top Shelf art, built from GPU-composited layers:
 *   base (theme gradient or the user's photo) → two art layers that cross-fade → legibility scrim.
 *
 * 2.0 redrew one big Canvas (mountains + photo + art + scrim) on every animation frame, which is
 * where much of the measured jank came from. Here a transition only changes a layer's alpha;
 * nothing is re-rasterised. Apps without bundled art get an "ambient" backdrop: their icon
 * shrunk to a few pixels and scaled back up with bilinear filtering — a free, soft blur.
 */
final class Backdrop extends FrameLayout {
    private final Base base;
    private final ImageView[] layers = new ImageView[2];
    private final FrameLayout artGroup;
    private int front = 0;
    private Object current;

    Backdrop(Context context) {
        super(context);
        base = new Base(context);
        addView(base, new LayoutParams(-1, -1));
        artGroup = new FrameLayout(context);
        addView(artGroup, new LayoutParams(-1, -1));
        for (int i = 0; i < 2; i++) {
            ImageView layer = new ImageView(context);
            layer.setScaleType(ImageView.ScaleType.CENTER_CROP);
            layer.setAlpha(0f);
            layers[i] = layer;
            artGroup.addView(layer, new LayoutParams(-1, -1));
        }
        addView(new Scrim(context), new LayoutParams(-1, -1));
    }

    void theme(String name) { base.theme(name); }
    void photo(Bitmap photo) { base.photo(photo); }

    /** Cross-fades to new art. Same art again is a no-op, so focus jitter costs nothing. */
    void art(Bitmap bitmap, int duration) {
        if (bitmap == current) return;
        current = bitmap;
        ImageView incoming = layers[1 - front], outgoing = layers[front];
        incoming.animate().cancel(); outgoing.animate().cancel();
        if (bitmap == null) {
            outgoing.animate().alpha(0f).setDuration(duration).start();
            return;
        }
        incoming.setImageBitmap(bitmap);
        incoming.bringToFront();
        // Start from the on-screen alpha: an interrupted fade continues, it never jumps.
        incoming.animate().alpha(1f).setDuration(duration).setInterpolator(EASE)
                .withEndAction(() -> { outgoing.setAlpha(0f); outgoing.setImageDrawable(null); }).start();
        front = 1 - front;
    }

    /** tvOS dims the Top Shelf as the grid scrolls over it. */
    void dim(float progress) { artGroup.setAlpha(1f - .62f * progress); base.setAlpha(1f - .35f * progress); }

    static final android.animation.TimeInterpolator EASE = new android.view.animation.PathInterpolator(.25f, .1f, .25f, 1f);

    /** Static base: a theme gradient with a soft light source, or the user's photo. */
    private static final class Base extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Rect src = new android.graphics.Rect();
        private final android.graphics.RectF dst = new android.graphics.RectF();
        private String theme = "graphite";
        private Bitmap photo;
        private Shader sky, glow;
        Base(Context context) { super(context); }
        void theme(String name) { theme = name; build(getWidth(), getHeight()); invalidate(); }
        void photo(Bitmap image) { photo = image; invalidate(); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { build(w, h); }
        private void build(int w, int h) {
            if (w == 0 || h == 0) return;
            int[] colors; int light;
            switch (theme) {
                case "ocean": colors = new int[]{0xFF06223A, 0xFF0B3B57, 0xFF041522}; light = 0x5540C8E0; break;
                case "dusk":  colors = new int[]{0xFF2A1B3D, 0xFF5B2E4F, 0xFF140D1F}; light = 0x55FF9F7A; break;
                case "night": colors = new int[]{0xFF0A0F24, 0xFF1A2147, 0xFF05070F}; light = 0x445E5CE6; break;
                default:      colors = new int[]{0xFF1D1F24, 0xFF2B2E36, 0xFF0B0C0F}; light = 0x33FFFFFF; break;
            }
            sky = new LinearGradient(0, 0, w * .3f, h, colors, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP);
            glow = new RadialGradient(w * .78f, h * .08f, w * .7f, light, 0x00000000, Shader.TileMode.CLAMP);
        }
        @Override protected void onDraw(Canvas canvas) {
            if (photo != null) {
                float ratio = Math.max(getWidth() / (float) photo.getWidth(), getHeight() / (float) photo.getHeight());
                float w = photo.getWidth() * ratio, h = photo.getHeight() * ratio;
                src.set(0, 0, photo.getWidth(), photo.getHeight());
                dst.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
                paint.setShader(null); canvas.drawBitmap(photo, src, dst, paint);
                return;
            }
            if (sky == null) build(getWidth(), getHeight());
            paint.setShader(sky); canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setShader(glow); canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setShader(null);
        }
    }

    /** Darkens the bottom (where the grid lives) and the left (where the shelf title sits). */
    private static final class Scrim extends View {
        private final Paint paint = new Paint();
        private Shader bottom, left;
        Scrim(Context context) { super(context); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            bottom = new LinearGradient(0, 0, 0, h, new int[]{0x66000000, 0x00000000, 0x14000000, 0xD9000000, 0xF2000000},
                    new float[]{0, .16f, .42f, .68f, 1}, Shader.TileMode.CLAMP);
            left = new LinearGradient(0, 0, w * .62f, 0, 0x8C000000, 0x00000000, Shader.TileMode.CLAMP);
        }
        @Override protected void onDraw(Canvas canvas) {
            paint.setShader(left); canvas.drawRect(0, 0, getWidth(), getHeight() * .72f, paint);
            paint.setShader(bottom); canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        }
    }
}

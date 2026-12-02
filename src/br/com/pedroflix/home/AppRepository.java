package br.com.pedroflix.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App discovery and artwork. Application context only; package queries and image work run on one
 * background worker. Every bitmap is produced at its final on-screen size (tiles in RGB_565,
 * opaque), so a 40-app grid costs about 5 MB and nothing is scaled per frame.
 */
final class AppRepository implements AutoCloseable {
    static final int APP = 0, INPUT = 1, CONTROL = 2;

    static final class Entry {
        final String id, label;
        final Intent launch;
        final int kind;
        Entry(String id, String label, Intent launch, int kind) {
            this.id = id; this.label = label; this.launch = launch; this.kind = kind;
        }
        boolean input() { return kind == INPUT; }
        String action() { return kind == INPUT ? "input:" + id : kind == CONTROL ? KeyMap.CONTROL_CENTER : "app:" + id; }
    }
    interface Result { void ready(List<Entry> entries, String error); }
    interface ArtResult { void ready(Bitmap bitmap, boolean bundled); }

    private final Context context;
    private final PackageManager packages;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> images = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private final java.util.Set<String> bundled = Collections.synchronizedSet(new java.util.HashSet<>());
    private volatile boolean closed;
    private int generation;
    private int tileWidth = 308, tileHeight = 185;

    AppRepository(Context context) { this.context = context.getApplicationContext(); packages = context.getPackageManager(); }

    void tileSize(int width, int height) { tileWidth = width; tileHeight = height; }

    /**
     * Bundled Top Shelf art by app FAMILY, not exact package: the TV, phone and kids builds of
     * YouTube (or Netflix, Globoplay) all get their art. 3.0 matched exact TV package names only,
     * so any other build fell back to a blurry blob.
     */
    static int wallpaperResource(String id) {
        if (id == null) return 0;
        if (id.equals(LauncherPolicy.STORE)) return R.raw.wallpaper_playstore;
        if (id.startsWith("com.netflix.")) return R.raw.wallpaper_netflix;
        if (id.equals("br.com.pedroflix.tv") || id.startsWith("br.com.pedroflix.tv.")) return R.raw.wallpaper_pedroflix;
        if (id.startsWith("com.google.android.youtube") && !id.contains("music")) return R.raw.wallpaper_youtube;
        if (id.startsWith("com.google.android.apps.youtube") && !id.contains("music")) return R.raw.wallpaper_youtube;
        if (id.startsWith("com.globo.")) return R.raw.wallpaper_globoplay;
        return 0;
    }

    void refresh(Result callback) {
        final int request = ++generation;
        worker.execute(() -> {
            List<Entry> result = new ArrayList<>(); String error = null;
            try {
                Map<String, Entry> found = new LinkedHashMap<>();
                for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                    for (ResolveInfo info : packages.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                        String id = info.activityInfo.packageName;
                        if (id.equals(context.getPackageName()) || found.containsKey(id)) continue;
                        Intent launch = packages.getLeanbackLaunchIntentForPackage(id);
                        if (launch == null) launch = packages.getLaunchIntentForPackage(id);
                        if (launch != null) found.put(id, new Entry(id, info.loadLabel(packages).toString(), launch, APP));
                    }
                }
                result.addAll(found.values());
                result.add(new Entry(LauncherPolicy.CONTROL, "Ajustes", null, CONTROL));
                Collections.sort(result, (a, b) -> a.label.compareToIgnoreCase(b.label));
                TvInputManager inputs = (TvInputManager) context.getSystemService(Context.TV_INPUT_SERVICE);
                if (inputs != null) for (TvInputInfo info : inputs.getTvInputList()) {
                    if (info.getType() != TvInputInfo.TYPE_HDMI || info.getParentId() != null || info.isHidden(context)) continue;
                    CharSequence custom = info.loadCustomLabel(context);
                    CharSequence label = custom != null ? custom : info.loadLabel(context);
                    result.add(new Entry(info.getId(), label == null ? "HDMI" : label.toString(),
                            new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.getId())), INPUT));
                }
            } catch (RuntimeException exception) {
                Log.w("PedroTv", "Package discovery failed: " + exception.getClass().getSimpleName());
                error = "Não foi possível atualizar os apps. Tente novamente.";
            }
            final String message = error;
            main.post(() -> { if (!closed && request == generation) callback.ready(Collections.unmodifiableList(result), message); });
        });
    }

    /** Tile art (hero=false) or Top Shelf art (hero=true). Callback on the main thread. */
    void art(Entry entry, boolean hero, ArtResult callback) {
        if (closed) { callback.ready(null, false); return; }
        final String key = entry.id + (hero ? ":hero" : ":tile");
        Bitmap cached = images.get(key);
        if (cached != null) { callback.ready(cached, bundled.contains(key)); return; }
        worker.execute(() -> {
            Bitmap bitmap = images.get(key);
            if (bitmap == null && !closed) {
                try {
                    if (hero) {
                        bitmap = loadBundledWallpaper(entry.id);
                        if (bitmap != null) bundled.add(key);
                        else bitmap = aurora(tile(entry));
                    } else bitmap = tile(entry);
                    if (bitmap != null) images.put(key, bitmap);
                } catch (PackageManager.NameNotFoundException | RuntimeException | OutOfMemoryError exception) {
                    Log.w("PedroTv", "App image unavailable: " + exception.getClass().getSimpleName());
                    bitmap = null;
                }
            }
            final Bitmap result = bitmap;
            final boolean isBundled = bundled.contains(key);
            main.post(() -> { if (!closed) callback.ready(result, isBundled); });
        });
    }

    /** 2.0 decoded these as 1920x1080 PNGs at full size (4 MB each) into an 8 MB cache, so cycling
     *  the dock re-decoded them constantly. They now ship as 960x540 JPEGs (~1 MB decoded). */
    private Bitmap loadBundledWallpaper(String id) {
        int resource = wallpaperResource(id);
        if (resource == 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false; options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeResource(context.getResources(), resource, options);
    }

    private Bitmap tile(Entry entry) throws PackageManager.NameNotFoundException {
        Bitmap cached = images.get(entry.id + ":tile");
        if (cached != null) return cached;
        int width = tileWidth, height = tileHeight;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (entry.kind != APP) {
            boolean control = entry.kind == CONTROL;
            paint.setShader(new LinearGradient(0, 0, 0, height, control ? 0xFF9A9AA0 : 0xFF3A3A3F,
                    control ? 0xFF5E5E64 : 0xFF1F1F23, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, width, height, paint);
            LineIcon glyph = new LineIcon(control ? LineIcon.GEAR : LineIcon.HDMI, control ? 0xFF2C2C30 : 0xF2FFFFFF);
            int size = Math.round(height * .5f);
            glyph.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2);
            glyph.draw(canvas);
            images.put(entry.id + ":tile", bitmap);
            return bitmap;
        }
        Drawable image = packages.getActivityBanner(entry.launch);
        if (image == null) image = packages.getApplicationBanner(entry.id);
        if (image != null) {
            // TV banner: fills the icon edge to edge, like a tvOS app icon.
            drawCover(canvas, image, width, height);
        } else {
            android.content.pm.ApplicationInfo info = packages.getApplicationInfo(entry.id, 0);
            Drawable icon = null;
            if (info.icon != 0) icon = packages.getResourcesForApplication(info)
                    .getDrawableForDensity(info.icon, android.util.DisplayMetrics.DENSITY_XXXHIGH, null);
            if (icon == null) icon = packages.getApplicationIcon(entry.id);
            int plate = plateColor(icon);
            paint.setShader(new LinearGradient(0, 0, 0, height, TvDesign.lighten(plate, .10f), plate, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, width, height, paint);
            int size = Math.round(height * .62f);
            icon.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2);
            icon.draw(canvas);
        }
        images.put(entry.id + ":tile", bitmap);
        return bitmap;
    }

    private static void drawCover(Canvas canvas, Drawable image, int width, int height) {
        float iw = Math.max(1, image.getIntrinsicWidth()), ih = Math.max(1, image.getIntrinsicHeight());
        float ratio = Math.max(width / iw, height / ih);
        int w = Math.round(iw * ratio), h = Math.round(ih * ratio);
        image.setBounds((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2);
        image.draw(canvas);
    }

    /** Backplate colour for icon-only apps: the average colour of the icon's outer ring. */
    private static int plateColor(Drawable icon) {
        Bitmap probe = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
        icon.setBounds(0, 0, 24, 24); icon.draw(new Canvas(probe));
        long r = 0, g = 0, b = 0, n = 0;
        for (int y = 0; y < 24; y++) for (int x = 0; x < 24; x++) {
            if (x > 3 && x < 20 && y > 3 && y < 20) continue;
            int c = probe.getPixel(x, y);
            if ((c >>> 24) < 160) continue;
            r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255; n++;
        }
        probe.recycle();
        if (n < 12) return 0xFF2C2C2E; // transparent edges (adaptive icon foreground): neutral plate
        return 0xFF000000 | ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
    }

    /**
     * "Aurora" backdrop for apps without bundled art: the icon's two dominant colours as soft
     * light over a deep base, like a macOS/iOS wallpaper. Smooth radial gradients survive being
     * scaled to 1080p, unlike the 3.0 trick of blowing a 12x7 thumbnail up (a muddy blob).
     */
    static Bitmap aurora(Bitmap tile) {
        if (tile == null) return null;
        int[] palette = palette(tile);
        int w = 480, h = 270;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        paint.setShader(new LinearGradient(0, 0, 0, h, tone(palette[0], .20f, .9f), 0xFF050507, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        glow(canvas, paint, w * .76f, h * .10f, w * .80f, tone(palette[0], .70f, 1.05f), .92f);
        glow(canvas, paint, w * .10f, h * .96f, w * .62f, tone(palette[1], .52f, 1.05f), .78f);
        glow(canvas, paint, w * .48f, -h * .18f, w * .34f, 0xFFFFFFFF, .07f);
        return out;
    }

    private static void glow(Canvas canvas, Paint paint, float x, float y, float radius, int color, float alpha) {
        int a = Math.round(255 * alpha);
        paint.setShader(new android.graphics.RadialGradient(x, y, radius,
                new int[]{(color & 0x00FFFFFF) | (a << 24), (color & 0x00FFFFFF) | ((a / 3) << 24), color & 0x00FFFFFF},
                new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, canvas.getWidth(), canvas.getHeight(), paint);
    }

    /** Same hue, new brightness, slightly richer saturation. */
    private static int tone(int color, float value, float saturation) {
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(1f, hsv[1] * saturation + .04f);
        hsv[2] = value;
        return android.graphics.Color.HSVToColor(hsv);
    }

    /** Two dominant chromatic colours (hue histogram weighted by saturation and value). */
    static int[] palette(Bitmap source) {
        Bitmap probe = Bitmap.createScaledBitmap(source, 32, 18, true);
        float[] weight = new float[18];
        long[][] sum = new long[18][3];
        float[] hsv = new float[3];
        for (int y = 0; y < probe.getHeight(); y++) for (int x = 0; x < probe.getWidth(); x++) {
            int c = probe.getPixel(x, y);
            android.graphics.Color.colorToHSV(c, hsv);
            if (hsv[1] < .22f || hsv[2] < .18f) continue; // greys, whites and near-black carry no colour
            int bin = Math.min(17, (int) (hsv[0] / 20f));
            float wgt = hsv[1] * hsv[2];
            weight[bin] += wgt;
            sum[bin][0] += (c >> 16) & 255; sum[bin][1] += (c >> 8) & 255; sum[bin][2] += c & 255;
        }
        if (probe != source) probe.recycle();
        int first = -1, second = -1;
        for (int i = 0; i < 18; i++) if (weight[i] > 0 && (first < 0 || weight[i] > weight[first])) first = i;
        if (first < 0) return new int[]{0xFF3B4A6B, 0xFF2B2F3D}; // monochrome icon: cool neutral
        for (int i = 0; i < 18; i++) {
            int distance = Math.min(Math.abs(i - first), 18 - Math.abs(i - first));
            if (distance >= 3 && weight[i] > weight[first] * .12f && (second < 0 || weight[i] > weight[second])) second = i;
        }
        int primary = average(sum[first]);
        int secondary;
        if (second >= 0) secondary = average(sum[second]);
        else {
            android.graphics.Color.colorToHSV(primary, hsv);
            hsv[0] = (hsv[0] + 32) % 360; // analogous companion when the icon has one colour
            secondary = android.graphics.Color.HSVToColor(hsv);
        }
        return new int[]{primary, secondary};
    }

    private static int average(long[] rgb) {
        double max = Math.max(1, Math.max(rgb[0], Math.max(rgb[1], rgb[2])));
        // Normalise by the brightest channel: the hue matters, brightness is set by tone().
        return 0xFF000000 | ((int) (rgb[0] * 255 / max) << 16) | ((int) (rgb[1] * 255 / max) << 8) | (int) (rgb[2] * 255 / max);
    }

    void forgetHero(String id) { images.remove(id + ":hero"); }
    void forget(String id) { if (id != null) { images.remove(id + ":tile"); images.remove(id + ":hero"); } }
    void clearImages() { images.evictAll(); bundled.clear(); }

    @Override public void close() { closed = true; worker.shutdownNow(); main.removeCallbacksAndMessages(null); images.evictAll(); }
}

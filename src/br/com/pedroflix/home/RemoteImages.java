package br.com.pedroflix.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads the poster art that apps publish for the home screen. This is the ONLY network use in
 * PedroTv, and it only fetches images: HTTPS only, no cookies, no identifiers, short timeouts,
 * 4 MB cap per image, decoded straight to the size on screen (RGB_565) and kept in a small cache.
 */
final class RemoteImages implements AutoCloseable {
    interface Ready { void ready(Bitmap bitmap); }

    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private volatile boolean closed;

    RemoteImages(Context context) { this.context = context.getApplicationContext(); }

    static boolean allowed(Uri uri) {
        String scheme = uri.getScheme();
        return "https".equalsIgnoreCase(scheme) || "content".equals(scheme) || "android.resource".equals(scheme);
    }

    /** Bitmap of exactly width x height (centre-cropped), on the main thread; null on failure. */
    void load(String source, int width, int height, Ready callback) {
        final String key = source + "@" + width + "x" + height;
        Bitmap cached = cache.get(key);
        if (cached != null) { callback.ready(cached); return; }
        workers.execute(() -> {
            Bitmap result = null;
            try {
                result = fetch(Uri.parse(source), width, height);
                // YouTube only renders maxresdefault for some uploads; hqdefault always exists.
                if (result == null && source.contains("i.ytimg.com/") && source.contains("/maxresdefault."))
                    result = fetch(Uri.parse(source.replace("/maxresdefault.", "/hqdefault.")), width, height);
            }
            catch (IOException | RuntimeException | OutOfMemoryError error) {
                Log.i("PedroTv", "Poster unavailable: " + error.getClass().getSimpleName());
            }
            if (result != null) cache.put(key, result);
            final Bitmap bitmap = result;
            main.post(() -> { if (!closed) callback.ready(bitmap); });
        });
    }

    private Bitmap fetch(Uri uri, int width, int height) throws IOException {
        if (!allowed(uri)) return null;
        byte[] bytes;
        if ("https".equalsIgnoreCase(uri.getScheme())) {
            HttpURLConnection connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
            try {
                connection.setConnectTimeout(4000); connection.setReadTimeout(6000);
                connection.setInstanceFollowRedirects(true); connection.setUseCaches(true);
                connection.setRequestProperty("User-Agent", "PedroTv");
                if (connection.getResponseCode() != 200) return null;
                // Redirects must stay on HTTPS.
                if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) return null;
                try (InputStream input = connection.getInputStream()) { bytes = read(input); }
            } finally { connection.disconnect(); }
        } else {
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                if (input == null) return null;
                bytes = read(input);
            }
        }
        return decode(bytes, width, height);
    }

    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        byte[] buffer = new byte[16 * 1024]; int n;
        while ((n = input.read(buffer)) != -1) {
            if (out.size() + n > MAX_BYTES) throw new IOException("Image too large");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static Bitmap decode(byte[] bytes, int width, int height) {
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        options.inSampleSize = 1;
        while (bounds.outWidth / (options.inSampleSize * 2) >= width && bounds.outHeight / (options.inSampleSize * 2) >= height)
            options.inSampleSize *= 2;
        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (decoded == null) return null;
        // Trim baked-in letterbox bars (4:3 thumbnails of 16:9 videos, scope films), then
        // centre-crop the picture itself into the exact target.
        int barTop = bar(decoded, true), barBottom = bar(decoded, false);
        int contentHeight = decoded.getHeight() - barTop - barBottom;
        if (contentHeight < decoded.getHeight() * .4f) { barTop = 0; barBottom = 0; contentHeight = decoded.getHeight(); }
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565);
        float scale = Math.max(width / (float) decoded.getWidth(), height / (float) contentHeight);
        float w = width / scale, h = height / scale;
        float left = (decoded.getWidth() - w) / 2, top = barTop + (contentHeight - h) / 2;
        new Canvas(out).drawBitmap(decoded, new Rect(Math.round(left), Math.round(top), Math.round(left + w), Math.round(top + h)),
                new Rect(0, 0, width, height), new Paint(Paint.FILTER_BITMAP_FLAG));
        decoded.recycle();
        return out;
    }

    /** Height of a near-black band at the top or bottom (rows sampled at 24 points each). */
    private static int bar(Bitmap image, boolean top) {
        int height = image.getHeight(), width = image.getWidth(), limit = height / 3;
        for (int i = 0; i < limit; i++) {
            int y = top ? i : height - 1 - i;
            long sum = 0;
            for (int s = 0; s < 24; s++) {
                int c = image.getPixel(Math.min(width - 1, (int) ((s + .5f) * width / 24f)), y);
                sum += ((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255);
            }
            if (sum / (24 * 10) > 22) return i < height * .02f ? 0 : i; // a few dark rows are just a dark image
        }
        return 0;
    }

    void clear() { cache.evictAll(); }

    @Override public void close() { closed = true; workers.shutdownNow(); main.removeCallbacksAndMessages(null); cache.evictAll(); }
}

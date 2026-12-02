package br.com.pedroflix.home;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;

/** Read-only device checks: bundled art size and icon geometry. No preference mutations. */
public final class ArtworkInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            String[] packages = {"com.netflix.ninja", "br.com.pedroflix.tv", "com.google.android.youtube.tv", "com.globo.globotv", "com.android.vending"};
            for (String id : packages) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inScaled = false; options.inPreferredConfig = Bitmap.Config.RGB_565;
                Bitmap bitmap = BitmapFactory.decodeResource(getTargetContext().getResources(), AppRepository.wallpaperResource(id), options);
                check(bitmap != null, "Wallpaper exists: " + id);
                check(bitmap.getWidth() == 960 && bitmap.getHeight() == 540, "960x540, no density scaling: " + id);
                check(bitmap.getAllocationByteCount() <= 960 * 540 * 2, "About 1 MB decoded: " + id);
                bitmap.recycle();
            }
            check(AppRepository.wallpaperResource("unknown.application") == 0, "Unknown app uses Aurora art");
            check(AppRepository.wallpaperResource("com.google.android.youtube") != 0, "Phone YouTube build gets the YouTube art");
            check(AppRepository.wallpaperResource("com.google.android.youtube.tvmusic") == 0, "YouTube Music is not YouTube");
            MainActivity screen = LauncherInstrumentation.launch(this);
            long until = android.os.SystemClock.uptimeMillis() + 15000;
            while (screen.entries.isEmpty() && android.os.SystemClock.uptimeMillis() < until) { android.os.SystemClock.sleep(100); waitForIdleSync(); }
            android.os.SystemClock.sleep(1500); waitForIdleSync();
            final Throwable[] failure = {null};
            runOnMainSync(() -> { try {
                View focus = screen.getCurrentFocus(); check(focus instanceof AppTile, "An icon receives initial focus");
                AppTile tile = (AppTile) focus;
                check(Math.abs(tile.getWidth() / (float) tile.getHeight() - 308f / 185) < .03f, "tvOS icon proportions (5:3)");
                check(tile.getScaleX() > 1.05f, "Focused icon is lifted");
            } catch (Throwable error) { failure[0] = error; } });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            result.putString("stream", "PASS: " + checks + " artwork assertions\n"); finish(-1, result);
        } catch (Throwable error) { result.putString("stream", "FAIL: " + android.util.Log.getStackTraceString(error)); finish(0, result); }
    }
}

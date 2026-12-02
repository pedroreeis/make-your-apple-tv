package br.com.pedroflix.home;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Top Shelf content published by the apps themselves, through the official Android TV home
 * screen contract (TvContract preview channels and the "Watch Next" row) — the same data the
 * stock Google TV / Android TV home shows: YouTube recommendations, Netflix "continue watching",
 * Globoplay highlights… No scraping, no account, no API keys.
 *
 * Reading other apps' rows needs READ_EPG_DATA (a runtime permission the user grants once). The
 * provider then exposes rows whose "searchable" flag is set, which is the default for programs.
 */
final class AppContent implements AutoCloseable {
    static final String READ_EPG = "com.android.providers.tv.permission.READ_EPG_DATA";
    private static final Uri PREVIEW = Uri.parse("content://android.media.tv/preview_program");
    private static final Uri CHANNELS = Uri.parse("content://android.media.tv/channel");
    private static final Uri WATCH_NEXT = Uri.parse("content://android.media.tv/watch_next_program");
    private static final long FRESH_MS = 90_000;
    private static final int PER_APP = 12;

    enum State { READY, NEEDS_PERMISSION, UNAVAILABLE, OFF }

    static final class Program {
        final String app, title, detail, poster;
        final String intentUri;
        final float aspect, progress;
        Program(String app, String title, String detail, String poster, String intentUri, float aspect, float progress) {
            this.app = app; this.title = title; this.detail = detail; this.poster = poster;
            this.intentUri = intentUri; this.aspect = aspect; this.progress = progress;
        }
    }

    static final class Shelf {
        final String label;
        final List<Program> programs;
        Shelf(String label, List<Program> programs) { this.label = label; this.programs = programs; }
    }

    interface Ready { void ready(State state); }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile Map<String, Shelf> shelves = Collections.emptyMap();
    private volatile State state = State.UNAVAILABLE;
    private long loadedAt;
    private boolean loading;
    private volatile boolean closed;

    AppContent(Context context) { this.context = context.getApplicationContext(); }

    State state() { return state; }
    Shelf shelf(String app) { return shelves.get(app); }

    /** True when the TV ships the provider but the user has not granted access yet. */
    boolean needsPermission() {
        if (Build.VERSION.SDK_INT < 26) return false;
        try { context.getPackageManager().getPermissionInfo(READ_EPG, 0); }
        catch (android.content.pm.PackageManager.NameNotFoundException absent) { return false; }
        return context.checkSelfPermission(READ_EPG) != android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    void forceRefresh() { loadedAt = 0; }

    /** Reloads in the background when stale; the callback runs on the main thread. */
    void refresh(boolean enabled, Ready callback) {
        if (!enabled) { shelves = Collections.emptyMap(); state = State.OFF; callback.ready(state); return; }
        if (loading || SystemClock.elapsedRealtime() - loadedAt < FRESH_MS && loadedAt != 0) { callback.ready(state); return; }
        loading = true;
        worker.execute(() -> {
            Map<String, Shelf> result = new HashMap<>();
            State outcome = load(result);
            main.post(() -> {
                loading = false;
                if (closed) return;
                shelves = result; state = outcome; loadedAt = SystemClock.elapsedRealtime();
                callback.ready(outcome);
            });
        });
    }

    private State load(Map<String, Shelf> out) {
        if (Build.VERSION.SDK_INT < 26) return State.UNAVAILABLE;
        ContentResolver resolver = context.getContentResolver();
        try {
            Map<Long, String[]> channels = new HashMap<>(); // id -> {package, name, browsable}
            try (Cursor c = resolver.query(CHANNELS, new String[]{"_id", "package_name", "display_name", "browsable", "type"}, null, null, null)) {
                while (c != null && c.moveToNext())
                    if ("TYPE_PREVIEW".equals(c.getString(4)))
                        channels.put(c.getLong(0), new String[]{c.getString(1), c.getString(2), String.valueOf(c.getInt(3))});
            } catch (IllegalArgumentException noChannels) { Log.i("PedroTv", "No preview channel table"); }

            Map<String, List<Program>> continuing = new HashMap<>();
            try (Cursor c = resolver.query(WATCH_NEXT, new String[]{"package_name", "title", "episode_title", "poster_art_uri",
                    "thumbnail_uri", "intent_uri", "poster_art_aspect_ratio", "last_playback_position_millis", "duration_millis",
                    "last_engagement_time_utc_millis"}, null, null, "last_engagement_time_utc_millis DESC")) {
                int rows = 0;
                while (c != null && c.moveToNext() && rows++ < 300) {
                    long position = c.getLong(7), duration = c.getLong(8);
                    Program program = program(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4),
                            c.getString(5), c.getInt(6), duration > 0 ? Math.min(1f, position / (float) duration) : 0f);
                    if (program != null) add(continuing, program);
                }
            }

            Map<String, List<Program>> featured = new HashMap<>();
            Map<String, String> labels = new HashMap<>();
            try (Cursor c = resolver.query(PREVIEW, new String[]{"package_name", "title", "episode_title", "poster_art_uri",
                    "thumbnail_uri", "intent_uri", "poster_art_aspect_ratio", "channel_id", "browsable", "weight"},
                    null, null, "weight DESC")) {
                int rows = 0;
                while (c != null && c.moveToNext() && rows++ < 600) {
                    if (c.getInt(8) == 0) continue; // the app hid it
                    String[] channel = channels.get(c.getLong(7));
                    if (channel != null && "0".equals(channel[2])) continue; // channel not shown on home
                    Program program = program(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4),
                            c.getString(5), c.getInt(6), 0f);
                    if (program == null) continue;
                    add(featured, program);
                    if (channel != null && channel[1] != null && !labels.containsKey(program.app)) labels.put(program.app, channel[1]);
                }
            }

            java.util.Set<String> apps = new java.util.HashSet<>(continuing.keySet());
            apps.addAll(featured.keySet());
            for (String app : apps) {
                List<Program> list = new ArrayList<>();
                List<Program> next = continuing.get(app), more = featured.get(app);
                if (next != null) list.addAll(next.subList(0, Math.min(next.size(), 4)));
                if (more != null) for (Program p : more) if (list.size() < PER_APP) list.add(p);
                // The channel's own name when there is one; "continue watching" items carry a progress bar.
                String label = labels.containsKey(app) ? labels.get(app) :
                        next != null && !next.isEmpty() ? "Continuar assistindo" : "Destaques";
                out.put(app, new Shelf(label, list));
            }
            return State.READY;
        } catch (SecurityException denied) {
            return needsPermission() ? State.NEEDS_PERMISSION : State.UNAVAILABLE;
        } catch (RuntimeException unavailable) {
            // No TV provider on this device (phones, some firmwares) or a malformed row.
            Log.i("PedroTv", "App content unavailable: " + unavailable.getClass().getSimpleName());
            return State.UNAVAILABLE;
        }
    }

    private static void add(Map<String, List<Program>> map, Program program) {
        List<Program> list = map.get(program.app);
        if (list == null) { list = new ArrayList<>(); map.put(program.app, list); }
        if (list.size() < PER_APP) list.add(program);
    }

    private static Program program(String app, String title, String episode, String poster, String thumbnail,
                                   String intent, int aspect, float progress) {
        if (!LauncherPolicy.validId(app) || title == null || title.trim().isEmpty() || intent == null) return null;
        String art = poster != null ? poster : thumbnail;
        if (art == null || !RemoteImages.allowed(Uri.parse(art))) return null;
        // TvContract aspect constants: 0=16:9, 1=3:2, 2=4:3, 3=1:1, 4=2:3, 5=1:1.
        float ratio = aspect == 4 ? 2 / 3f : aspect == 3 || aspect == 5 ? 1f : aspect == 2 ? 4 / 3f : aspect == 1 ? 1.5f : 16 / 9f;
        return new Program(app, title.trim(), episode == null ? "" : episode.trim(), art, intent, ratio, progress);
    }

    /**
     * The program's deep link, constrained to the app that published it: no selector, no URI
     * grants, no other package. A malformed or foreign intent falls back to opening the app.
     */
    static Intent intent(Context context, Program program) {
        Intent intent = null;
        try {
            intent = Intent.parseUri(program.intentUri, Intent.URI_INTENT_SCHEME);
            intent.setSelector(null);
            intent.setFlags(intent.getFlags() & ~(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
            if (intent.getComponent() != null && !program.app.equals(intent.getComponent().getPackageName())) intent = null;
            else if (intent != null) intent.setPackage(program.app);
        } catch (java.net.URISyntaxException | RuntimeException invalid) { intent = null; }
        if (intent == null) intent = Actions.intent(context, "app:" + program.app);
        return intent == null ? null : intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override public void close() { closed = true; worker.shutdownNow(); main.removeCallbacksAndMessages(null); }
}

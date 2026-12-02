package br.com.pedroflix.home;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import java.util.HashMap;
import java.util.Map;

/**
 * TEST ONLY — stands in for the system TvProvider on emulators that lack it (phone images).
 * Publishes rows exactly as the YouTube app would publish them for a TV home screen: one preview
 * channel, its programs and one "Watch Next" entry. Never install the test APK on a real TV:
 * a real TV already owns this authority.
 */
public final class FakeTvProvider extends ContentProvider {
    private static final String APP = "com.google.android.youtube";
    private static final String[][] VIDEOS = {
            {"aqz-KE-bpKQ", "Big Buck Bunny", "Blender Foundation · 4K 60 fps"},
            {"eRsGyueVLvQ", "Sintel", "Blender Foundation · curta de animação"},
            {"R6MlUcmOul8", "Tears of Steel", "Blender Foundation · ficção científica"},
            {"WhWc3b3KhnY", "Spring", "Blender Foundation · Blender Animation Studio"},
            {"aqz-KE-bpKQ", "Big Buck Bunny — de novo", "Recomendado para você"},
            {"eRsGyueVLvQ", "Sintel — making of", "Recomendado para você"},
    };

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String table = uri.getPathSegments().isEmpty() ? "" : uri.getPathSegments().get(0);
        if (projection == null) projection = new String[]{"_id", "package_name", "title", "display_name", "poster_art_uri", "intent_uri"};
        MatrixCursor cursor = new MatrixCursor(projection);
        switch (table) {
            case "channel":
                row(cursor, projection, map("_id", 1L, "package_name", APP, "display_name", "Recomendados", "browsable", 1, "type", "TYPE_PREVIEW"));
                break;
            case "preview_program":
                for (int i = 0; i < VIDEOS.length; i++) row(cursor, projection, program(VIDEOS[i], 1L, 100 - i, 0, 0));
                break;
            case "watch_next_program":
                row(cursor, projection, program(VIDEOS[1], 0L, 0, 2_000_000, 888_000));
                break;
            default:
        }
        return cursor;
    }

    private static Map<String, Object> program(String[] video, long channel, int weight, long duration, long position) {
        return map("package_name", APP, "title", video[1], "episode_title", video[2],
                "poster_art_uri", "https://i.ytimg.com/vi/" + video[0] + "/maxresdefault.jpg", "thumbnail_uri", null,
                "intent_uri", "intent://www.youtube.com/watch?v=" + video[0] +
                        "#Intent;scheme=https;action=android.intent.action.VIEW;package=" + APP + ";end",
                "poster_art_aspect_ratio", 0, "channel_id", channel, "browsable", 1, "weight", weight,
                "duration_millis", duration, "last_playback_position_millis", position,
                "last_engagement_time_utc_millis", System.currentTimeMillis());
    }

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> values = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) values.put((String) pairs[i], pairs[i + 1]);
        return values;
    }

    private static void row(MatrixCursor cursor, String[] projection, Map<String, Object> values) {
        Object[] row = new Object[projection.length];
        for (int i = 0; i < projection.length; i++) row[i] = values.get(projection[i]);
        cursor.addRow(row);
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}

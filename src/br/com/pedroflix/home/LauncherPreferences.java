package br.com.pedroflix.home;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Only owner of launcher preferences. Shared by the Activity and the key service (same process,
 * same SharedPreferences instance). Versioned backups exclude URIs and privileged state.
 */
final class LauncherPreferences {
    static final List<String> BACKDROPS = Arrays.asList("graphite", "ocean", "dusk", "night");
    private static final String[] FLAGS = {"reduceMotion", "reduceTransparency", "contextArt", "appContent"};
    private final SharedPreferences values;
    private KeyMap keys;
    private String keysSource;

    LauncherPreferences(Context context) {
        values = context.getSharedPreferences("pedro_home_config", 0);
        // 2.0 had an "opaque dock" switch; its successor is the Apple "Reduce Transparency" setting.
        if (values.contains("opaqueDock")) {
            values.edit().putBoolean("reduceTransparency", values.getBoolean("opaqueDock", false))
                    .remove("opaqueDock").remove("dynamicBackground").remove("reverseSort").apply();
        }
    }

    /** Home order. Older versions stored only the dock favourites here: they become the prefix. */
    List<String> order() {
        String saved = values.getString("apps", null);
        return saved == null ? new ArrayList<>(Arrays.asList(Apps.LIST)) :
                LauncherPolicy.unique(Arrays.asList(saved.split("[,\\s]+")));
    }
    void order(List<String> ids) { values.edit().putString("apps", android.text.TextUtils.join(",", LauncherPolicy.unique(ids))).apply(); }
    void resetOrder() { values.edit().remove("apps").apply(); }

    Set<String> hidden() { return new HashSet<>(values.getStringSet("hidden", new HashSet<>())); }
    void hide(String id, boolean hide) {
        if (LauncherPolicy.STORE.equals(id) || LauncherPolicy.CONTROL.equals(id)) return;
        Set<String> hidden = hidden();
        if (hide) hidden.add(id); else hidden.remove(id);
        values.edit().putStringSet("hidden", hidden).apply();
    }

    KeyMap keyMap() {
        String text = values.getString("keys", null);
        if (keys == null || !String.valueOf(text).equals(keysSource)) { keys = KeyMap.parse(text); keysSource = String.valueOf(text); }
        return keys;
    }
    void keyMap(KeyMap map) { values.edit().putString("keys", map.serialize()).apply(); }

    boolean flag(String name, boolean fallback) { return values.getBoolean(name, fallback); }
    void setFlag(String name, boolean value) { values.edit().putBoolean(name, value).apply(); }
    String text(String name, String fallback) { return values.getString(name, fallback); }
    void setText(String name, String value) { values.edit().putString(name, value).apply(); }
    String backdrop() { String name = text("wallpaper", "graphite"); return name.equals("local") || BACKDROPS.contains(name) ? name : "graphite"; }

    String backup() throws JSONException {
        String backdrop = backdrop().equals("local") ? "graphite" : backdrop();
        JSONObject result = new JSONObject().put("format", "pedrotv.preferences").put("version", 2)
                .put("favorites", new JSONArray(order())).put("hidden", new JSONArray(hidden()))
                .put("wallpaper", backdrop).put("keys", keyMap().serialize());
        for (String name : FLAGS) result.put(name, flag(name, defaultOn(name)));
        return result.toString(2);
    }

    void restore(String json) throws JSONException {
        if (json.length() > 65536) throw new JSONException("Backup muito grande");
        JSONObject data = new JSONObject(json);
        int version = data.optInt("version");
        if (!"pedrotv.preferences".equals(data.optString("format")) || (version != 1 && version != 2))
            throw new JSONException("Formato de backup incompatível");
        List<String> order = ids(data.getJSONArray("favorites"));
        List<String> hidden = ids(data.getJSONArray("hidden"));
        hidden.remove(LauncherPolicy.STORE); hidden.remove(LauncherPolicy.CONTROL);
        String backdrop = data.getString("wallpaper");
        if (!BACKDROPS.contains(backdrop)) throw new JSONException("Fundo inválido");
        SharedPreferences.Editor edit = values.edit().putString("apps", android.text.TextUtils.join(",", order))
                .putStringSet("hidden", new HashSet<>(hidden)).putString("wallpaper", backdrop);
        if (version == 2) {
            String keyText = data.getString("keys");
            if (keyText.length() > 16384) throw new JSONException("Mapa de botões inválido");
            edit.putString("keys", KeyMap.parse(keyText).serialize());
            for (String name : FLAGS) edit.putBoolean(name, data.optBoolean(name, defaultOn(name)));
        } else {
            edit.putBoolean("reduceMotion", data.optBoolean("reduceMotion", false))
                    .putBoolean("reduceTransparency", data.optBoolean("opaqueDock", false))
                    .putBoolean("contextArt", data.optBoolean("contextArt", true));
        }
        if (!edit.commit()) throw new JSONException("Não foi possível salvar as preferências");
    }

    private static boolean defaultOn(String flag) { return flag.equals("contextArt") || flag.equals("appContent"); }

    private List<String> ids(JSONArray array) throws JSONException {
        if (array.length() > 500) throw new JSONException("Quantidade de apps inválida");
        List<String> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            String id = array.getString(i);
            if (!LauncherPolicy.validId(id)) throw new JSONException("Identificador inválido");
            result.add(id);
        }
        return LauncherPolicy.unique(result);
    }
}

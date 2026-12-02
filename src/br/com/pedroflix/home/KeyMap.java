package br.com.pedroflix.home;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remote Studio model: which physical button runs which action, for a short press and for a
 * press-and-hold. Pure Java (no Android types) so the rules are unit-tested on the host.
 *
 * A button is identified by its key code, or by its hardware scan code when the firmware sends
 * KEYCODE_UNKNOWN (common for brand keys on TV remotes). Navigation, Back, Home, power and
 * volume can never be captured, so a bad mapping can never lock the user out of the TV.
 */
final class KeyMap {
    static final String CONTROL_CENTER = "pedro:control";
    static final int SETTINGS = 176, NOTIFICATION = 83;

    static final class Binding {
        final String press, hold;
        Binding(String press, String hold) { this.press = clean(press); this.hold = clean(hold); }
        boolean hasHold() { return !hold.isEmpty(); }
    }

    private final Map<String, Binding> bindings = new LinkedHashMap<>();

    /** The gear key opens the Control Center out of the box, as in PedroTv 1.x/2.0. */
    static KeyMap defaults() {
        KeyMap map = new KeyMap();
        map.put(id(SETTINGS, 0), CONTROL_CENTER, "");
        map.put(id(NOTIFICATION, 0), CONTROL_CENTER, "");
        return map;
    }

    static String id(int keyCode, int scanCode) { return keyCode > 0 ? "k" + keyCode : "s" + scanCode; }

    static int keyCode(String id) {
        try { return id.startsWith("k") ? Integer.parseInt(id.substring(1)) : 0; }
        catch (NumberFormatException invalid) { return 0; }
    }

    /** Keys that must always keep their system meaning. Values from android.view.KeyEvent. */
    static boolean mappable(int keyCode, int scanCode) {
        if (keyCode <= 0) return scanCode > 0;
        switch (keyCode) {
            case 3:   // HOME
            case 4:   // BACK
            case 19: case 20: case 21: case 22: case 23: // DPAD + CENTER
            case 24: case 25: case 164: // VOLUME_UP / DOWN / MUTE
            case 26: case 223: case 224: case 177: // POWER, SLEEP, WAKEUP, TV_POWER
            case 66: case 160: // ENTER, NUMPAD_ENTER
            case 111: // ESCAPE
            case 61:  // TAB
                return false;
            default:
                return true;
        }
    }

    Binding get(String id) { return bindings.get(id); }
    Map<String, Binding> all() { return bindings; }

    void put(String id, String press, String hold) {
        if (id == null || !(id.matches("[ks][0-9]{1,6}"))) return;
        if (clean(press).isEmpty() && clean(hold).isEmpty()) bindings.remove(id);
        else bindings.put(id, new Binding(press, hold));
    }

    void remove(String id) { bindings.remove(id); }

    /** One binding per line: id TAB press TAB hold. Action ids never contain tabs or newlines. */
    String serialize() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Binding> entry : bindings.entrySet())
            out.append(entry.getKey()).append('\t').append(entry.getValue().press).append('\t')
                    .append(entry.getValue().hold).append('\n');
        return out.toString();
    }

    static KeyMap parse(String text) {
        if (text == null) return defaults();
        KeyMap map = new KeyMap();
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length && i < 64; i++) {
            String[] fields = lines[i].split("\t", -1);
            if (fields.length >= 2) map.put(fields[0], fields[1], fields.length > 2 ? fields[2] : "");
        }
        return map;
    }

    private static String clean(String action) {
        if (action == null) return "";
        String value = action.trim();
        return value.length() > 300 || value.contains("\t") || value.contains("\n") ? "" : value;
    }
}

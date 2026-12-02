package br.com.pedroflix.home;

import java.util.*;

/** Host-side tests for the pure rules (no Android runtime needed). */
public final class LauncherPolicyTest {
    private static int assertions;
    private static void equal(Object expected, Object actual) {
        assertions++;
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }
    private static void check(boolean condition, String message) { assertions++; if (!condition) throw new AssertionError(message); }

    public static void main(String[] args) {
        policy();
        keyMap();
        System.out.println("PASS: " + assertions + " assertions (ordem do launcher + Estúdio do Controle)");
    }

    private static void policy() {
        String S = LauncherPolicy.STORE;
        List<String> installed = Arrays.asList("a.five", "a.four", "a.one", "a.six", "a.three", "a.two", S);
        Set<String> none = Collections.emptySet();

        equal(Arrays.asList("a.one"), LauncherPolicy.unique(Arrays.asList("bad", "a.one", "a.one", "x/y", null)));
        // Saved order first, then the rest alphabetically; the Store is pulled into the top row.
        List<String> arranged = LauncherPolicy.arrange(Arrays.asList("a.one", "a.two"), installed, none);
        equal(Arrays.asList("a.one", "a.two", "a.five", "a.four", S, "a.six", "a.three"), arranged);
        // Uninstalled ids in the saved order are skipped; hidden apps disappear, the Store never does.
        equal(Arrays.asList("a.two", "a.five", "a.four", "a.six", S, "a.three"),
                LauncherPolicy.arrange(Arrays.asList("gone.app", "a.one", "a.two"), installed, new HashSet<>(Arrays.asList("a.one", S))));
        equal(Collections.emptyList(), LauncherPolicy.arrange(Arrays.asList("a.one"), Collections.<String>emptyList(), none));
        // 2.0 stored only the dock favourites: they become the prefix of the new order.
        equal(Arrays.asList(S, "a.one"), LauncherPolicy.arrange(Arrays.asList(S, "a.one"), Arrays.asList("a.one", S), none));

        // Moves: plain swap, edges refused (list unchanged), Store cannot leave the top row.
        equal(Arrays.asList("a.two", "a.one", "a.five", "a.four", S, "a.six", "a.three"), LauncherPolicy.move(arranged, "a.one", 1));
        equal(arranged, LauncherPolicy.move(arranged, "a.one", -1));
        equal(arranged, LauncherPolicy.move(arranged, "missing.app", 1));
        equal(arranged, LauncherPolicy.move(arranged, S, 1));
        equal(arranged, LauncherPolicy.move(arranged, S, 5));
        // Moving an app up into the top row pushes the last non-Store app down, never the Store.
        List<String> up = LauncherPolicy.move(arranged, "a.six", -5);
        equal("a.six", up.get(0));
        check(up.indexOf(S) < LauncherPolicy.TOP_ROW, "Store left the top row");
        // Into the Store's own slot: the Store stays, so the move is refused.
        equal(arranged, LauncherPolicy.move(arranged, "a.six", -1));

        // Grid geometry: 5 on the top row, then rows of 5.
        equal(0, LauncherPolicy.row(4)); equal(1, LauncherPolicy.row(5)); equal(2, LauncherPolicy.row(10));
        equal(4, LauncherPolicy.column(4)); equal(0, LauncherPolicy.column(5)); equal(2, LauncherPolicy.column(12));
    }

    private static void keyMap() {
        KeyMap defaults = KeyMap.defaults();
        equal(KeyMap.CONTROL_CENTER, defaults.get("k176").press);
        equal(KeyMap.CONTROL_CENTER, defaults.get("k83").press);
        // No saved map means defaults; an empty saved map means "user cleared everything".
        equal(2, KeyMap.parse(null).all().size());
        equal(0, KeyMap.parse("").all().size());

        KeyMap map = new KeyMap();
        map.put("k183", "app:com.netflix.ninja", "app:br.com.pedroflix.tv");
        map.put("s412", "input:com.mediatek.tvinput/.hdmi.HDMIInputService/HW5", "");
        map.put("bad id", "pedro:none", "");
        map.put("k184", "", "");                 // nothing to do: not stored
        map.put("k185", "x\ty", "");             // tab would corrupt the format: rejected
        equal(2, map.all().size());
        KeyMap round = KeyMap.parse(map.serialize());
        equal("app:br.com.pedroflix.tv", round.get("k183").hold);
        check(round.get("k183").hasHold(), "hold lost");
        equal("input:com.mediatek.tvinput/.hdmi.HDMIInputService/HW5", round.get("s412").press);
        check(!round.get("s412").hasHold(), "phantom hold");

        // Identity: key code when present, hardware scan code for KEYCODE_UNKNOWN brand keys.
        equal("k176", KeyMap.id(176, 99)); equal("s99", KeyMap.id(0, 99));
        equal(176, KeyMap.keyCode("k176")); equal(0, KeyMap.keyCode("s99"));

        // Safety: navigation, OK, Back, Home, volume and power can never be captured.
        for (int code : new int[]{3, 4, 19, 20, 21, 22, 23, 24, 25, 26, 66, 164, 177, 223, 224})
            check(!KeyMap.mappable(code, 0), "protected key " + code + " was mappable");
        check(KeyMap.mappable(176, 0) && KeyMap.mappable(183, 0) && KeyMap.mappable(0, 412), "brand keys must be mappable");
        check(!KeyMap.mappable(0, 0), "unknown key without scan code must be ignored");
    }
}

package br.com.pedroflix.home;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure ordering rules shared by persistence, presentation and host-side tests.
 *
 * The home screen is one ordered grid, like tvOS: the first {@link #TOP_ROW} visible items form
 * the top row (the one that drives the Top Shelf). New apps are appended at the end. The Play
 * Store is always kept in the top row because it was an explicit requirement for this TV.
 */
final class LauncherPolicy {
    static final int TOP_ROW = 5;
    static final int COLUMNS = 5;
    static final String STORE = "com.android.vending";
    static final String CONTROL = "br.com.pedroflix.home.control";
    private static final String ID = "[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+";

    static boolean validId(String value) { return value != null && value.matches(ID); }

    static List<String> unique(List<String> values) {
        Set<String> result = new LinkedHashSet<>();
        for (String value : values) if (validId(value) && result.size() < 500) result.add(value);
        return new ArrayList<>(result);
    }

    /**
     * @param order     saved order (may contain uninstalled ids; they are skipped)
     * @param available visible candidates, already sorted alphabetically
     * @param hidden    ids the user hid (the Store can never be hidden)
     */
    static List<String> arrange(List<String> order, List<String> available, Set<String> hidden) {
        List<String> result = new ArrayList<>();
        for (String id : unique(order))
            if (available.contains(id) && (!hidden.contains(id) || id.equals(STORE))) result.add(id);
        for (String id : available)
            if (!result.contains(id) && (!hidden.contains(id) || id.equals(STORE))) result.add(id);
        int store = result.indexOf(STORE);
        if (store >= TOP_ROW) { result.remove(store); result.add(TOP_ROW - 1, STORE); }
        return result;
    }

    private static int destination(List<String> arranged, String id, int delta) {
        int index = arranged.indexOf(id);
        if (index < 0 || delta == 0) return -1;
        int target = Math.max(0, Math.min(arranged.size() - 1, index + delta));
        if (target == index || (id.equals(STORE) && target >= TOP_ROW)) return -1;
        return target;
    }

    /** Returns the new order; an unchanged list means the move was refused (edge or Store rule). */
    static List<String> move(List<String> arranged, String id, int delta) {
        List<String> result = new ArrayList<>(arranged);
        int target = destination(arranged, id, delta);
        if (target < 0) return result;
        result.remove(id);
        result.add(target, id);
        int store = result.indexOf(STORE);
        if (store >= TOP_ROW) { result.remove(store); result.add(TOP_ROW - 1, STORE); }
        return result;
    }

    static int row(int index) { return index < TOP_ROW ? 0 : 1 + (index - TOP_ROW) / COLUMNS; }
    static int column(int index) { return index < TOP_ROW ? index : (index - TOP_ROW) % COLUMNS; }
}

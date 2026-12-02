package br.com.pedroflix.home;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import java.util.List;

/**
 * Run on a disposable emulator: the real Activity, D-pad focus and page scroll, Back-to-top,
 * Control Center, edit (wiggle) mode reorder, Remote Studio learning and mapping, persistence
 * and invalid-backup rejection. Every preference it touches is restored at the end.
 */
public final class LauncherInstrumentation extends Instrumentation {
    private int assertions;
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    private void check(boolean passed, String label) { assertions++; if (!passed) throw new AssertionError(label); }
    private void key(int code) { sendKeyDownUpSync(code); waitForIdleSync(); }
    private void settle() { SystemClock.sleep(1200); waitForIdleSync(); }
    private void onUi(Runnable action) {
        final Throwable[] failure = {null};
        runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure[0] = error; } });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }
    private int focusTop(MainActivity screen) {
        final int[] top = {0};
        onUi(() -> { Rect r = new Rect(); screen.getCurrentFocus().getGlobalVisibleRect(r); top[0] = r.top; });
        return top[0];
    }


    /** The launcher is HOME: the system may already have relaunched it, so don't wait for a new one. */
    static MainActivity launch(Instrumentation instrumentation) {
        instrumentation.getTargetContext().startActivity(new Intent(instrumentation.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        long until = android.os.SystemClock.uptimeMillis() + 20000;
        MainActivity screen = null;
        while (screen == null && android.os.SystemClock.uptimeMillis() < until) {
            instrumentation.waitForIdleSync(); screen = MainActivity.resumedInstance.get();
            if (screen == null) android.os.SystemClock.sleep(200);
        }
        if (screen == null) throw new AssertionError("Launcher did not resume");
        return screen;
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        LauncherPreferences prefs = new LauncherPreferences(getTargetContext());
        String original = null;
        try {
            original = prefs.backup();
            MainActivity screen = launch(this);
            long deadline = SystemClock.uptimeMillis() + 15000;
            while (screen.entries.isEmpty() && SystemClock.uptimeMillis() < deadline) { SystemClock.sleep(100); waitForIdleSync(); }
            check(!screen.entries.isEmpty(), "Catalog discovered");
            while (!screen.hasWindowFocus() && SystemClock.uptimeMillis() < deadline) { SystemClock.sleep(100); waitForIdleSync(); }
            check(screen.hasWindowFocus(), "Launcher window receives input; no system dialog on top");
            onUi(() -> check(screen.getCurrentFocus() instanceof AppTile, "Initial focus on an app icon"));
            settle();

            // Down scrolls the page over the Top Shelf; Back brings focus and page to the top.
            int topRow = focusTop(screen);
            key(KeyEvent.KEYCODE_DPAD_DOWN); settle();
            int below = focusTop(screen);
            check(below < topRow, "Second row is scrolled up into view (" + below + " < " + topRow + ")");
            key(KeyEvent.KEYCODE_BACK); settle();
            check(Math.abs(focusTop(screen) - topRow) < 30, "Back returns to the top row");

            // Menu on an icon opens its options; Back closes the sheet.
            key(KeyEvent.KEYCODE_MENU);
            onUi(() -> check(screen.controls.visible(), "Menu opens the app options"));
            key(KeyEvent.KEYCODE_BACK); settle();
            onUi(() -> check(!screen.controls.visible(), "Back closes the sheet"));

            // Control Center through the action registry (what the gear key runs).
            onUi(() -> screen.run(KeyMap.CONTROL_CENTER)); settle();
            onUi(() -> check(screen.controls.visible(), "Control Center opens"));
            key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_CENTER); settle();
            onUi(() -> check(screen.controls.visible(), "Sub-page pushes inside the same window"));
            key(KeyEvent.KEYCODE_BACK); settle();
            onUi(() -> check(screen.controls.visible(), "Back pops one page, panel stays"));
            key(KeyEvent.KEYCODE_BACK); settle();
            onUi(() -> check(!screen.controls.visible(), "Back at the root closes the panel"));

            // Top Shelf content (FakeTvProvider publishes rows exactly as the YouTube app would).
            final View[] youtube = {null};
            onUi(() -> {
                java.util.ArrayList<View> found = new java.util.ArrayList<>();
                screen.getWindow().getDecorView().findViewsWithText(found, "YouTube", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                for (View v : found) if (v instanceof AppTile && screen.arranged().indexOf("com.google.android.youtube") < LauncherPolicy.TOP_ROW) youtube[0] = v;
                if (youtube[0] != null) youtube[0].requestFocus();
            });
            if (youtube[0] != null) {
                SystemClock.sleep(3000); waitForIdleSync();
                key(KeyEvent.KEYCODE_DPAD_UP); settle();
                onUi(() -> {
                    View card = screen.getCurrentFocus();
                    check(card instanceof AppTile && card != youtube[0], "Up from YouTube enters its Top Shelf");
                    CharSequence title = card.getContentDescription();
                    check(title != null && title.toString().matches(".*(Sintel|Bunny|Tears of Steel|Spring).*"), "Shelf card is one of the app's published programs: " + title);
                });
                key(KeyEvent.KEYCODE_DPAD_DOWN); settle();
                onUi(() -> check(screen.getCurrentFocus() == youtube[0], "Down from the shelf returns to the app icon"));
            }

            // Edit mode: start moving the focused icon, move it right, finish with OK.
            final String[] moved = {null};
            final List<String>[] before = new List[1];
            onUi(() -> {
                before[0] = screen.arranged();
                View focus = screen.getCurrentFocus();
                AppRepository.Entry entry = screen.entry(before[0].get(0));
                moved[0] = entry.id;
                screen.startMoveFromMenu(entry);
            });
            settle();
            key(KeyEvent.KEYCODE_DPAD_RIGHT); settle();
            key(KeyEvent.KEYCODE_DPAD_CENTER); settle();
            onUi(() -> {
                List<String> after = screen.arranged();
                boolean store = moved[0].equals(LauncherPolicy.STORE);
                check(store || after.indexOf(moved[0]) == 1, "Wiggle mode moved the icon one slot right");
                check(after.indexOf(LauncherPolicy.STORE) < LauncherPolicy.TOP_ROW, "Store stays in the top row");
            });

            // Remote Studio: learning captures the next mappable key; a mapping runs its action.
            final int[] learned = {-1};
            onUi(() -> KeyRouter.learner = (code, scan) -> learned[0] = code);
            key(KeyEvent.KEYCODE_PROG_RED);
            check(learned[0] == KeyEvent.KEYCODE_PROG_RED, "Learning captured the red key");
            onUi(() -> KeyRouter.learner = (code, scan) -> learned[0] = -2);
            key(KeyEvent.KEYCODE_DPAD_LEFT);
            check(learned[0] == KeyEvent.KEYCODE_PROG_RED, "Navigation keys can never be captured");
            onUi(() -> KeyRouter.learner = null);
            KeyMap map = prefs.keyMap(); map.put("k" + KeyEvent.KEYCODE_PROG_YELLOW, KeyMap.CONTROL_CENTER, ""); prefs.keyMap(map);
            key(KeyEvent.KEYCODE_PROG_YELLOW); settle();
            onUi(() -> check(screen.controls.visible(), "Mapped yellow key opens the Control Center"));
            key(KeyEvent.KEYCODE_BACK); settle();

            // Preferences: survive a new owner, reject invalid backups without mutation, round trip.
            prefs.setFlag("reduceMotion", true);
            check(new LauncherPreferences(getTargetContext()).flag("reduceMotion", false), "Preferences survive new owner");
            String state = prefs.backup(); boolean rejected = false;
            try { prefs.restore("{\"format\":\"wrong\",\"version\":2}"); } catch (org.json.JSONException expected) { rejected = true; }
            check(rejected, "Invalid backup rejected"); check(state.equals(prefs.backup()), "Invalid backup does not mutate state");
            prefs.restore(original); check(original.equals(prefs.backup()), "Backup round trip (v2, with keys)");

            result.putString("stream", "PASS: " + assertions + " instrumented assertions\n"); finish(-1, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL after " + assertions + ": " + error + "\n" + android.util.Log.getStackTraceString(error)); finish(0, result);
        } finally {
            try { if (original != null) prefs.restore(original); } catch (org.json.JSONException ignored) { }
        }
    }
}

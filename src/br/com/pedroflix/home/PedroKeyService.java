package br.com.pedroflix.home;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Remote Studio key bridge. TV firmwares route brand keys (gear, Netflix, YouTube, colour keys…)
 * before any app sees them; an accessibility key filter is the only non-root place that runs
 * earlier. It consumes ONLY buttons the user mapped in the Remote Studio (plus the gear key by
 * default). Every other key passes through untouched. It never reads window content: the
 * config limits accessibility events to this package and canRetrieveWindowContent is false.
 */
public final class PedroKeyService extends AccessibilityService {
    private final KeyRouter router = new KeyRouter();
    private LauncherPreferences prefs;

    @Override protected void onServiceConnected() { prefs = new LauncherPreferences(this); }

    @Override protected boolean onKeyEvent(KeyEvent event) {
        if (prefs == null) prefs = new LauncherPreferences(this);
        return router.handle(event, prefs.keyMap(), action -> {
            if (!Actions.run(this, action) && action.startsWith("app:"))
                Actions.run(this, KeyMap.CONTROL_CENTER); // app was uninstalled: open the Studio host
        });
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // Deliberately empty: PedroTv does not inspect other apps or UI content.
    }

    @Override public void onInterrupt() { router.cancel(); }

    @Override public boolean onUnbind(Intent intent) { router.cancel(); return super.onUnbind(intent); }
}

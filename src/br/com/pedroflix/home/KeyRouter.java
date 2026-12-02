package br.com.pedroflix.home;

import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

/**
 * Press / press-and-hold routing for mapped remote buttons, shared by the accessibility key
 * bridge (works over any app) and the launcher itself (works without the bridge, at home).
 *
 * The hold action fires while the button is still down, as soon as the hold is recognised —
 * feedback comes from the press, not from the release.
 */
final class KeyRouter {
    interface Runner { void run(String action); }
    interface Learner { void learned(int keyCode, int scanCode); }

    static final long HOLD_MS = 520;
    /** Set while the Remote Studio is waiting for a button. Main thread only. */
    static Learner learner;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String downId;
    private boolean holdFired;
    private Runnable holdTask;

    /** @return true when the event was consumed. */
    boolean handle(KeyEvent event, KeyMap map, Runner runner) {
        int code = event.getKeyCode(), scan = event.getScanCode();
        if (!KeyMap.mappable(code, scan)) return false;
        if (learner != null) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                Learner target = learner; learner = null; target.learned(code, scan);
            }
            return true;
        }
        String id = KeyMap.id(code, scan);
        KeyMap.Binding binding = map.get(id);
        if (binding == null) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                cancel(); downId = id; holdFired = false;
                if (binding.hasHold()) {
                    holdTask = () -> { holdFired = true; runner.run(binding.hold); };
                    handler.postDelayed(holdTask, HOLD_MS);
                }
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean sawDown = id.equals(downId);
            cancel();
            if ((!sawDown || !holdFired) && !event.isCanceled() && !binding.press.isEmpty()) runner.run(binding.press);
            downId = null;
        }
        return true;
    }

    void cancel() { if (holdTask != null) handler.removeCallbacks(holdTask); holdTask = null; }
}

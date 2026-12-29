package my.simple.music;

import android.app.Activity;
import android.view.MotionEvent;
import java.util.function.Predicate;

/** A quick sideways swipe anywhere on the screen. A list scrolled up or down is not affected. */
final class Swipe {
    private final Activity screen;
    /** Gets true for a swipe to the right. It returns false if it has nothing to do. */
    private final Predicate<Boolean> swiped;
    private float x, y;
    private boolean done, off;

    Swipe(Activity screen, Predicate<Boolean> swiped) { this.screen = screen; this.swiped = swiped; }

    /** True when the rest of this touch belongs to the swipe. */
    boolean take(MotionEvent e, Predicate<MotionEvent> normal) {
        float dp = screen.getResources().getDisplayMetrics().density;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            y = e.getY();
            done = off = false;
            return false;
        }
        if (done) return true;
        if (off || e.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        float dx = e.getX() - x, dy = e.getY() - y;
        if (Math.abs(dy) > 24 * dp && Math.abs(dy) > Math.abs(dx)) off = true; // it is a scroll
        else if (Math.abs(dx) > 70 * dp && Math.abs(dx) > 2 * Math.abs(dy) && swiped.test(dx > 0)) {
            done = true;
            MotionEvent stop = MotionEvent.obtain(e);
            stop.setAction(MotionEvent.ACTION_CANCEL); // so nothing under the finger gets a tap
            normal.test(stop);
            stop.recycle();
            return true;
        }
        return false;
    }
}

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
    private final android.graphics.Rect area = new android.graphics.Rect();
    private boolean done, off;
    /** A sideways drag on this view is its own, such as the time bar. */
    android.view.View keep;

    Swipe(Activity screen, Predicate<Boolean> swiped) { this.screen = screen; this.swiped = swiped; }

    /** True when the rest of this touch belongs to the swipe. */
    boolean take(MotionEvent e, Predicate<MotionEvent> normal) {
        float dp = screen.getResources().getDisplayMetrics().density;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            y = e.getY();
            done = false;
            off = keep != null && keep.isShown() && keep.getGlobalVisibleRect(area)
                    && area.contains((int) e.getX(), (int) e.getY());
            return false;
        }
        if (done) return true;
        if (off || e.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        float dx = e.getX() - x, dy = e.getY() - y;
        if (Math.abs(dy) > 32 * dp && Math.abs(dy) > 1.5f * Math.abs(dx)) off = true; // it is a scroll
        // A thumb moves in a curve, so the swipe may slant a good deal.
        else if (Math.abs(dx) > 48 * dp && Math.abs(dx) > 1.2f * Math.abs(dy) && swiped.test(dx > 0)) {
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

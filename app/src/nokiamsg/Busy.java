package nokiamsg;

import javax.microedition.lcdui.Graphics;

/**
 * The thin bar at the top of the screen. It runs once from the left to the right
 * edge, however many requests the work takes, and only then disappears.
 */
final class Busy {
    static final int HEIGHT = 4;
    private static final int FULL = 1000;
    private static final int ALMOST = 930;   // as far as it goes without being finished
    private static final int QUIET = 2;      // ticks to wait for a following request

    private static int running;
    private static int quiet;
    private static int shown = -1;           // 0 to FULL, or -1 when there is no bar
    private static int transferred;          // part of a large transfer, 0 to ALMOST

    private Busy() {
    }

    static synchronized void begin() {
        running++;
        quiet = 0;
        if (shown < 0 || shown == FULL) {
            shown = 30;
            transferred = 0;
        }
    }

    static synchronized void end() {
        running--;
        transferred = 0;
    }

    static synchronized void transfer(int now, int all) {
        transferred = all > 16384 ? (int) ((long) ALMOST * now / all) : 0;
    }

    /** Moves the bar and returns false when it is gone. */
    static synchronized boolean tick() {
        if (shown == FULL) {
            shown = -1;                      // it was seen at the right edge
            return false;
        }
        if (running == 0 && ++quiet > QUIET) {
            shown = FULL;
        } else {
            // Large transfers show how far they are, all else slows down towards the end.
            shown = Math.max(shown, transferred > 0 ? transferred : shown + (ALMOST - shown) / 8);
        }
        return true;
    }

    /** Draws the bar if only its place has to be painted, and then returns true. */
    static synchronized boolean paint(Graphics g, int w) {
        if (shown < 0 || g.getClipY() + g.getClipHeight() > HEIGHT) {
            return false;
        }
        draw(g, w);
        return true;
    }

    /** Call at the end of paint(), so that the bar is on top. */
    static synchronized void draw(Graphics g, int w) {
        if (shown < 0) {
            return;
        }
        int x = w * shown / FULL;
        g.setColor(Prefs.colour(Prefs.ACCENT));
        g.fillRect(0, 0, x, HEIGHT);
        g.setColor(Prefs.colour(Prefs.LINE));
        g.fillRect(x, 0, w - x, HEIGHT);
    }
}

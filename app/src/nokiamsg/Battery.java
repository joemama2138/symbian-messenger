package nokiamsg;

import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * The battery level, for the top bar. Nokia documents the property from S60 3rd
 * Edition FP2 on. A phone that doesn't have it gets no indicator, not a wrong one.
 */
final class Battery {
    private static final int WIDTH = 7;
    private static final int LOW = 15;
    private static int level = -1;           // percent, -1 if the phone doesn't tell

    private static Font measured;            // the font of the clock that the next two are for
    private static int digitTop;             // first row of a digit in a line of text
    private static int digitHeight;

    private Battery() {
    }

    /** Asks the phone again. Not for the UI thread, it may take a moment. */
    static void read() {
        int now = -1;
        try {
            String s = System.getProperty("com.nokia.mid.batterylevel");
            if (s != null) {
                s = s.trim();
                now = Integer.parseInt(s.endsWith("%") ? s.substring(0, s.length() - 1).trim() : s);
            }
        } catch (RuntimeException e) {
            // not a number, or not allowed
        }
        level = now < 0 || now > 100 ? -1 : now;
    }

    static int level() {
        return level;
    }

    static String describe() {
        return level < 0 ? "not given by this phone" : level + "%";
    }

    /** Room for the indicator with the gap behind it, or 0 without one. */
    static int width() {
        return level < 0 ? 0 : WIDTH + 4;
    }

    /** Finds the height of the digits by drawing one, because fonts don't tell it. */
    private static void measure(Font f) {
        int w = f.charWidth('0');
        int h = f.getHeight();
        Image i = Image.createImage(w, h);   // white
        Graphics g = i.getGraphics();
        g.setFont(f);
        g.drawChar('0', 0, 0, Graphics.TOP | Graphics.LEFT);
        int[] rgb = new int[w * h];
        i.getRGB(rgb, 0, w, 0, 0, w, h);
        int first = -1;
        int last = 0;
        for (int k = 0; k < rgb.length; k++) {
            if ((rgb[k] >> 8 & 0xFF) < 0x80) {   // the green part is dark enough
                first = first < 0 ? k / w : first;
                last = k / w;
            }
        }
        digitTop = Math.max(0, first);
        digitHeight = Math.max(8, last + 1 - digitTop);
        measured = f;
    }

    /** Draws an upright battery as tall as the digits next to it, with a thin outline. */
    static void draw(Graphics g, Font clock, int x, int textY) {
        int now = level;
        if (now < 0) {
            return;
        }
        if (measured != clock) {
            measure(clock);
        }
        int y = textY + digitTop;
        int height = digitHeight;
        g.setColor(0xFFFFFF);
        g.fillRect(x + 2, y, WIDTH - 4, 1);  // the contact on top
        g.drawRect(x, y + 1, WIDTH - 1, height - 2);
        int inside = height - 5;             // one pixel stays free around the level
        int full = Math.max(1, (inside * now + 50) / 100);
        g.setColor(now <= LOW ? 0xFF6060 : 0xFFFFFF);
        g.fillRect(x + 2, y + 3 + inside - full, WIDTH - 4, full);
    }
}

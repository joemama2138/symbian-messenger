package nokiamsg;

import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/** Small pictures for reactions, because the phone's font has no emoji. */
final class Emoji {
    static final int PICK = 18;              // the first ones are offered for reacting
    static final int SMALL = 16;
    static final int LARGE = 24;
    // Code points as the gateway writes them, in the order of the pictures in res/emoji*.png.
    private static final String CODES =
            "2764 1f606 1f62e 1f622 1f620 1f44d 1f602 1f618 1f60d 1f525 1f389 1f64f 1f44f 1f923 "
            + "1f970 1f914 1f44e 1f4af 1f600 1f601 1f603 1f604 1f605 1f609 1f60a 1f60b 1f60e 1f62d "
            + "1f631 1f633 1f644 1f611 1f610 1f612 1f621 1f92f 1f973 1f97a 1f92e 1f480 1f4a9 1f494 "
            + "1f495 1f496 1f499 1f49a 1f49b 1f49c 1f5a4 1f90d 1f9e1 1f440 1f4aa 1f44c 1f44b 1f91d "
            + "1f937 1f926 2705 274c 2b50 2753 2757 1f339 1f37b 1f382 1f680 2639 263a 1f642 "
            + "1f643 1f608 1f60f 1f62c 1f634 1f972 1f607 1f61c 1f61e 1f624 1f630 1f917 1f921 1f447 "
            + "1f446 1f91e 270c 2600";
    private static final Vector LIST = new Vector();
    private static Image small;
    private static Image large;

    private Emoji() {
    }

    static void load() {
        int from = 0;
        while (from < CODES.length()) {
            int to = CODES.indexOf(' ', from);
            to = to < 0 ? CODES.length() : to;
            LIST.addElement(CODES.substring(from, to));
            from = to + 1;
        }
        try {
            small = Image.createImage("/emoji16.png");
            large = Image.createImage("/emoji24.png");
        } catch (Throwable t) {
            // draw() shows a question mark instead
        }
    }

    static String code(int i) {
        return (String) LIST.elementAt(i);
    }

    static void draw(Graphics g, String code, int x, int y, boolean big) {
        int i = LIST.indexOf(code);
        if (i < 0 && code.indexOf('-') > 0) {
            i = LIST.indexOf(code.substring(0, code.indexOf('-')));   // the simpler form of it
        }
        Image sheet = big ? large : small;
        int size = big ? LARGE : SMALL;
        if (i < 0 || sheet == null || big && i >= PICK) {
            g.drawString("?", x + size / 2, y, Graphics.TOP | Graphics.HCENTER);
        } else {
            g.drawRegion(sheet, i * size, 0, size, size, 0, x, y, Graphics.TOP | Graphics.LEFT);
        }
    }

    /** One emoji of a message and the people who gave it. */
    static final class Reaction {
        final String code;
        final boolean mine;
        final int count;
        final String names;

        private Reaction(String[] row) {
            code = row[0];
            mine = Net.field(row, 1).equals("1");
            count = Math.max(1, row.length - 2);
            StringBuffer b = new StringBuffer();
            for (int i = 2; i < row.length; i++) {
                b.append(i > 2 ? ", " : "").append(row[i]);
            }
            names = b.toString();
        }

        static Reaction[] parse(String s) {
            Vector rows = Net.parse(s);
            Reaction[] all = new Reaction[rows.size()];
            for (int i = 0; i < all.length; i++) {
                all[i] = new Reaction((String[]) rows.elementAt(i));
            }
            return all;
        }
    }

    /** Draws a line of reactions; the user's own one has a coloured background. */
    static void drawRow(Graphics g, Font f, Reaction[] all, int x, int y, int lineH, int right) {
        int dy = (lineH - SMALL) / 2;
        for (int i = 0; i < all.length && x + SMALL < right; i++) {
            String n = all[i].count > 1 ? " " + all[i].count : "";
            int w = SMALL + Text.width(f, n);
            if (all[i].mine) {
                g.setColor(Prefs.colour(Prefs.OUTGOING));
                g.fillRect(x - 2, y, w + 4, lineH);
            }
            g.setColor(Prefs.colour(Prefs.TEXT));
            draw(g, all[i].code, x, y + dy, false);
            g.drawString(n, x + SMALL, y, Graphics.TOP | Graphics.LEFT);
            x += w + 8;
        }
    }
}

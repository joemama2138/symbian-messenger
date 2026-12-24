package nokiamsg;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.Hashtable;
import javax.microedition.lcdui.Font;

/**
 * Text widths without asking the phone for each letter again. Font calls leave
 * the Java machine on Symbian and are far too slow for wrapping messages. The
 * widths are also saved, so that a letter is measured once and not in each start.
 */
final class Text {
    private static final String STORE = "widths";
    private static final int PAGE = 256;     // characters with the same high byte
    private static final String POLISH = "\u0105\u0107\u0119\u0142\u0144\u00f3\u015b\u017a\u017c"
            + "\u0104\u0106\u0118\u0141\u0143\u00d3\u015a\u0179\u017b";

    /** The widths of one font, plus one so that 0 means "not asked yet". */
    private static final class Table {
        String name;
        final short[][] pages = new short[256][];
    }

    private static Font[] fonts = new Font[0];
    private static Table[] tables = new Table[0];
    private static Hashtable all;            // name of the font to its Table
    private static boolean unsaved;

    private Text() {
    }

    private static Table table(Font f) {
        Font[] known = fonts;                // always replaced after tables, never changed
        for (int i = 0; i < known.length; i++) {
            if (known[i] == f) {
                return tables[i];
            }
        }
        return add(f);
    }

    private static synchronized Table add(Font f) {
        load();
        String name = f.getSize() + "/" + f.getStyle() + "/" + f.getHeight();
        Table t = (Table) all.get(name);
        if (t == null) {
            t = new Table();
            t.name = name;
            all.put(name, t);
        }
        int n = fonts.length;
        Font[] moreFonts = new Font[n + 1];
        Table[] moreTables = new Table[n + 1];
        System.arraycopy(fonts, 0, moreFonts, 0, n);
        System.arraycopy(tables, 0, moreTables, 0, n);
        moreFonts[n] = f;
        moreTables[n] = t;
        tables = moreTables;
        fonts = moreFonts;
        return t;
    }

    private static int width(Font f, Table t, char c) {
        short[] page = t.pages[c >> 8];
        if (page == null) {
            page = new short[PAGE];
            t.pages[c >> 8] = page;
        }
        int w = page[c & 255];
        if (w == 0) {
            long began = Perf.now();
            w = f.charWidth(c) + 1;
            page[c & 255] = (short) w;
            unsaved = true;
            Perf.add(Perf.LETTERS, began);
        }
        return w - 1;
    }

    /** Measures the usual letters in small steps, so that the first chat doesn't wait for them. */
    static void prepare(Font f) {
        Table t = table(f);
        for (int i = ' '; i < 127 + POLISH.length(); i++) {
            char c = i < 127 ? (char) i : POLISH.charAt(i - 127);
            boolean asked = unsaved;
            unsaved = false;
            width(f, t, c);
            if (unsaved) {
                try {
                    Thread.sleep(5);         // let the screen and the keys go on
                } catch (InterruptedException e) {
                    return;
                }
            }
            unsaved |= asked;
        }
    }

    private static void load() {
        if (all != null) {
            return;
        }
        all = new Hashtable();
        try {
            byte[] b = Prefs.readStore(STORE);
            if (b == null) {
                return;
            }
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(b));
            for (int n = in.readShort(); n > 0; n--) {
                String name = in.readUTF();
                short[] page = new short[PAGE];
                int high = in.readUnsignedByte();
                for (int i = 0; i < PAGE; i++) {
                    page[i] = (short) in.readUnsignedByte();
                }
                Table t = (Table) all.get(name);
                if (t == null) {
                    t = new Table();
                    t.name = name;
                    all.put(name, t);
                }
                t.pages[high] = page;
            }
        } catch (Exception e) {
            all = new Hashtable();           // measure them again
        }
    }

    /** Saves new widths. Not for the UI thread. */
    static synchronized void save() {
        if (!unsaved) {
            return;
        }
        unsaved = false;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            int n = 0;
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 1) {
                    out.writeShort(n);
                }
                for (int i = 0; i < tables.length; i++) {
                    for (int high = 0; high < 256; high++) {
                        short[] page = tables[i].pages[high];
                        if (page == null || seen(i)) {
                            continue;
                        }
                        if (pass == 0) {
                            n++;
                            continue;
                        }
                        out.writeUTF(tables[i].name);
                        out.writeByte(high);
                        for (int k = 0; k < PAGE; k++) {
                            out.writeByte(page[k] > 255 ? 0 : page[k]);
                        }
                    }
                }
            }
            Prefs.writeStore(STORE, bytes.toByteArray());
        } catch (Exception e) {
            // they are measured again in the next start
        }
    }

    /** True if a font with the same widths comes earlier in the list. */
    private static boolean seen(int i) {
        for (int k = 0; k < i; k++) {
            if (tables[k] == tables[i]) {
                return true;
            }
        }
        return false;
    }

    static boolean unsaved() {
        return unsaved;
    }

    static int width(Font f, String s) {
        return width(f, s, 0, s.length());
    }

    static int width(Font f, String s, int from, int to) {
        Table t = table(f);
        int w = 0;
        for (int i = from; i < to; i++) {
            w += width(f, t, s.charAt(i));
        }
        return w;
    }

    /** Shortens s to the width and marks that with two dots. */
    static String fit(Font f, String s, int w) {
        Table t = table(f);
        int dots = 2 * width(f, t, '.');
        int used = 0;
        int cut = 0;                         // where the dots would still fit
        for (int i = 0; i < s.length(); i++) {
            used += width(f, t, s.charAt(i));
            if (used + dots <= w) {
                cut = i + 1;
            }
            if (used > w) {
                return s.substring(0, cut) + "..";
            }
        }
        return s;
    }

    /** Start of each line when s is broken to fit the width. A final newline starts a line. */
    static int[] starts(Font f, String s, int w) {
        Table t = table(f);
        int[] all = new int[8];
        int n = 1;
        int start = 0;
        int space = -1;
        int used = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int next = -1;
            if (c == '\n') {
                next = i + 1;
            } else {
                used += width(f, t, c);
                if (c == ' ') {
                    space = i;               // may hang over the edge
                } else if (used > w && i > start) {
                    next = space >= start ? space + 1 : i;
                }
            }
            if (next >= 0) {
                if (n == all.length) {
                    int[] more = new int[n * 2];
                    System.arraycopy(all, 0, more, 0, n);
                    all = more;
                }
                all[n++] = next;
                start = next;
                space = -1;
                used = next <= i ? width(f, s, next, i + 1) : 0;
            }
        }
        int[] exact = new int[n];
        System.arraycopy(all, 0, exact, 0, n);
        return exact;
    }

    /** One line of s, without the newline at its end. */
    static String line(String s, int[] starts, int i) {
        int end = i + 1 < starts.length ? starts[i + 1] : s.length();
        if (end > starts[i] && s.charAt(end - 1) == '\n') {
            end--;
        }
        return s.substring(starts[i], end);
    }
}

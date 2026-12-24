package nokiamsg;

import java.util.Vector;

/** Remembers how long the steps that can hold up the phone took, for the speed report. */
final class Perf {
    static final int DRAW = 0;
    static final int LAYOUT = 1;
    static final int DECODE = 2;
    static final int STORAGE = 3;
    static final int FILES = 4;
    static final int WORDS = 5;
    static final int LETTERS = 6;
    static final int CLOCK = 7;
    private static final String[] NAMES = {"Drawing", "Text layout", "Pictures", "Saved photos",
        "Gallery", "T9 loading", "Letter width", "Time zone"};
    private static final int[] COUNT = new int[NAMES.length];
    private static final long[] SUM = new long[NAMES.length];
    private static final int[] MOST = new int[NAMES.length];

    private Perf() {
    }

    static long now() {
        return System.currentTimeMillis();
    }

    static synchronized void add(int what, long since) {
        int ms = (int) (now() - since);
        COUNT[what]++;
        SUM[what] += ms;
        MOST[what] = Math.max(MOST[what], ms);
    }

    /** Rows for ReportView: name, average and longest time in ms, and how often. */
    static synchronized Vector report() {
        Vector v = new Vector();
        v.addElement(new String[] {"In ms", "Avg", "Max", "Count"});
        for (int i = 0; i < NAMES.length; i++) {
            v.addElement(new String[] {NAMES[i], COUNT[i] == 0 ? "-" : String.valueOf(SUM[i] / COUNT[i]),
                String.valueOf(MOST[i]), String.valueOf(COUNT[i])});
        }
        return v;
    }
}

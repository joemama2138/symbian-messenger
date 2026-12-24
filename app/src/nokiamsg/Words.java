package nokiamsg;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Vector;

/** T9 dictionaries, and the words the user taught. tools/makedict.py explains the files. */
final class Words {
    private static final String ALPHA = "abcdefghijklmnopqrstuvwxyz\u0105\u0107\u0119\u0142\u0144\u00f3\u015b\u017c\u017a";
    private static final String KEYS = "22233344455566677778889999223566799";
    private static final String STORE = "words";
    private static final int STEP = 32;      // words per index entry
    private static final int MOST = 12;      // choices offered for one word
    private static final int LEARNED = 300;

    private static Words[] active = new Words[0];
    private static Vector learned = new Vector();   // of String, newest first

    private final byte[] data;
    private final int[] index;               // where every STEP-th word starts

    private Words(byte[] data) {
        this.data = data;
        int n = 0;
        for (int p = 0; p < data.length; p += data[p] + 2) {
            n++;
        }
        index = new int[(n + STEP - 1) / STEP];
        n = 0;
        for (int p = 0; p < data.length; p += data[p] + 2) {
            if (n % STEP == 0) {
                index[n / STEP] = p;
            }
            n++;
        }
    }

    /** Loads the dictionaries of Prefs.language. Takes a moment, so not on the UI thread. */
    static void load(Object app) {
        try {
            byte[] b = Prefs.readStore(STORE);
            Vector v = new Vector();
            String[] s = b == null ? new String[0] : Prefs.strings(b);
            for (int i = 0; i < s.length; i++) {
                v.addElement(s[i]);
            }
            learned = v;
        } catch (Exception e) {
            learned = new Vector();
        }
        long began = Perf.now();
        try {
            int language = Prefs.language;
            Words[] w = new Words[language == 0 ? 2 : 1];
            w[0] = new Words(read(app, language == 2 ? "/en.dic" : "/pl.dic"));
            if (language == 0) {
                w[1] = new Words(read(app, "/en.dic"));
            }
            active = w;
            Perf.add(Perf.WORDS, began);
        } catch (Throwable t) {
            active = new Words[0];           // typing works without T9
        }
    }

    private static byte[] read(Object app, String name) throws IOException {
        InputStream raw = app.getClass().getResourceAsStream(name);
        DataInputStream in = new DataInputStream(raw);
        try {
            byte[] b = new byte[in.readInt()];
            for (int i = 0; i < b.length; i += 8192) {
                in.readFully(b, i, Math.min(8192, b.length - i));
                Thread.yield();              // let the screen go on
            }
            return b;
        } finally {
            in.close();
        }
    }

    static boolean ready() {
        return active.length > 0;
    }

    static boolean isLetter(char c) {
        return ALPHA.indexOf(lower(c)) >= 0;
    }

    static char lower(char c) {
        int i = "\u0104\u0106\u0118\u0141\u0143\u00d3\u015a\u017b\u0179".indexOf(c);
        return i < 0 ? Character.toLowerCase(c) : ALPHA.charAt(26 + i);
    }

    // ---------------------------------------------------------- search

    /**
     * Words typed with these keys, best first. If there are none, the beginnings
     * of longer words, so that the text looks right while a long word is typed.
     */
    static Vector find(String keys) {
        Words[] dictionaries = active;
        Vector found = new Vector();
        for (int i = 0; i < learned.size() && found.size() < MOST; i++) {
            String w = (String) learned.elementAt(i);
            if (w.length() == keys.length() && matches(w, keys)) {
                found.addElement(w);
            }
        }
        Top exact = new Top(MOST);
        Top longer = new Top(4);
        for (int i = 0; i < dictionaries.length; i++) {
            dictionaries[i].search(keys, exact, longer);
        }
        exact.addTo(found);
        if (found.size() == 0) {
            for (int i = 0; i < learned.size() && found.size() < 1; i++) {
                String w = (String) learned.elementAt(i);
                if (w.length() > keys.length() && matches(w, keys)) {
                    found.addElement(w.substring(0, keys.length()));
                }
            }
            longer.addTo(found);
        }
        return found;
    }

    private static boolean matches(String word, String keys) {
        for (int i = 0; i < keys.length(); i++) {
            int c = ALPHA.indexOf(word.charAt(i));
            if (c < 0 || KEYS.charAt(c) != keys.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private void search(String keys, Top exact, Top longer) {
        int low = 0;
        int high = index.length - 1;
        while (low < high) {                 // last entry that is before the keys
            int mid = (low + high + 1) / 2;
            if (compare(index[mid], keys) < 0) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        int n = keys.length();
        for (int p = index[low]; p < data.length; p += data[p] + 2) {
            int c = compare(p, keys);
            if (c > 0) {
                break;
            }
            if (c == 0) {
                if (data[p] == n) {
                    exact.add(this, p, n);
                } else if (exact.size > 0) {
                    break;                   // words of the right length come first
                } else {
                    longer.add(this, p, n);
                }
            }
        }
    }

    /** Compares the keys of the word at p with keys; 0 if the word starts with them. */
    private int compare(int p, String keys) {
        int len = data[p];
        for (int i = 0; i < keys.length(); i++) {
            if (i >= len) {
                return -1;
            }
            int d = KEYS.charAt(data[p + 2 + i]) - keys.charAt(i);
            if (d != 0) {
                return d;
            }
        }
        return 0;
    }

    /** The best few results of a search. */
    private static final class Top {
        private final String[] words;
        private final int[] ranks;
        int size;

        Top(int most) {
            words = new String[most];
            ranks = new int[most];
        }

        void add(Words w, int p, int letters) {
            int rank = w.data[p + 1] & 255;
            if (size == words.length && rank <= ranks[size - 1]) {
                return;
            }
            StringBuffer b = new StringBuffer();
            for (int i = 0; i < letters; i++) {
                b.append(ALPHA.charAt(w.data[p + 2 + i]));
            }
            String s = b.toString();
            for (int i = 0; i < size; i++) {
                if (words[i].equals(s)) {
                    if (ranks[i] >= rank) {
                        return;
                    }
                    size--;                  // take it out and insert it higher up
                    for (int k = i; k < size; k++) {
                        words[k] = words[k + 1];
                        ranks[k] = ranks[k + 1];
                    }
                    break;
                }
            }
            int i = size < words.length ? size++ : size - 1;
            while (i > 0 && ranks[i - 1] < rank) {
                words[i] = words[i - 1];
                ranks[i] = ranks[i - 1];
                i--;
            }
            words[i] = s;
            ranks[i] = rank;
        }

        void addTo(Vector v) {
            for (int i = 0; i < size && v.size() < MOST; i++) {
                if (!v.contains(words[i])) {
                    v.addElement(words[i]);
                }
            }
        }
    }

    // ---------------------------------------------------------- learning

    /** Remembers a word that T9 did not offer first, so that it does next time. */
    static void learn(String word) {
        if (word.length() < 2 || word.length() > 24 || !ready()) {
            return;
        }
        StringBuffer keys = new StringBuffer();
        for (int i = 0; i < word.length(); i++) {
            int c = ALPHA.indexOf(word.charAt(i));
            if (c < 0) {
                return;
            }
            keys.append(KEYS.charAt(c));
        }
        Vector now = find(keys.toString());
        if (now.size() > 0 && now.elementAt(0).equals(word)) {
            return;
        }
        Vector v = new Vector();
        v.addElement(word);
        for (int i = 0; i < learned.size() && v.size() < LEARNED; i++) {
            if (!learned.elementAt(i).equals(word)) {
                v.addElement(learned.elementAt(i));
            }
        }
        learned = v;
        final String[] s = new String[v.size()];
        v.copyInto(s);
        new Thread() {
            public void run() {
                try {
                    synchronized (STORE) {
                        Prefs.writeStore(STORE, Prefs.strings(s));
                    }
                } catch (Exception e) {
                    // kept until the app is closed
                }
            }
        }.start();
    }

    static void forget() {
        learned = new Vector();
        synchronized (STORE) {
            Prefs.deleteStore(STORE);
        }
    }
}

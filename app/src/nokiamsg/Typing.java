package nokiamsg;

import java.util.Vector;

/** Text typed with the number keys on a Canvas, where the phone's own editor is not available. */
final class Typing {
    static final int CLEAR = -8;             // the C key on Nokia phones
    static final int MAX = 1000;
    private static final int PAUSE = 1000;   // ms after which the same key starts a new letter
    private static final String[] KEYS = {
        " 0\n", ".,?!1'\"-()@/:;_", "abc\u0105\u01072", "def\u01193", "ghi4", "jkl\u01425",
        "mno\u0144\u00f36", "pqrs\u015b7", "tuv8", "wxyz\u017c\u017a9"
    };
    private static final String SYMBOLS = "*+=#&%<>[]{}~$\u20ac\\|^";
    private static final String[] MODES = {"Abc", "abc", "ABC", "123"};

    private static final int TWICE = 500;    // ms for pressing # twice

    private final StringBuffer text = new StringBuffer();
    private int cursor;
    private int mode;
    private boolean capitalNext;             // # was used to ask for one capital letter
    private int lastKey;                     // key whose letter can still change, or 0
    private int taps;
    private long lastTime;
    private long lastHash;

    // The word being typed with T9 stands in the text from wordStart to the cursor.
    private final StringBuffer keys = new StringBuffer();   // its keys, empty when there is none
    private int wordStart;
    private int wordCase;                    // 0 small, 1 first letter, 2 all capitals
    private int caseBefore;
    private String word = "";                // in small letters
    private Vector choices = new Vector();   // of String; empty for an unknown word
    private int choice;

    private final boolean words;             // may use T9, names are not in its dictionary

    Typing(boolean words) {
        this.words = words;
    }

    void set(String s) {
        endWord();
        text.setLength(0);
        text.append(s);
        cursor = s.length();
        lastKey = 0;
    }

    public String toString() {
        return text.toString();
    }

    int cursor() {
        return cursor;
    }

    private boolean t9() {
        return words && Prefs.multitap == 0 && Words.ready();
    }

    String mode() {
        String m = keys.length() == 0 ? MODES[mode] : wordCase == 0 ? "abc" : wordCase == 1 ? "Abc" : "ABC";
        return t9() ? "T9 " + m : m;
    }

    /** Start of the text that can still change, or the cursor position. */
    int pendingStart(long now) {
        return keys.length() > 0 ? wordStart
                : lastKey != 0 && now - lastTime < PAUSE ? cursor - 1 : cursor;
    }

    /** The other words for the same keys, "" when no T9 word is being typed. */
    String choices() {
        if (keys.length() == 0) {
            return "";
        }
        if (choices.size() == 0) {
            return "Unknown word. ## to spell it";
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; choices.size() > 1 && i < choices.size(); i++) {
            b.append(i == 0 ? "" : "   ").append(choices.elementAt((choice + i) % choices.size()));
        }
        return b.length() == 0 ? "" : "* " + b;
    }

    void move(int by) {
        boolean confirms = keys.length() > 0 || lastKey != 0;
        endWord();
        lastKey = 0;
        if (!confirms || by < 0) {           // right first only confirms the word or letter
            cursor = Math.max(0, Math.min(cursor + by, text.length()));
        }
    }

    /** Call before the text is sent. */
    void finish() {
        endWord();
        learnSpelled();
        lastKey = 0;
    }

    /** Handles a key press and returns false for keys that do not type anything. */
    boolean press(int key, long now) {
        if (key == CLEAR || key == 8) {
            clear();
        } else if (key == '#') {
            hash(now);
        } else if (key >= '2' && key <= '9' && mode != 3 && t9()) {
            predict((char) key);
        } else if (key == '*' && keys.length() > 0) {
            if (choices.size() > 0) {
                choice = (choice + 1) % choices.size();
                word = (String) choices.elementAt(choice);
                showWord();
            }
        } else if (key >= '0' && key <= '9' && mode == 3) {
            endWord();
            lastKey = 0;
            insert((char) key);
        } else if (key >= '0' && key <= '9' || key == '*') {
            tap(key, now);
        } else if (key >= 32) {              // a phone with a full keyboard
            endWord();
            lastKey = 0;
            insert((char) key);
        } else {
            return false;
        }
        return true;
    }

    private void clear() {
        lastKey = 0;
        if (keys.length() > 1) {
            keys.setLength(keys.length() - 1);
            look();
        } else if (keys.length() == 1) {
            word = "";
            showWord();
            keys.setLength(0);
        } else if (cursor > 0) {
            text.deleteCharAt(--cursor);
        }
    }

    /** Once changes between small and capital letters, twice switches T9 on or off. */
    private void hash(long now) {
        lastKey = 0;
        boolean twice = words && lastHash != 0 && now - lastHash < TWICE;
        lastHash = twice ? 0 : now;
        if (twice) {
            if (keys.length() > 0) {
                wordCase = caseBefore;
                word = choices.size() == 0 ? "" : word;   // unknown: make room for spelling it
                showWord();
                endWord();
            } else {
                mode = caseBefore;
            }
            capitalNext = false;
            learnSpelled();
            Prefs.multitap = 1 - Prefs.multitap;
            Prefs.save();
        } else if (keys.length() > 0) {
            caseBefore = wordCase;
            wordCase = (wordCase + 1) % 3;
            showWord();
        } else {
            caseBefore = mode;
            mode = (mode + 1) % MODES.length;
            capitalNext = mode == 0;
        }
    }

    private void tap(int key, long now) {
        endWord();
        String letters = key == '*' ? SYMBOLS : KEYS[key - '0'];
        if (key == lastKey && now - lastTime < PAUSE) {
            boolean capital = Character.toLowerCase(text.charAt(cursor - 1)) != text.charAt(cursor - 1)
                    || mode == 2;
            taps++;
            char c = letters.charAt(taps % letters.length());
            text.setCharAt(cursor - 1, capital || upper(cursor - 1) ? capital(c) : c);
        } else {
            if (key < '2') {
                learnSpelled();
            }
            taps = 0;
            char c = letters.charAt(0);
            lastKey = insert(upper(cursor) ? capital(c) : c) ? key : 0;
        }
        lastTime = now;
    }

    /** Holding a number key types the number. */
    void hold(int key) {
        if (keys.length() > 0 && keys.charAt(keys.length() - 1) == key) {
            clear();
            endWord();
            insert((char) key);
        } else if (key == lastKey) {
            text.setCharAt(cursor - 1, (char) key);
        }
        lastKey = 0;
    }

    private boolean insert(char c) {
        if (text.length() >= MAX) {
            return false;
        }
        text.insert(cursor++, c);
        capitalNext = false;
        return true;
    }

    private boolean upper(int at) {
        if (mode != 0 || capitalNext) {
            return mode == 2 || capitalNext;
        }
        int i = at - 1;                      // capital at the start of a sentence
        if (i >= 0 && text.charAt(i) != ' ' && text.charAt(i) != '\n') {
            return false;
        }
        while (i >= 0 && text.charAt(i) == ' ') {
            i--;
        }
        return i < 0 || ".?!\n".indexOf(text.charAt(i)) >= 0;
    }

    // ---------------------------------------------------------- T9

    private void predict(char key) {
        lastKey = 0;
        if (keys.length() >= 24 || text.length() >= MAX) {
            return;
        }
        if (keys.length() == 0) {
            wordStart = cursor;
            wordCase = mode == 2 ? 2 : upper(cursor) ? 1 : 0;
            capitalNext = false;
            word = "";
        }
        keys.append(key);
        look();
    }

    private void look() {
        choices = Words.find(keys.toString());
        choice = 0;
        if (choices.size() > 0) {
            word = (String) choices.elementAt(0);
        } else if (word.length() < keys.length()) {
            word += KEYS[keys.charAt(keys.length() - 1) - '0'].charAt(0);
        } else {
            word = word.substring(0, keys.length());
        }
        showWord();
    }

    private void showWord() {
        text.delete(wordStart, cursor);
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            b.append(wordCase == 2 || wordCase == 1 && i == 0 ? capital(c) : c);
        }
        text.insert(wordStart, b.toString());
        cursor = wordStart + b.length();
    }

    private void endWord() {
        if (keys.length() > 0 && choice > 0) {
            Words.learn(word);
        }
        keys.setLength(0);
        choices = new Vector();
        choice = 0;
    }

    /** Teaches T9 the word before the cursor when it was spelled letter by letter. */
    private void learnSpelled() {
        int i = cursor;
        while (i > 0 && Words.isLetter(text.charAt(i - 1))) {
            i--;
        }
        if (!words || Prefs.multitap == 0 || cursor - i < 2 || i > 0 && text.charAt(i - 1) > ' '
                || cursor < text.length() && Words.isLetter(text.charAt(cursor))) {
            return;
        }
        StringBuffer b = new StringBuffer();
        for (int k = i; k < cursor; k++) {
            b.append(Words.lower(text.charAt(k)));
        }
        Words.learn(b.toString());
    }

    /** CLDC phones may only know capitals of the basic alphabet. */
    static char capital(char c) {
        int i = "\u0105\u0107\u0119\u0142\u0144\u00f3\u015b\u017c\u017a".indexOf(c);
        return i < 0 ? Character.toUpperCase(c)
                : "\u0104\u0106\u0118\u0141\u0143\u00d3\u015a\u017b\u0179".charAt(i);
    }
}

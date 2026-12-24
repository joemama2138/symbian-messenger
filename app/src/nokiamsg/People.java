package nokiamsg;

import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/**
 * Chooses who a new chat or group is with. Typing narrows down the people known
 * from the chats at once, and the last row searches Messenger for the text.
 */
final class People extends Screen {
    private static final int PAD = 3;
    private final App app;
    final boolean group;
    private final Vector members;            // of Chat, of the group to add people to, or null
    private final Typing typing = new Typing(false);
    private Vector known = new Vector();     // of Chat, everyone you have a chat with
    private Vector found = new Vector();     // of Chat, from the last search
    private final Vector chosen = new Vector();   // of Chat, for a group
    private Vector rows = new Vector();      // of Chat, and SEARCH as the last one
    private static final Object SEARCH = "";
    private int selected;
    private int top;
    private int fits = 1;
    private String status = "";

    People(App app, boolean group, Vector members) {
        this.app = app;
        this.group = group;
        this.members = members;
        refill();
    }

    String head() {
        String title = !group ? "New chat" : members == null ? "New group" : "Add people";
        return chosen.size() == 0 ? title : title + " (" + chosen.size() + ")";
    }

    boolean adding() {
        return members != null;
    }

    private Vector withoutMembers(Vector people) {
        Vector v = new Vector();
        for (int i = 0; i < people.size(); i++) {
            if (members == null || !has(members, (Chat) people.elementAt(i))) {
                v.addElement(people.elementAt(i));
            }
        }
        return v;
    }

    void setKnown(Vector people) {
        known = withoutMembers(people);
        refill();
    }

    void setFound(Vector people) {
        found = withoutMembers(people);
        setStatus(found.size() > 0 ? "" : people.size() > 0 ? "Already in the group" : "Nobody found");
        refill();
        for (int i = 0; i < rows.size(); i++) {
            if (found.contains(rows.elementAt(i))) {
                selected = i;                // the first one that is new on the screen
                break;
            }
        }
    }

    void setStatus(String s) {
        status = s;
        repaint();
    }

    /** What to search for. */
    String text() {
        return typing.toString().trim();
    }

    /** The chosen people of a group. */
    Vector chosen() {
        return chosen;
    }

    /** The next person on the screen whose picture has to be loaded, or null. */
    Chat wanted() {
        for (int i = top; i < rows.size() && i < top + fits; i++) {
            if (rows.elementAt(i) != SEARCH) {
                Chat c = (Chat) rows.elementAt(i);
                if (!c.tried && c.pictureId.length() > 0) {
                    return c;
                }
            }
        }
        return null;
    }

    private static boolean has(Vector people, Chat c) {
        for (int i = 0; i < people.size(); i++) {
            if (((Chat) people.elementAt(i)).person.equals(c.person)) {
                return true;
            }
        }
        return false;
    }

    private static String simple(String s) {
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            char c = Words.lower(s.charAt(i));
            int k = "\u0105\u0107\u0119\u0142\u0144\u00f3\u015b\u017a\u017c".indexOf(c);
            b.append(k < 0 ? c : "acelnoszz".charAt(k));
        }
        return b.toString();
    }

    /** Builds the rows again: the chosen people, the ones that match, the found ones. */
    private void refill() {
        Vector v = new Vector();
        for (int i = 0; i < chosen.size(); i++) {
            v.addElement(chosen.elementAt(i));
        }
        String text = simple(text());
        for (int i = 0; i < known.size(); i++) {
            Chat c = (Chat) known.elementAt(i);
            if (!has(v, c) && simple(c.name).indexOf(text) >= 0) {
                v.addElement(c);
            }
        }
        for (int i = 0; i < found.size(); i++) {
            if (!has(v, (Chat) found.elementAt(i))) {
                v.addElement(found.elementAt(i));
            }
        }
        if (text.length() > 0) {
            v.addElement(SEARCH);
        }
        rows = v;
        selected = Math.max(0, Math.min(selected, rows.size() - 1));
        repaint();
    }

    void draw(Graphics g, int w, int h) {
        Font plain = Prefs.font(false);
        Font bold = Prefs.font(true);
        int line = bold.getHeight();
        int boxH = line + 6;
        g.setColor(Prefs.colour(Prefs.BACK));
        g.fillRect(0, 0, w, h);
        paintBox(g, plain, w, boxH, line);
        int rowH = 2 * line + 2 * PAD;
        int listH = h - boxH - (status.length() > 0 ? line + 2 : 0);
        fits = Math.max(1, listH / rowH);
        top = Math.max(selected - fits + 1, Math.min(top, selected));
        g.clipRect(0, boxH, w, h - boxH);
        for (int i = top; i < rows.size() && (i - top) * rowH < listH; i++) {
            int y = boxH + (i - top) * rowH;
            boolean on = i == selected;
            back(g, y, w, rowH, on);
            if (rows.elementAt(i) == SEARCH) {
                lines(g, "Search Messenger", "for \"" + text() + "\"", 2 * PAD, y, w - PAD, on);
            } else {
                Chat c = (Chat) rows.elementAt(i);
                int size = ChatList.listPictureSize();
                paintPicture(g, c, c.picture, PAD, y + PAD, size);
                int right = w - PAD;
                if (group) {
                    right -= line + PAD;
                    tick(g, right, y + (rowH - line) / 2, line - 2, chosen.contains(c), on);
                }
                lines(g, c.name, c.id.length() > 0 ? "In your chats" : "On Messenger", size + 3 * PAD, y, right, on);
            }
        }
        if (status.length() > 0) {
            ChatList.statusBar(g, plain, status, w, h);
        }
        app.loadPictures();
    }

    /** The background of a row and the line below it. */
    static void back(Graphics g, int y, int w, int h, boolean on) {
        if (on) {
            g.setColor(Prefs.colour(Prefs.ACCENT));
            g.fillRect(0, y, w, h);
        }
        g.setColor(Prefs.colour(Prefs.LINE));
        g.drawLine(0, y + h - 1, w, y + h - 1);
    }

    /** The two lines of text in a row between x and right. */
    static void lines(Graphics g, String title, String more, int x, int y, int right, boolean on) {
        Font plain = Prefs.font(false);
        Font bold = Prefs.font(true);
        g.setColor(on ? 0xFFFFFF : Prefs.colour(Prefs.TEXT));
        g.setFont(bold);
        g.drawString(Text.fit(bold, title, right - x - PAD), x, y + PAD, Graphics.TOP | Graphics.LEFT);
        g.setFont(plain);
        g.setColor(on ? 0xFFFFFF : Prefs.colour(Prefs.FAINT));
        g.drawString(Text.fit(plain, more, right - x - PAD), x, y + PAD + bold.getHeight(),
                Graphics.TOP | Graphics.LEFT);
    }

    private static void tick(Graphics g, int x, int y, int size, boolean yes, boolean on) {
        g.setColor(on ? 0xFFFFFF : Prefs.colour(Prefs.FAINT));
        g.drawRect(x, y, size, size);
        if (yes) {
            g.setColor(on ? 0xFFFFFF : Prefs.colour(Prefs.ACCENT));
            g.fillRect(x + 3, y + 3, size - 5, size - 5);
        }
    }

    private void paintBox(Graphics g, Font f, int w, int h, int line) {
        String s = typing.toString();
        String mode = typing.mode();
        int room = w - Text.width(f, mode) - 6 * PAD;
        int from = 0;
        while (Text.width(f, s, from, typing.cursor()) > room) {
            from++;                          // keep the cursor in sight
        }
        g.setColor(Prefs.colour(Prefs.ACCENT));
        g.drawRect(0, 0, w - 1, h - 2);
        g.setFont(f);
        g.setColor(Prefs.colour(Prefs.FAINT));
        g.drawString(mode, w - 2 * PAD, 3, Graphics.TOP | Graphics.RIGHT);
        if (s.length() == 0) {
            g.drawString("Type a name", 2 * PAD, 3, Graphics.TOP | Graphics.LEFT);
        }
        int to = s.length();
        while (Text.width(f, s, from, to) > room) {
            to--;
        }
        g.setColor(Prefs.colour(Prefs.TEXT));
        g.drawString(s.substring(from, to), 2 * PAD, 3, Graphics.TOP | Graphics.LEFT);
        int x = 2 * PAD + Text.width(f, s, from, typing.cursor());
        int start = typing.pendingStart(System.currentTimeMillis());
        if (start < typing.cursor()) {       // this letter can still change
            g.drawLine(x - Text.width(f, s, start, typing.cursor()), 2 + line, x, 2 + line);
        } else {
            g.drawLine(x, 3, x, 2 + line);
        }
    }

    // ---------------------------------------------------------- keys

    void pressed(int key) {
        if (typing.press(key, System.currentTimeMillis())) {
            typed();
            app.repaintLater(this);
            return;
        }
        int action = key > 0 ? 0 : ChatList.action(this, key);   // digits only type
        int n = rows.size();
        if (action == LEFT || action == RIGHT) {
            typing.move(action == LEFT ? -1 : 1);
        } else if (n == 0) {
            return;
        } else if (action == UP) {
            selected = (selected + n - 1) % n;
        } else if (action == DOWN) {
            selected = (selected + 1) % n;
        } else if (action == FIRE) {
            typing.finish();
            pick();
        }
        repaint();
    }

    private void typed() {
        found = new Vector();                // they belong to another text
        status = "";
        selected = chosen.size();            // the first person that matches
        refill();
    }

    void repeated(int key) {
        if (key >= '0' && key <= '9') {
            typing.hold(key);
            typed();
        } else if (key == Typing.CLEAR || key < 0 && ChatList.action(this, key) != FIRE) {
            pressed(key);
        }
    }

    private void pick() {
        if (rows.elementAt(selected) == SEARCH) {
            app.search(this);
            return;
        }
        Chat c = (Chat) rows.elementAt(selected);
        if (!group) {
            app.startChat(this, c);
        } else {
            if (!chosen.removeElement(c)) {
                chosen.addElement(c);
                typing.set("");
                found = new Vector();        // ready for the next name
            }
            refill();
            selected = Math.max(0, rows.indexOf(c));
        }
    }
}

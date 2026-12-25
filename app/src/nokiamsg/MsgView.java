package nokiamsg;

import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/** Shows one chat. Messages are wrapped into lines once and scrolled by line. */
final class MsgView extends Screen {
    private static final int PAUSE = 15 * 60;   // seconds after which the time is shown again
    private static final int PAD = 6;
    private static final int BOX_LINES = 3; // most lines the typing box grows to
    private static final int FRAME = 5;     // room around a photo for the selection
    private static final int KEEP = 16;     // pictures kept in memory
    private final App app;
    final Chat chat;
    private final Font font = Prefs.font(false);
    private final Font bold = Prefs.font(true);
    private final int lineH = Math.max(font.getHeight(), bold.getHeight());
    private final Typing typing = new Typing(true);
    private Vector msgs = new Vector();     // of Msg, oldest first
    private String older = "-";             // cursor, "-" when there are none
    private Vector lines = new Vector();    // String, or a Photo repeated for each line it covers
    private Vector shown = new Vector();    // of Photo with an image, oldest first
    private StringBuffer kinds = new StringBuffer();   // per line: i o s, n for a name, h for a note, p photo, q quote, r reactions
    private Msg selected;                   // what the centre key acts on
    private boolean goingUp = true;         // direction of the last scrolling
    private int top;
    private int fits;                       // lines that were visible in the last painting
    private int box;                        // height of the typing box
    private byte[] lastReply;               // to notice that nothing has changed
    private int wrapWidth;
    private boolean loaded;
    private boolean sent;                   // show the own new message when it arrives
    private String status = "Loading...";

    MsgView(App app, Chat chat) {
        this.app = app;
        this.chat = chat;
        typing.set(chat.draft);
        measureBox();
    }

    String head() {
        return chat.name;
    }

    Chat chat() {
        return chat;
    }

    /** True if this is the reply that is on the screen already. */
    boolean same(byte[] reply) {
        byte[] last = lastReply;
        if (last == null || last.length != reply.length) {
            return false;
        }
        for (int i = reply.length - 1; i >= 0; i--) {
            if (last[i] != reply[i]) {
                return false;
            }
        }
        return true;
    }

    /** With null, the next reply is used even if it is the same. */
    void setLoaded(byte[] reply) {
        lastReply = reply;
    }

    void showSent() {
        sent = true;
    }

    String older() {
        return older;
    }

    Msg newest() {
        return msgs.size() == 0 ? null : (Msg) msgs.lastElement();
    }

    void setStatus(String s) {
        status = s;
        repaint();
    }

    /** Takes the newest page and keeps older messages that were loaded before. */
    void setNewest(Vector page, String cursor) {
        boolean atEnd = !loaded || sent || top >= maxTop();
        boolean newest = sent || selected == null || selected == newest();
        sent = false;
        Vector all = new Vector();
        int keep = 0;
        if (page.size() > 0) {
            reuse(page);
            String first = ((Msg) page.elementAt(0)).id;
            for (int i = 0; i < msgs.size(); i++) {
                if (((Msg) msgs.elementAt(i)).id.equals(first)) {
                    keep = i;
                    break;
                }
            }
        }
        for (int i = 0; i < keep; i++) {
            all.addElement(msgs.elementAt(i));
        }
        append(all, page);
        msgs = all;
        if (keep == 0) {
            older = cursor;
        }
        loaded = true;
        if (atEnd && newest) {
            selected = newest();             // stay on the newest message
        }
        wrap();
        top = atEnd ? maxTop() : Math.min(top, maxTop());
        repaint();
    }

    /** Puts an older page in front and keeps the same messages on the screen. */
    void addOlder(Vector page, String usedCursor, String cursor) {
        if (!older.equals(usedCursor)) {
            return;                          // the list was replaced meanwhile
        }
        int fromEnd = lines.size() - top;
        Vector all = new Vector();
        append(all, page);
        append(all, msgs);
        msgs = all;
        older = cursor;
        wrap();
        top = Math.max(0, Math.min(lines.size() - fromEnd, maxTop()));
        repaint();
    }

    /** Pictures and measured lines already here move to the new copies of their messages. */
    private void reuse(Vector page) {
        int k = 0;
        for (int i = 0; i < page.size(); i++) {
            Msg m = (Msg) page.elementAt(i);
            for (int tries = 0; tries < msgs.size(); tries++) {
                Msg old = (Msg) msgs.elementAt(k);
                k = (k + 1) % msgs.size();   // both lists have the same order
                if (old.id.equals(m.id)) {
                    if (m.photo != null && old.photo != null && !old.photo.failed) {
                        m.photo = old.photo;
                        m.photo.msg = m;
                    }
                    break;
                }
            }
        }
    }

    private static void append(Vector to, Vector from) {
        for (int i = 0; i < from.size(); i++) {
            to.addElement(from.elementAt(i));
        }
    }

    // ---------------------------------------------------------- layout

    private int visible() {
        return Math.max(1, (high() - box) / lineH);
    }

    private int maxTop() {
        return Math.max(0, lines.size() - visible());
    }

    private void line(Object s, char kind) {
        lines.addElement(s);
        kinds.append(kind);
    }

    private void wrap() {
        wrapWidth = getWidth();
        lines = new Vector();
        kinds = new StringBuffer();
        if (!older.equals("-")) {
            line("^ Press up for older messages", 'h');
        }
        for (int i = 0; i < msgs.size(); i++) {
            Msg m = (Msg) msgs.elementAt(i);
            if (m.head == null) {
                measure(m, wrapWidth);
            }
            if (selected != null && selected.id.equals(m.id)) {
                selected = m;                // the list was loaded again
            }
            m.first = lines.size();
            Msg before = i == 0 ? null : (Msg) msgs.elementAt(i - 1);
            if (before == null || before.kind != m.kind || !before.sender.equals(m.sender)) {
                line(m, 'n');
            } else if (m.time - before.time > PAUSE) {
                line(m, 't');                // the name is above already
            }
            if (m.quote != null) {
                line(m.quote, 'q');
            }
            if (m.photo != null) {
                m.photo.first = lines.size();
                for (int k = 0; k < m.photo.rows; k++) {
                    line(m.photo, 'p');
                }
            }
            for (int k = 0; k < m.body.length; k++) {
                // Without a line above it, a gap keeps it apart from the message before.
                line(m.body[k], lines.size() > m.first ? m.kind : m.kind == 'i' ? 'I' : m.kind == 'o' ? 'O' : m.kind);
            }
            if (m.reactions.length > 0) {
                line(m, 'r');
                if (lineH + 1 < Emoji.SMALL) {
                    line(m, 'r');            // the pictures are higher than one line
                }
            }
            m.rows = lines.size() - m.first;
        }
        if (msgs.size() == 0) {
            line("No messages yet", 'h');
        }
    }

    /** Breaks new messages into lines. Meant for the background, before they are shown. */
    void measure(Vector page) {
        long t = Perf.now();
        int w = getWidth();
        for (int i = 0; i < page.size(); i++) {
            measure((Msg) page.elementAt(i), w);
            Thread.yield();
        }
        Perf.add(Perf.LAYOUT, t);
    }

    private void measure(Msg m, int width) {
        int w = width - 2 * PAD - 4;         // 4 = scroll bar
        m.when = "  " + Clock.when(m.time);
        m.head = Text.fit(bold, m.who(), w - Text.width(font, m.when));
        Msg old = m.body == null ? same(m) : m;
        if (old != null && old.body != null && old.measured == width) {
            m.body = old.body;               // only new messages need the work
            m.quote = old.quote;
            m.measured = width;
            return;
        }
        String s = m.text;
        while (s.endsWith("\n")) {
            s = s.substring(0, s.length() - 1);
        }
        int[] starts = Text.starts(font, s, w);
        String[] body = new String[m.photo != null && s.length() == 0 ? 0 : starts.length];
        for (int i = 0; i < body.length; i++) {
            body[i] = Text.line(s, starts, i);
        }
        m.body = body;
        m.quote = m.replyTo.length() == 0 ? null : Text.fit(font, m.replyTo.equals("?")
                ? "Reply to an older message" : m.replyTo + ": " + m.replyText, w - 8);
        m.measured = width;
    }

    /** The copy of this message that is in the list already, if its text is the same. */
    private Msg same(Msg m) {
        Vector list = msgs;                  // replaced as a whole when messages arrive
        for (int i = list.size() - 1; i >= 0; i--) {
            Msg old = (Msg) list.elementAt(i);
            if (old.id.equals(m.id)) {
                return old.text.equals(m.text) && old.replyTo.equals(m.replyTo)
                        && old.replyText.equals(m.replyText) ? old : null;
            }
        }
        return null;
    }

    // ---------------------------------------------------------- typing box

    private int textWidth() {
        return getWidth() - 2 * PAD - 4 - Text.width(font, "T9 ABC ");
    }

    private void measureBox() {
        int n = Text.starts(font, typing.toString(), textWidth()).length;
        box = Math.min(n, BOX_LINES) * lineH + 6 + replyHeight();
    }

    private int replyHeight() {
        return chat.reply == null ? 0 : lineH + 2;
    }

    /** Makes the next text an answer to m, or with null an ordinary message. */
    void setReply(Msg m) {
        boolean atEnd = top >= maxTop();
        chat.reply = m;
        typed(atEnd);
        app.replyChanged(this);
    }

    /** Takes text from the full screen editor, or clears the box after sending. */
    void setText(String s) {
        boolean atEnd = top >= maxTop();
        typing.set(s);
        typed(atEnd);
    }

    void finishTyping() {
        typing.finish();
        typed(top >= maxTop());
    }

    private void typed(boolean atEnd) {
        chat.draft = typing.toString();
        measureBox();
        top = atEnd ? maxTop() : Math.min(top, maxTop());
        repaint();
    }

    private void paintBox(Graphics g, int w, int h) {
        String s = typing.toString();
        boolean empty = s.length() == 0;
        int boxH = box - replyHeight();
        int y = h - boxH;
        if (chat.reply != null) {
            Msg m = chat.reply;
            g.setColor(Prefs.colour(Prefs.INCOMING));
            g.fillRect(0, y - replyHeight(), w, replyHeight());
            g.setColor(Prefs.colour(Prefs.ACCENT));
            g.fillRect(0, y - replyHeight(), 4, replyHeight());
            g.setColor(Prefs.colour(Prefs.TEXT));
            g.drawString(Text.fit(font, "Reply to " + m.who() + ": "
                    + (m.text.length() == 0 ? "[" + m.thing() + "]" : m.text.replace('\n', ' ')), w - 10),
                    7, y - replyHeight() + 1, Graphics.TOP | Graphics.LEFT);
        }
        boolean note = status.length() > 0 && empty;
        g.setColor(note ? Prefs.colour(Prefs.NOTICE) : Prefs.colour(Prefs.BACK));
        g.fillRect(0, y, w, boxH);
        g.setColor(Prefs.colour(Prefs.ACCENT));
        g.drawRect(0, y, w - 1, boxH - 1);
        g.drawRect(1, y + 1, w - 3, boxH - 3);
        if (empty) {
            g.setColor(note ? Prefs.colour(Prefs.NOTICE_TEXT) : Prefs.colour(Prefs.FAINT));
            g.drawString(Text.fit(font, note ? status : "Write a message", textWidth()),
                    PAD, y + 3, Graphics.TOP | Graphics.LEFT);
        }
        g.setColor(Prefs.colour(Prefs.FAINT));
        g.drawString(typing.mode(), w - PAD - 1, h - 3 - lineH, Graphics.TOP | Graphics.RIGHT);
        int[] starts = Text.starts(font, s, textWidth());
        int at = starts.length - 1;
        while (starts[at] > typing.cursor()) {
            at--;
        }
        int first = Math.max(0, Math.min(at - BOX_LINES + 1, starts.length - BOX_LINES));
        g.setColor(Prefs.colour(Prefs.TEXT));
        for (int i = first; i < starts.length && i < first + BOX_LINES; i++) {
            g.drawString(Text.line(s, starts, i), PAD, y + 3 + (i - first) * lineH,
                    Graphics.TOP | Graphics.LEFT);
        }
        int x = PAD + Text.width(font, s, starts[at], typing.cursor());
        int cy = y + 3 + (at - first) * lineH;
        int from = Math.max(starts[at], typing.pendingStart(System.currentTimeMillis()));
        if (from < typing.cursor()) {        // this word or letter can still change
            g.drawLine(x - Text.width(font, s, from, typing.cursor()), cy + lineH - 1,
                    x, cy + lineH - 1);
        } else {
            g.drawLine(x, cy, x, cy + lineH - 1);
        }
        String choices = typing.choices();
        if (choices.length() > 0) {
            ChatList.statusBar(g, font, choices, w, y);
        } else if (status.length() > 0 && !empty) {
            ChatList.statusBar(g, font, status, w, y);
        }
    }

    // ---------------------------------------------------------- photos

    /** The next photo on the screen that still has to be loaded, or null. */
    Photo wanted() {
        int end = Math.min(lines.size(), top + visible());
        for (int i = top; i < end; i++) {
            if (lines.elementAt(i) instanceof Photo) {
                Photo p = (Photo) lines.elementAt(i);
                if (p.image == null && !p.loading && !p.failed) {
                    return p;
                }
            }
        }
        return null;
    }

    private boolean onScreen(Msg m, int bottom) {
        return m != null && m.first < bottom && m.first + m.rows > top;
    }

    /** The selected message, or null when there is none on the screen. */
    Msg current() {
        int bottom = top + visible();
        if (!onScreen(selected, bottom)) {
            selected = null;                 // take the one nearest to where it went
            for (int i = 0; i < msgs.size(); i++) {
                Msg m = (Msg) msgs.elementAt(i);
                if (onScreen(m, bottom) && (selected == null || goingUp)) {
                    selected = m;
                }
            }
        }
        return selected;
    }

    /** Selects the next message in this direction. Long messages are scrolled through first. */
    private void step(boolean up) {
        Msg m = chat.draft.length() == 0 ? current() : null;
        int bottom = top + visible();
        if (m == null) {
            scroll(up ? -3 : 3);
            return;
        }
        int end = m.first + m.rows;
        if (up && m.first < top) {
            scroll(Math.max(-3, m.first - top));
            return;
        }
        if (!up && end > bottom) {
            scroll(Math.min(3, end - bottom));
            return;
        }
        int i = msgs.indexOf(m) + (up ? -1 : 1);
        if (i < 0 || i >= msgs.size()) {
            scroll(up ? -3 : 3);
            return;
        }
        selected = (Msg) msgs.elementAt(i);
        end = selected.first + selected.rows;
        if (up) {
            scroll(Math.min(0, Math.max(selected.first, end - visible()) - top));
        } else {
            scroll(Math.max(0, Math.min(selected.first, end - visible()) - top));
        }
    }

    int photoWidth() {
        return Prefs.photos == 0 ? getWidth() * 45 / 100 : getWidth() - 2 * FRAME - 8;
    }

    int photoHeight() {
        return Prefs.photos == 0 ? high() * 35 / 100 : high() * 2 / 3;
    }

    void loaded(Photo p, Image image) {
        p.image = image;
        shown.addElement(p);
        if (shown.size() > KEEP) {
            ((Photo) shown.elementAt(0)).image = null;
            shown.removeElementAt(0);
        }
        int rows = (image.getHeight() + 2 * FRAME + lineH - 1) / lineH;
        if (rows != p.rows) {
            boolean atEnd = top >= maxTop();
            int at = p.first;
            int grown = rows - p.rows;
            p.rows = rows;
            wrap();
            top = atEnd ? maxTop() : at < top ? top + grown : top;
            top = Math.max(0, Math.min(top, maxTop()));
        }
        repaint();
    }

    void draw(Graphics g, int w, int h) {
        long started = Perf.now();
        if (loaded && w != wrapWidth) {
            measure(msgs);
            boolean atEnd = top >= maxTop();
            wrap();
            top = atEnd ? maxTop() : Math.min(top, maxTop());
        }
        if (visible() != fits) {             // the phone was turned, or its bars went away
            if (top >= lines.size() - fits) {
                top = maxTop();
            }
            fits = visible();
        }
        g.setColor(Prefs.colour(Prefs.BACK));
        g.fillRect(0, 0, w, h);
        Msg current = chat.draft.length() == 0 ? current() : null;   // what the centre key acts on
        g.setFont(font);
        for (int i = top; i < lines.size() && (i - top) * lineH < h; i++) {
            int y = (i - top) * lineH;
            char kind = kinds.charAt(i);
            if (kind == 'p') {
                Photo p = (Photo) lines.elementAt(i);
                int first = p.first;
                if (p.image != null) {
                    int py = (first - top) * lineH + FRAME;
                    int pw = p.image.getWidth();
                    int ph = p.image.getHeight();
                    if (p.msg == current) {
                        g.setColor(Prefs.colour(Prefs.ACCENT));
                        g.fillRect(0, py - FRAME, pw + 2 * FRAME, ph + 2 * FRAME);
                    }
                    g.drawImage(p.image, FRAME, py, Graphics.TOP | Graphics.LEFT);
                    if (p.msg == current && ph > 2 * lineH) {
                        g.fillRect(FRAME, py + ph - lineH, pw, lineH);
                        g.setColor(0xFFFFFF);
                        g.drawString(p.video ? "Play" : "Open", FRAME + pw / 2, py + ph - lineH, Graphics.TOP | Graphics.HCENTER);
                    }
                    if (p.video) {
                        playSign(g, FRAME + pw / 2, py + ph / 2, Math.min(pw, ph) / 5);
                    }
                } else if (i == first) {
                    g.setColor(Prefs.colour(Prefs.FAINT));
                    g.drawString("[" + (p.failed ? p.msg.thing() + " could not be loaded]"
                            : "loading " + p.msg.thing() + "...]"),
                            PAD, y, Graphics.TOP | Graphics.LEFT);
                }
                i = first + p.rows - 1;
                continue;
            }
            if (kind == 'r') {
                if (i > 0 && lines.elementAt(i - 1) == lines.elementAt(i)) {
                    continue;
                }
                Emoji.drawRow(g, font, ((Msg) lines.elementAt(i)).reactions, PAD + 2, y, lineH, w - 8);
                continue;
            }
            boolean head = current != null && i == current.first && (kind == 'n' || kind == 't');
            if (head) {
                g.setColor(Prefs.colour(Prefs.ACCENT));
                g.fillRect(0, y, w - 4, lineH);
            }
            if (kind == 't') {
                g.setColor(head ? 0xFFFFFF : Prefs.colour(Prefs.FAINT));
                g.drawString(((Msg) lines.elementAt(i)).when.trim(), PAD, y, Graphics.TOP | Graphics.LEFT);
                continue;
            }
            if (kind == 'n') {
                Msg m = (Msg) lines.elementAt(i);
                g.setFont(bold);
                g.setColor(head ? 0xFFFFFF : m.kind == 'o' ? Prefs.colour(Prefs.ACCENT)
                        : m.kind == 's' ? Prefs.colour(Prefs.FAINT)
                        : chat.group && Prefs.names == 0 ? chat.colour(m.sender) : Prefs.colour(Prefs.TEXT));
                g.drawString(m.head, PAD, y, Graphics.TOP | Graphics.LEFT);
                g.setFont(font);
                g.setColor(head ? 0xFFFFFF : Prefs.colour(Prefs.FAINT));
                g.drawString(m.when, PAD + Text.width(bold, m.head), y, Graphics.TOP | Graphics.LEFT);
                continue;
            }
            if (kind == 'q') {
                g.setColor(Prefs.colour(Prefs.FAINT));
                g.fillRect(PAD, y + 1, 2, lineH - 2);
                g.drawString((String) lines.elementAt(i), PAD + 6, y, Graphics.TOP | Graphics.LEFT);
                continue;
            }
            boolean gap = kind == 'I' || kind == 'O';
            if (gap || kind == 'i' || kind == 'o') {
                g.setColor(Prefs.colour(kind == 'i' || kind == 'I' ? Prefs.INCOMING : Prefs.OUTGOING));
                g.fillRect(0, gap ? y + 2 : y, w - 4, gap ? lineH - 2 : lineH);
            }
            g.setColor(kind == 'h' || kind == 's' ? Prefs.colour(Prefs.FAINT) : Prefs.colour(Prefs.TEXT));
            g.drawString((String) lines.elementAt(i), PAD, y, Graphics.TOP | Graphics.LEFT);
        }
        if (current != null) {               // frame of the selected message
            int y = (current.first - top) * lineH;
            int end = y + current.rows * lineH;
            g.setColor(Prefs.colour(Prefs.ACCENT));
            g.fillRect(0, y, w - 4, 2);
            g.fillRect(0, y, 3, end - y);
            g.fillRect(w - 7, y, 3, end - y);
            g.fillRect(0, end - 2, w - 4, 2);
        }
        int n = lines.size();
        int vis = visible();
        if (n > vis) {
            int listH = h - box;
            int barH = Math.max(8, listH * vis / n);
            g.setColor(Prefs.colour(Prefs.FAINT));
            g.fillRect(w - 3, (listH - barH) * top / maxTop(), 3, barH);
        }
        paintBox(g, w, h);
        Perf.add(Perf.DRAW, started);
    }

    /** A white triangle on a dark disc. */
    static void playSign(Graphics g, int x, int y, int r) {
        g.setColor(0xFFFFFF);
        g.fillArc(x - r - 1, y - r - 1, 2 * r + 3, 2 * r + 3, 0, 360);
        g.setColor(0x202020);
        g.fillArc(x - r, y - r, 2 * r + 1, 2 * r + 1, 0, 360);
        g.setColor(0xFFFFFF);
        int side = r / 2 + 1;
        g.fillTriangle(x - side / 2, y - side, x - side / 2, y + side, x + side, y);
    }

    // ---------------------------------------------------------- keys

    void pressed(int key) {
        if (key == Typing.CLEAR && chat.draft.length() == 0 && chat.reply != null) {
            setReply(null);
            return;
        }
        if (!chat.sending) {
            boolean atEnd = top >= maxTop();
            if (typing.press(key, System.currentTimeMillis())) {
                typed(atEnd);
                app.repaintLater(this);      // shows the cursor again after the pause
                return;
            }
        }
        boolean text = chat.draft.length() > 0;
        int action = key > 0 ? 0 : ChatList.action(this, key);   // digits only type
        if (action == FIRE) {
            if (text) {
                typing.finish();
                app.sendText(this);
            } else if (current() != null) {
                if (selected.photo != null && selected.photo.video) {
                    app.showVideo(this);
                } else if (selected.photo != null) {
                    app.showPhoto(this);
                } else {
                    app.showActions(this, false);
                }
            } else {
                app.write(this);
            }
        } else if (action == UP) {
            if (top == 0 && loaded) {
                app.loadOlder(this);
            }
            step(true);
        } else if (action == DOWN) {
            step(false);
        } else if (action == LEFT || action == RIGHT) {
            int way = action == LEFT ? -1 : 1;
            if (text) {
                typing.move(way);
                typed(top >= maxTop());
            } else {
                scroll(way * (visible() - 1));
            }
        }
    }

    void repeated(int key) {
        if (key >= '0' && key <= '9') {
            typing.hold(key);
            typed(top >= maxTop());
        } else if (key == Typing.CLEAR) {
            pressed(key);
        } else if (key < 0) {
            int action = ChatList.action(this, key);
            if (action == UP || action == DOWN) {
                scroll(action == UP ? -3 : 3);
            } else if (action != FIRE) {
                pressed(key);
            }
        }
    }

    private void scroll(int by) {
        goingUp = by == 0 ? goingUp : by < 0;
        top = Math.max(0, Math.min(top + by, maxTop()));
        repaint();
        app.loadPhotos(this);
    }

    protected void showNotify() {
        app.markRead(this, true);
    }
}

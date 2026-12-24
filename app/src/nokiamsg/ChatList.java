package nokiamsg;

import java.util.Vector;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

final class ChatList extends Screen {
    private static final int PAD = 3;
    private final App app;
    private Vector chats = new Vector();   // of Chat, newest first
    private Chat selected;
    private int top;
    private int rows = 1;                  // that fit on the screen
    private String status = "";

    ChatList(App app) {
        this.app = app;
    }

    String head() {
        return "Chats";
    }

    void setChats(Vector sorted) {
        chats = sorted;
        if (selected == null || chats.indexOf(selected) < 0) {
            selected = chats.size() > 0 ? (Chat) chats.elementAt(0) : null;
        }
        repaint();
    }

    static int listPictureSize() {
        return 2 * Prefs.font(true).getHeight() - 1;
    }

    /** The next chat on the screen whose profile picture has to be loaded, or null. */
    Chat wanted() {
        for (int i = top; i < chats.size() && i < top + rows; i++) {
            Chat c = (Chat) chats.elementAt(i);
            if (!c.tried && c.pictureId.length() > 0) {
                return c;
            }
        }
        return null;
    }

    void setStatus(String s) {
        status = s;
        repaint();
    }

    Chat selected() {
        return selected;
    }

    void draw(Graphics g, int w, int h) {
        Font plain = Prefs.font(false);
        Font bold = Prefs.font(true);
        int line = bold.getHeight();
        int rowH = 2 * line + 2 * PAD;
        int x = 2 * line + 3 * PAD;          // of the texts, behind the picture
        g.setColor(Prefs.colour(Prefs.BACK));
        g.fillRect(0, 0, w, h);
        int listH = status.length() > 0 ? h - line - 2 : h;
        rows = Math.max(1, listH / rowH);
        int sel = Math.max(0, chats.indexOf(selected));
        top = Math.max(0, Math.min(Math.min(top, sel), chats.size() - 1));
        if (sel >= top + rows) {
            top = sel - rows + 1;
        }
        for (int i = top; i < chats.size() && (i - top) * rowH < listH; i++) {
            Chat c = (Chat) chats.elementAt(i);
            int y = (i - top) * rowH;
            boolean on = c == selected;
            if (on) {
                g.setColor(Prefs.colour(Prefs.ACCENT));
                g.fillRect(0, y, w, rowH);
            }
            paintPicture(g, c, c.picture, PAD, y + PAD, listPictureSize());
            String time = c.when;
            int timeW = Text.width(plain, time);
            g.setFont(plain);
            g.setColor(on ? 0xFFFFFF : Prefs.colour(Prefs.FAINT));
            g.drawString(time, w - PAD, y + PAD, Graphics.TOP | Graphics.RIGHT);
            g.drawString(Text.fit(plain, c.last, w - x - PAD), x, y + PAD + line, Graphics.TOP | Graphics.LEFT);
            Font f = c.unread > 0 ? bold : plain;
            g.setFont(f);
            g.setColor(on ? 0xFFFFFF : c.unread > 0 ? Prefs.colour(Prefs.ACCENT) : Prefs.colour(Prefs.TEXT));
            String name = c.unread > 0 ? "(" + c.unread + ") " + c.name : c.name;
            g.drawString(Text.fit(f, name, w - x - timeW - 4 * PAD), x, y + PAD, Graphics.TOP | Graphics.LEFT);
            g.setColor(Prefs.colour(Prefs.LINE));
            g.drawLine(0, y + rowH - 1, w, y + rowH - 1);
        }
        if (status.length() > 0) {
            statusBar(g, plain, status, w, h);
        }
        app.loadPictures();
    }

    static void statusBar(Graphics g, Font f, String s, int w, int h) {
        int barH = f.getHeight() + 2;
        g.setColor(Prefs.colour(Prefs.NOTICE));
        g.fillRect(0, h - barH, w, barH);
        g.setColor(Prefs.colour(Prefs.NOTICE_TEXT));
        g.setFont(f);
        g.drawString(Text.fit(f, s, w - 4), 2, h - barH + 1, Graphics.TOP | Graphics.LEFT);
    }

    void pressed(int key) {
        int action = action(this, key);
        int i = chats.indexOf(selected);
        if (i < 0) {
            return;
        }
        if (action == FIRE) {
            app.open(selected);
        } else if (action == UP) {
            select(i == 0 ? chats.size() - 1 : i - 1);
        } else if (action == DOWN) {
            select(i == chats.size() - 1 ? 0 : i + 1);
        }
    }

    private void select(int i) {
        selected = (Chat) chats.elementAt(i);
        repaint();
    }

    static int action(Canvas c, int key) {
        try {
            return c.getGameAction(key);
        } catch (IllegalArgumentException e) {
            return 0;                       // some keys have no meaning here
        }
    }
}

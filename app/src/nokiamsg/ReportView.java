package nokiamsg;

import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/** The speed report as a table in small letters, so that it fits on one screen. */
final class ReportView extends Screen {
    private final Font font = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_SMALL);
    private final Vector rows;               // of String[]: one text, or a name and three numbers
    private int top;

    ReportView(Vector rows) {
        this.rows = rows;
    }

    String head() {
        return "Speed report";
    }

    private int visible() {
        return Math.max(1, high() / font.getHeight());
    }

    void draw(Graphics g, int w, int h) {
        int lineH = font.getHeight();
        g.setColor(Prefs.colour(Prefs.BACK));
        g.fillRect(0, 0, w, high());
        g.setColor(Prefs.colour(Prefs.TEXT));
        g.setFont(font);
        for (int i = top; i < rows.size() && i < top + visible(); i++) {
            String[] row = (String[]) rows.elementAt(i);
            int y = (i - top) * lineH;
            g.drawString(row[0], 2, y, Graphics.TOP | Graphics.LEFT);
            for (int k = 1; k < row.length; k++) {
                g.drawString(row[k], w * (43 + 19 * k) / 100 - 2, y, Graphics.TOP | Graphics.RIGHT);
            }
        }
    }

    void pressed(int key) {
        int action = ChatList.action(this, key);
        top += action == DOWN ? 3 : action == UP ? -3 : 0;
        top = Math.max(0, Math.min(top, rows.size() - visible()));
        repaint();
    }

    void repeated(int key) {
        pressed(key);
    }
}

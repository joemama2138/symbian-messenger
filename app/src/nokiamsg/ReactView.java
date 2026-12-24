package nokiamsg;

import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/** Actions for one message: reply, or choose a reaction. Also lists who reacted. */
final class ReactView extends Screen {
    private static final int COLUMNS = 6;
    private final App app;
    final Msg msg;
    private int selected;                    // 0 = reply, then the emoji, or UNSEND
    private static final int UNSEND = -1;

    ReactView(App app, Msg msg, boolean react) {
        this.app = app;
        this.msg = msg;
        selected = react ? 1 : 0;
    }

    String head() {
        return "Message";
    }

    void draw(Graphics g, int w, int h) {
        Font f = Prefs.font(false);
        int lineH = f.getHeight();
        g.setColor(Prefs.colour(Prefs.BACK));
        g.fillRect(0, 0, w, h);
        g.setFont(f);
        g.setColor(Prefs.colour(Prefs.FAINT));
        String text = msg.photo != null && msg.text.length() == 0 ? "[photo]" : msg.text.replace('\n', ' ');
        g.drawString(Text.fit(f, msg.who() + ": " + text, w - 8), 4, 2, Graphics.TOP | Graphics.LEFT);
        int y = lineH + 6;
        boolean own = msg.kind == 'o';
        button(g, f, "Reply", selected == 0, 4, y, own ? w / 2 - 6 : w - 8, lineH);
        if (own) {
            button(g, f, "Unsend", selected == UNSEND, w / 2 + 2, y, w / 2 - 6, lineH);
        }
        y += lineH + 10;
        int rows = (Emoji.PICK + COLUMNS - 1) / COLUMNS;
        int cw = w / COLUMNS;
        int ch = Math.min(Emoji.LARGE + 10, Math.max(Emoji.LARGE + 4, (h - y - lineH) / rows));
        for (int i = 0; i < Emoji.PICK; i++) {
            int x = i % COLUMNS * cw;
            int cy = y + i / COLUMNS * ch;
            if (i + 1 == selected) {
                g.setColor(Prefs.colour(Prefs.ACCENT));
                g.fillRect(x, cy, cw, ch);
            }
            if (mine(Emoji.code(i)) || i + 1 == selected) {
                g.setColor(Prefs.colour(mine(Emoji.code(i)) ? Prefs.OUTGOING : Prefs.BACK));
                g.fillRect(x + 3, cy + 3, cw - 6, ch - 6);
            }
            g.setColor(Prefs.colour(Prefs.TEXT));
            Emoji.draw(g, Emoji.code(i), x + (cw - Emoji.LARGE) / 2, cy + (ch - Emoji.LARGE) / 2, true);
        }
        y += rows * ch + 4;
        if (selected > 0 && mine(Emoji.code(selected - 1))) {
            ChatList.statusBar(g, f, "Press again to remove it", w, h);
            h -= lineH + 2;
        }
        for (int i = 0; i < msg.reactions.length && y + lineH <= h; i++) {
            Emoji.Reaction r = msg.reactions[i];
            g.setColor(Prefs.colour(Prefs.TEXT));
            Emoji.draw(g, r.code, 4, y + (lineH - Emoji.SMALL) / 2, false);
            g.drawString(Text.fit(f, r.names, w - Emoji.SMALL - 12), Emoji.SMALL + 8, y,
                    Graphics.TOP | Graphics.LEFT);
            y += Math.max(lineH, Emoji.SMALL + 1);
        }
    }

    private static void button(Graphics g, Font f, String s, boolean on, int x, int y, int w,
            int lineH) {
        g.setColor(Prefs.colour(on ? Prefs.ACCENT : Prefs.INCOMING));
        g.fillRect(x, y, w, lineH + 6);
        g.setColor(on ? 0xFFFFFF : Prefs.colour(Prefs.TEXT));
        g.drawString(s, x + w / 2, y + 3, Graphics.TOP | Graphics.HCENTER);
    }

    private boolean mine(String code) {
        for (int i = 0; i < msg.reactions.length; i++) {
            if (msg.reactions[i].mine && msg.reactions[i].code.equals(code)) {
                return true;
            }
        }
        return false;
    }

    void pressed(int key) {
        int action = ChatList.action(this, key);
        if (action == FIRE) {
            if (selected == 0) {
                app.reply(msg);
            } else if (selected == UNSEND) {
                app.askUnsend(msg);
            } else {
                String code = Emoji.code(selected - 1);
                app.react(msg, mine(code) ? "" : code);
            }
            return;
        }
        if (selected == UNSEND) {
            selected = action == DOWN ? COLUMNS / 2 + 1 : action == LEFT ? 0 : UNSEND;
        } else if (selected == 0) {
            selected = action == DOWN ? 1 : action != RIGHT ? 0 : msg.kind == 'o' ? UNSEND : 1;
        } else if (action == UP) {
            selected = Math.max(0, selected - COLUMNS);
        } else if (action == DOWN) {
            selected = selected + COLUMNS <= Emoji.PICK ? selected + COLUMNS : selected;
        } else if (action == LEFT) {
            selected--;
        } else if (action == RIGHT) {
            selected = Math.min(Emoji.PICK, selected + 1);
        }
        repaint();
    }
}

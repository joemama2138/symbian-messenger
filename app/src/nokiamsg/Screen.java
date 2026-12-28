package nokiamsg;

import java.util.Vector;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * A canvas on the whole display. The phone shows no title and no key labels then,
 * so this draws both in the colours of the app, and the menu of the left key too.
 * Commands stay here: the phone would put its own menu on the softkeys otherwise.
 */
abstract class Screen extends Canvas {
    private static final int LEFT_KEY = -6;
    private static final int RIGHT_KEY = -7;
    private static final int PAD = 3;

    private final Vector commands = new Vector();   // in the order of their priority
    private CommandListener listener;
    private boolean open;                    // the menu
    private int chosen;
    private int first;                       // topmost entry on the screen
    private String clock = "";               // as it was painted, like the battery
    private int battery = -1;

    Screen() {
        setFullScreenMode(true);
    }

    // ---------------------------------------------------------- for the screens

    /** Room at the left of the top bar, where the phone paints its mobile data icon over the app. */
    private static final int INDICATOR = 20;

    /** Paints everything between the two bars. */
    abstract void draw(Graphics g, int w, int h);

    abstract void pressed(int key);

    void repeated(int key) {
        if (ChatList.action(this, key) != FIRE) {
            pressed(key);
        }
    }

    /** The text in the top bar, or null for no bar. */
    abstract String head();

    /** The chat whose picture belongs into the top bar, or null. */
    Chat chat() {
        return null;
    }

    /** Height without the bars. */
    final int high() {
        return Math.max(1, getHeight() - headHeight() - (foot() ? footHeight() : 0));
    }

    static int barHeight() {
        return Prefs.font(true).getHeight() + 2 * PAD;
    }

    /** Side of the square picture in the top bar. */
    static int pictureSize() {
        return barHeight() - 4;
    }

    private int headHeight() {
        return head() == null ? 0 : barHeight();
    }

    /** False when nothing may be painted over the screen, not even the busy bar. */
    boolean bar() {
        return true;
    }

    /** False on a screen that needs the place of the key labels. The keys work anyway. */
    boolean foot() {
        return true;
    }

    static int footHeight() {
        return Prefs.font(false).getHeight() + 2;
    }

    final void repaintBusy() {
        if (!bar()) {
            return;
        }
        repaint(0, headHeight(), getWidth(), Busy.HEIGHT);
    }

    final void repaintClock() {
        if (head() != null && (battery != Battery.level() || !clock.equals(Clock.now()))) {
            repaint(0, 0, getWidth(), headHeight());
        }
    }

    // ---------------------------------------------------------- commands

    public void addCommand(Command c) {
        if (commands.indexOf(c) >= 0) {
            return;
        }
        int i = 0;
        while (i < commands.size() && ((Command) commands.elementAt(i)).getPriority() <= c.getPriority()) {
            i++;
        }
        commands.insertElementAt(c, i);
        repaint();
    }

    public void removeCommand(Command c) {
        commands.removeElement(c);
        repaint();
    }

    public void setCommandListener(CommandListener l) {
        listener = l;
    }

    private static boolean leaves(Command c) {
        int type = c.getCommandType();
        return type == Command.BACK || type == Command.EXIT || type == Command.CANCEL;
    }

    /** The command of the right key, or null. */
    private Command right() {
        for (int i = 0; i < commands.size(); i++) {
            if (leaves((Command) commands.elementAt(i))) {
                return (Command) commands.elementAt(i);
            }
        }
        return null;
    }

    /** The commands of the left key. */
    private Vector left() {
        Vector v = new Vector();
        for (int i = 0; i < commands.size(); i++) {
            if (!leaves((Command) commands.elementAt(i))) {
                v.addElement(commands.elementAt(i));
            }
        }
        return v;
    }

    private void run(Command c) {
        open = false;
        repaint();
        if (c != null && listener != null) {
            listener.commandAction(c, this);
        }
    }

    // ---------------------------------------------------------- keys

    /** Opens the menu like the left key. */
    final void openMenu() {
        keyPressed(LEFT_KEY);
    }

    protected final void keyPressed(int key) {
        Vector menu = left();
        if (key == RIGHT_KEY) {
            run(open ? null : right());
        } else if (key == LEFT_KEY) {
            if (open || menu.size() == 1) {
                run((Command) menu.elementAt(open ? chosen : 0));
            } else if (menu.size() > 0) {
                open = true;
                chosen = 0;
                first = 0;
                repaint();
            }
        } else if (!open) {
            pressed(key);
        } else if (key > '0' && key <= '9') {
            if (key - '1' < menu.size()) {
                run((Command) menu.elementAt(key - '1'));
            }
        } else {
            int action = ChatList.action(this, key);
            if (action == FIRE) {
                run((Command) menu.elementAt(chosen));
            } else if (action == UP || action == DOWN) {
                chosen = (chosen + (action == UP ? menu.size() - 1 : 1)) % menu.size();
                repaint();
            }
        }
    }

    protected final void keyRepeated(int key) {
        if (key == LEFT_KEY || key == RIGHT_KEY) {
            return;
        }
        if (!open) {
            repeated(key);
        } else if (ChatList.action(this, key) != FIRE) {
            keyPressed(key);
        }
    }

    protected void hideNotify() {
        open = false;
    }

    // ---------------------------------------------------------- painting

    protected final void paint(Graphics g) {
        int w = getWidth();
        int all = getHeight();
        int top = headHeight();
        int h = high();
        int clipY = g.getClipY();
        int clipEnd = clipY + g.getClipHeight();
        if (clipEnd > top) {
            g.translate(0, top);
            if (!open && bar() && clipY >= top && Busy.paint(g, w)) {
                g.translate(0, -top);
                return;
            }
            g.clipRect(0, 0, w, h);
            draw(g, w, h);
            if (bar()) {
                Busy.draw(g, w);
            }
            g.translate(0, -top);
            g.setClip(0, clipY, w, clipEnd - clipY);
        }
        if (top > 0 && clipY < top) {
            paintHead(g, w, top);
        }
        if (foot() && clipEnd > top + h) {
            Vector menu = left();
            Command right = right();
            Font f = Prefs.font(false);
            int y = all - footHeight();
            g.setColor(Prefs.colour(Prefs.HEAD));
            g.fillRect(0, y, w, all - y);
            g.setColor(0xFFFFFF);
            g.setFont(f);
            g.drawString(open ? "Select" : menu.size() == 0 ? "" : menu.size() > 1 ? "Menu"
                    : ((Command) menu.elementAt(0)).getLabel(), PAD, y + 1, Graphics.TOP | Graphics.LEFT);
            g.drawString(open ? "Close" : right == null ? "" : right.getLabel(), w - PAD, y + 1,
                    Graphics.TOP | Graphics.RIGHT);
        }
        if (open) {
            paintMenu(g, w, all - footHeight());
        }
    }

    private void paintHead(Graphics g, int w, int h) {
        Font bold = Prefs.font(true);
        Font plain = Prefs.font(false);
        g.setColor(Prefs.colour(Prefs.HEAD));
        g.fillRect(0, 0, w, h);
        int x = INDICATOR + 2 * PAD;
        Chat c = chat();
        if (c != null) {
            paintPicture(g, c, c.small, INDICATOR + 2, 2, pictureSize());
            x += pictureSize();
        }
        clock = Clock.now();
        battery = Battery.level();
        int right = w - PAD - Text.width(plain, clock) - 2 - Battery.width();   // left end of battery and clock
        Battery.draw(g, plain, right, PAD);
        g.setColor(0xFFFFFF);
        g.setFont(plain);
        g.drawString(clock, w - PAD, PAD, Graphics.TOP | Graphics.RIGHT);
        g.setFont(bold);
        g.drawString(Text.fit(bold, head(), right - x - PAD), x, PAD,
                Graphics.TOP | Graphics.LEFT);
    }

    /** The profile picture, or the first letter of the name on a coloured square. */
    static void paintPicture(Graphics g, Chat c, Image picture, int x, int y, int size) {
        if (picture != null) {
            g.drawImage(picture, x + (size - picture.getWidth()) / 2, y + (size - picture.getHeight()) / 2,
                    Graphics.TOP | Graphics.LEFT);
            return;
        }
        Font bold = Prefs.font(true);
        g.setColor(Prefs.LETTERS[Math.abs(c.name.hashCode() % Prefs.LETTERS.length)]);
        g.fillRect(x, y, size, size);
        g.setColor(0xFFFFFF);
        g.setFont(bold);
        if (c.name.length() > 0) {
            g.drawString(c.name.substring(0, 1).toUpperCase(), x + size / 2, y + (size - bold.getHeight()) / 2,
                    Graphics.TOP | Graphics.HCENTER);
        }
    }

    private void paintMenu(Graphics g, int w, int bottom) {
        Vector menu = left();
        Font f = Prefs.font(false);
        int rowH = f.getHeight() + 2 * PAD;
        int rows = Math.min(menu.size(), Math.max(1, (bottom - 4) / rowH));
        first = Math.max(chosen - rows + 1, Math.min(first, chosen));
        int wide = w / 2;
        for (int i = 0; i < menu.size(); i++) {
            wide = Math.max(wide, Text.width(f, label(menu, i)) + 4 * PAD);
        }
        wide = Math.min(wide, w);
        int y = bottom - rows * rowH - 4;
        g.setColor(Prefs.colour(Prefs.HEAD));
        g.fillRect(0, y, wide, rows * rowH + 4);
        g.setColor(Prefs.colour(Prefs.BACK));
        g.fillRect(2, y + 2, wide - 4, rows * rowH);
        g.setFont(f);
        for (int i = 0; i < rows; i++) {
            boolean on = first + i == chosen;
            if (on) {
                g.setColor(Prefs.colour(Prefs.ACCENT));
                g.fillRect(2, y + 2 + i * rowH, wide - 4, rowH);
            }
            g.setColor(on ? 0xFFFFFF : Prefs.colour(Prefs.TEXT));
            g.drawString(label(menu, first + i), 2 * PAD, y + 2 + i * rowH + PAD, Graphics.TOP | Graphics.LEFT);
        }
    }

    private static String label(Vector menu, int i) {
        return (i + 1) + "  " + ((Command) menu.elementAt(i)).getLabel();
    }
}

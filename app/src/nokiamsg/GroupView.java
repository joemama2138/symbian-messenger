package nokiamsg;

import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/** The settings of a group: what can be changed, and below it the people. */
final class GroupView extends Screen {
    static final int NAME = 0;
    static final int PHOTO = 1;
    static final int ADD = 2;
    static final int LEAVE = 3;
    private static final int ACTIONS = 4;
    private static final String[] TITLES = {"Rename group", "Change photo", "Add people", "Leave group"};
    private static final int PAD = 3;

    final Chat chat;
    private final App app;
    private Vector members = new Vector();   // of Chat, yourself first
    private int selected;
    private int top;
    private int fits = 1;
    private String status = "Loading...";

    GroupView(App app, Chat chat) {
        this.app = app;
        this.chat = chat;
        offer();
    }

    String head() {
        return chat.name;
    }

    Chat chat() {
        return chat;
    }

    void setMembers(Vector people) {
        Chat before = member();
        members = people;
        selected = Math.min(selected, ACTIONS + members.size() - 1);
        for (int i = 0; before != null && i < members.size(); i++) {
            if (((Chat) members.elementAt(i)).person.equals(before.person)) {
                selected = ACTIONS + i;      // the order changes with the admins
            }
        }
        offer();
        repaint();
    }

    Vector members() {
        return members;
    }

    void setStatus(String s) {
        status = s;
        repaint();
    }

    /** The selected person, or null on the rows above. */
    Chat member() {
        int i = selected - ACTIONS;
        return i < 0 || i >= members.size() ? null : (Chat) members.elementAt(i);
    }

    static boolean isMe(Chat c) {
        return c.person.equals("me");
    }

    /** The next person on the screen whose picture has to be loaded, or null. */
    Chat wanted() {
        for (int i = Math.max(top, ACTIONS); i < ACTIONS + members.size() && i < top + fits; i++) {
            Chat c = (Chat) members.elementAt(i - ACTIONS);
            if (!c.tried && c.pictureId.length() > 0) {
                return c;
            }
        }
        return null;
    }

    /** Fills the menu of the left key with what fits the selected row. */
    private void offer() {
        removeCommand(app.select);
        removeCommand(app.removeMember);
        Chat c = member();
        if (selected < ACTIONS) {
            addCommand(app.select);
        } else if (c != null && !isMe(c)) {
            addCommand(app.removeMember);
        }
    }

    void draw(Graphics g, int w, int h) {
        Font plain = Prefs.font(false);
        int line = Prefs.font(true).getHeight();
        int rowH = 2 * line + 2 * PAD;
        int listH = h - (status.length() > 0 ? line + 2 : 0);
        fits = Math.max(1, listH / rowH);
        top = Math.max(selected - fits + 1, Math.min(top, selected));
        g.setColor(Prefs.colour(Prefs.BACK));
        g.fillRect(0, 0, w, h);
        for (int i = top; i < ACTIONS + members.size() && (i - top) * rowH < listH; i++) {
            int y = (i - top) * rowH;
            boolean on = i == selected;
            People.back(g, y, w, rowH, on);
            if (i < ACTIONS) {
                People.lines(g, TITLES[i], i == NAME ? chat.name : i == PHOTO ? "From the pictures on this phone"
                        : i == LEAVE ? "Its messages stop coming" : members.size() == 0 ? "" : members.size() + " people in the group", 2 * PAD, y, w, on);
            } else {
                Chat c = (Chat) members.elementAt(i - ACTIONS);
                int size = ChatList.listPictureSize();
                paintPicture(g, c, c.picture, PAD, y + PAD, size);
                People.lines(g, c.name, c.admin ? "Admin" : "Member", size + 3 * PAD, y, w - PAD, on);
            }
        }
        if (status.length() > 0) {
            ChatList.statusBar(g, plain, status, w, h);
        }
        app.loadPictures();
    }

    void pressed(int key) {
        int action = ChatList.action(this, key);
        int n = ACTIONS + members.size();
        if (action == UP || action == DOWN) {
            selected = (selected + (action == UP ? n - 1 : 1)) % n;
            offer();
        } else if (action == FIRE) {
            choose();
        }
        repaint();
    }

    void choose() {
        if (selected < ACTIONS) {
            app.groupAction(this, selected);
        } else if (member() != null && !isMe(member())) {
            openMenu();
        }
    }
}

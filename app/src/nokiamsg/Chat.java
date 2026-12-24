package nokiamsg;

import java.util.Hashtable;
import javax.microedition.lcdui.Image;

/** One line of the chat list. The same object is kept while the app runs. */
final class Chat {
    final String id;          // "" for a person without a chat
    String person;            // Messenger id, only when this stands for a person to choose
    boolean admin;            // of the group whose people are shown
    int unread;
    long time;
    String when = "";        // the time as shown in the list
    String name = "";
    String last = "";
    boolean group;
    String pictureId = "";    // of the profile picture, "" if there is none
    Image picture;            // for the list, null until loaded
    Image small;              // for the top bar
    boolean tried;            // to load the picture
    private final Hashtable colours = new Hashtable();   // sender to Integer

    String draft = "";        // text typed but not delivered yet
    String sendId;            // id of the last failed send, for a safe repeat
    String sendText;
    Msg reply;                // the message the draft answers, or null
    boolean sending;
    String videoStatus = "";  // while a video is on its way
    String lastRead;          // newest message already reported as read

    Chat(String id) {
        this.id = id;
    }

    void update(String[] row) {
        unread = Net.number(row, 1);
        time = Net.number(row, 2);
        when = Clock.when(time);
        name = Net.field(row, 3);
        last = Net.field(row, 4);
        group = Net.field(row, 5).equals("g");
        String id = Net.field(row, 6);
        if (!id.equals(pictureId)) {
            pictureId = id;
            forgetPicture();
        }
    }

    void forgetPicture() {
        picture = null;
        small = null;
        tried = false;
    }

    /** A colour for the name, another one for each person while there are enough. */
    int colour(String sender) {
        Integer known = (Integer) colours.get(sender);
        if (known == null) {
            int n = Prefs.LETTERS.length;
            int i = Math.abs(sender.hashCode() % n);
            for (int k = 0; k < n && colours.contains(new Integer(i)); k++) {
                i = (i + 1) % n;
            }
            known = new Integer(i);
            colours.put(sender, known);
        }
        return Prefs.person(known.intValue());
    }
}

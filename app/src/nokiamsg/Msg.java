package nokiamsg;

final class Msg {
    final String id;
    final char kind;          // i = incoming, o = sent by me, s = bridge notice
    final long time;
    final String sender;
    final String text;
    Photo photo;              // null for a message without a picture

    final String replyTo;     // sender of the message this one answers, or ""
    final String replyText;
    final Emoji.Reaction[] reactions;
    String head;              // the name, and the wrapped lines below; null until measured
    String when;
    String quote;
    String[] body;
    int measured;             // width of the screen that body and quote are for
    int first;                // place in the lines of the chat view
    int rows;

    Msg(String[] row) {
        id = Net.field(row, 0);
        String k = Net.field(row, 1);
        kind = k.length() == 0 ? 'i' : k.charAt(0);
        time = Net.number(row, 2);
        sender = Net.field(row, 3);
        String shows = Net.field(row, 5);
        photo = shows.equals("p") || shows.equals("v") ? new Photo(this) : null;
        if (photo != null) {
            photo.video = shows.equals("v");
        }
        String t = Net.field(row, 4).replace('\t', ' ');
        if (photo != null && t.startsWith("[") && t.indexOf(']') > 0) {
            t = t.substring(t.indexOf(']') + 1).trim();   // the picture replaces its label
        }
        text = t;
        replyTo = Net.field(row, 6);
        replyText = Net.field(row, 7);
        reactions = Emoji.Reaction.parse(Net.field(row, 8));
    }

    /** What to call the picture of this message. */
    String thing() {
        return photo != null && photo.video ? "video" : "photo";
    }

    String who() {
        return kind == 'o' ? "Me" : kind == 's' ? "Bridge" : sender;
    }
}

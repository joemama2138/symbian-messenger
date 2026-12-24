package nokiamsg;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import javax.microedition.lcdui.Font;
import javax.microedition.rms.RecordStore;

/** The user's choices from the settings menu, and the colours and fonts they lead to. */
final class Prefs {
    static final String[] THEMES = {"Blue", "Green", "Pink", "Dark"};
    // background, text, faint text, incoming, outgoing, accent, line, notice, notice text
    private static final int[][] COLOURS = {
        {0xFFFFFF, 0x000000, 0x777777, 0xE8E8E8, 0xC8E0FF, 0x2060B0, 0xDDDDDD, 0xFFF0B0, 0x000000},
        {0xFFFFFF, 0x000000, 0x777777, 0xE8E8E8, 0xCDEFC8, 0x2A7D2E, 0xDDDDDD, 0xFFF0B0, 0x000000},
        {0xFFFFFF, 0x000000, 0x777777, 0xF0E8EC, 0xFFD0E2, 0xB8306A, 0xDDDDDD, 0xFFF0B0, 0x000000},
        {0x15181C, 0xF0F0F0, 0x9AA0A6, 0x2B3036, 0x1F4A7A, 0x3F86D8, 0x33383E, 0x5A4A10, 0xFFFFFF},
    };
    static final int BACK = 0;
    static final int TEXT = 1;
    static final int FAINT = 2;
    static final int INCOMING = 3;
    static final int OUTGOING = 4;
    static final int ACCENT = 5;
    static final int LINE = 6;
    static final int NOTICE = 7;
    static final int NOTICE_TEXT = 8;
    static final int HEAD = 9;               // the bars, a darker accent

    /** Behind the first letter of a chat without a picture. White is readable on all. */
    static final int[] LETTERS = {0xC62828, 0x1565C0, 0x2E7D32, 0x8E24AA, 0xB85000, 0x00838F, 0x6D4C41, 0xAD1457};
    private static final int[] LIGHT = {0xFF8A80, 0x82B1FF, 0x8BE08F, 0xE1A0F0, 0xFFB066, 0x6FDCE6, 0xD7B8A8, 0xFF9EC4};

    private static final String STORE = "prefs";
    private static final int COUNT = 8;

    // Every setting is the index of a choice; 0 is the default.
    static int theme;
    static int textSize;      // small, medium, large
    static int photos;        // small, large
    static int alert;         // sound and vibration, sound, vibration, none
    static int seen;          // report as read: yes, no
    static int language;      // T9: Polish and English, Polish, English
    static int multitap;      // 0 = T9 on, 1 = off
    static int names;         // in group chats: each person's own colour, one colour

    private static final Font[] FONTS = new Font[6];   // plain and bold for each text size

    private Prefs() {
    }

    static int colour(int what) {
        if (what == HEAD && theme == THEMES.length - 1) {
            return 0x1A3350;                 // quiet next to the dark background
        }
        if (what == HEAD) {
            int a = COLOURS[theme][ACCENT];
            return (a >> 1 & 0x7F7F7F) + (a >> 2 & 0x3F3F3F);
        }
        return COLOURS[theme][what];
    }

    /** The colour for a person's name, readable on the background. */
    static int person(int i) {
        return theme == THEMES.length - 1 ? LIGHT[i] : LETTERS[i];
    }

    static Font font(boolean bold) {
        int size = textSize == 0 ? Font.SIZE_SMALL : textSize == 1 ? Font.SIZE_MEDIUM : Font.SIZE_LARGE;
        int i = textSize * 2 + (bold ? 1 : 0);
        if (FONTS[i] == null) {              // the same object each time, its widths are kept
            FONTS[i] = Font.getFont(Font.FACE_PROPORTIONAL, bold ? Font.STYLE_BOLD : Font.STYLE_PLAIN, size);
        }
        return FONTS[i];
    }

    static void load() {
        try {
            byte[] b = readStore(STORE);
            if (b != null && b.length >= COUNT) {
                theme = b[0] % THEMES.length;
                textSize = b[1] % 3;
                photos = b[2] % 2;
                alert = b[4] % 4;
                seen = b[5] % 2;
                language = b[6] % 3;
                multitap = b[7] % 2;
                names = b.length > COUNT ? b[8] % 2 : 0;   // new in version 0.7
            }
        } catch (Exception e) {
            reset();
        }
    }

    static void save() {
        try {
            writeStore(STORE, new byte[] {(byte) theme, (byte) textSize, (byte) photos,
                0 /* was a setting once */, (byte) alert, (byte) seen, (byte) language, (byte) multitap,
                (byte) names});
        } catch (Exception e) {
            // the choice still holds until the app is closed
        }
    }

    static void reset() {
        theme = 0;
        textSize = 0;
        photos = 0;
        alert = 0;
        seen = 0;
        language = 0;
        multitap = 0;
        names = 0;
    }

    // ---------------------------------------------------------- stores with one record

    static byte[] readStore(String name) throws Exception {
        RecordStore rs = RecordStore.openRecordStore(name, true);
        try {
            return rs.getNumRecords() == 0 ? null : rs.getRecord(1);
        } finally {
            rs.closeRecordStore();
        }
    }

    static void writeStore(String name, byte[] b) throws Exception {
        RecordStore rs = RecordStore.openRecordStore(name, true);
        try {
            if (rs.getNumRecords() == 0) {
                rs.addRecord(b, 0, b.length);
            } else {
                rs.setRecord(1, b, 0, b.length);
            }
        } finally {
            rs.closeRecordStore();
        }
    }

    static void deleteStore(String name) {
        try {
            RecordStore.deleteRecordStore(name);
        } catch (Exception e) {
            // it did not exist
        }
    }

    static byte[] strings(String[] s) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(s.length);
        for (int i = 0; i < s.length; i++) {
            out.writeUTF(s[i]);
        }
        return bytes.toByteArray();
    }

    static String[] strings(byte[] b) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(b));
        String[] s = new String[in.readShort()];
        for (int i = 0; i < s.length; i++) {
            s[i] = in.readUTF();
        }
        return s;
    }
}

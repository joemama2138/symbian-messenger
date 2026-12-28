package nokiamsg;

import java.util.Hashtable;
import java.util.Random;
import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;
import javax.microedition.lcdui.Alert;
import javax.microedition.lcdui.AlertType;
import javax.microedition.lcdui.Choice;
import javax.microedition.lcdui.ChoiceGroup;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.List;
import javax.microedition.lcdui.TextBox;
import javax.microedition.lcdui.TextField;
import javax.microedition.lcdui.Ticker;
import javax.microedition.midlet.MIDlet;

/**
 * Messenger client for the nokiagw gateway. Network work runs in Task threads
 * and in one Poller; everything on the screen changes on the UI thread only.
 */
public final class App extends MIDlet implements CommandListener {
    private static final String STORE = "settings";
    private static final int PAGE = 20;

    private final Command exit = new Command("Exit", Command.EXIT, 9);
    private final Command back = new Command("Back", Command.BACK, 1);
    private final Command openChat = new Command("Open", Command.SCREEN, 1);
    private final Command refresh = new Command("Refresh", Command.SCREEN, 4);
    private final Command newChat = new Command("New chat", Command.SCREEN, 2);
    private final Command newGroup = new Command("New group", Command.SCREEN, 2);
    private final Command createGroup = new Command("Create group", Command.SCREEN, 1);
    private final Command addPeople = new Command("Add to group", Command.SCREEN, 1);
    private final Command groupSettings = new Command("Group settings", Command.SCREEN, 3);
    final Command select = new Command("Select", Command.SCREEN, 1);
    final Command removeMember = new Command("Remove from group", Command.SCREEN, 2);
    private final Command remove = new Command("Remove", Command.OK, 1);
    private final Command use = new Command("Use", Command.OK, 1);
    private final Command create = new Command("Create", Command.OK, 1);
    private final Command settings = new Command("Settings", Command.SCREEN, 5);
    private final Command writeMsg = new Command("Full screen editor", Command.SCREEN, 4);
    private final Command sendTyped = new Command("Send", Command.SCREEN, 2);
    private final Command replyTo = new Command("Reply", Command.SCREEN, 3);
    private final Command reactTo = new Command("React", Command.SCREEN, 3);
    private final Command sendFile = new Command("Send photo or video", Command.SCREEN, 3);
    private final Command realPlayer = new Command("RealPlayer", Command.SCREEN, 1);
    private final Command play = new Command("Play", Command.SCREEN, 2);
    private final Command useFolder = new Command("Use this folder", Command.OK, 1);
    private final Command leave = new Command("Leave", Command.OK, 1);
    private final Command choose = new Command("Choose", Command.SCREEN, 1);
    private final Command folders = new Command("Folders", Command.SCREEN, 2);
    private final Command cancelReply = new Command("Cancel", Command.BACK, 1);
    private final Command unsend = new Command("Unsend", Command.SCREEN, 3);
    private final Command send = new Command("Send", Command.OK, 1);
    private final Command test = new Command("Save and test", Command.OK, 1);
    private final Command save = new Command("Save", Command.OK, 1);
    private final Command delete = new Command("Delete all", Command.OK, 1);
    private final Command cancel = new Command("Cancel", Command.CANCEL, 1);
    private final Command showChats = new Command("Open chats", Command.OK, 1);

    private Display display;
    private String address = "";
    private String key = "";
    private Net net;
    private Poller poller;
    private Hashtable chats = new Hashtable();   // id -> Chat

    private ChatList list;
    private MsgView view;                        // the open chat, or null
    private boolean loading;                     // a request for the open chat is running
    private boolean loadAgain;                   // it changed while that ran
    private boolean loadingOlder;
    private boolean loadingPhoto;
    private boolean loadingPicture;
    private boolean loadingTile;
    private PhotoView photoView;
    private ReactView actions;
    private TimerTask busyTask;
    private TextBox writer;
    private People people;                       // chooses who a new chat is with
    private TextBox groupName;
    private String createId;                     // kept for a safe repeat
    private String createFor = "";               // the people and name it belongs to
    private boolean creating;
    private GroupView groupView;                 // settings of the open chat, or null
    private TextBox newName;
    private Alert confirmRemove;
    private Alert confirmLeave;
    private boolean changing;                    // a change of a group is on its way
    private Gallery gallery;                     // tiles of the usual picture folders
    private boolean loadingPreview;
    private Timer timer;
    private TimerTask blink;
    private List picker;                         // files of one gallery folder
    private String folder;                       // the folder it shows, "" for the drives
    private Form confirm;                        // asks before a photo or video is sent
    private boolean confirmVideo;                // the form is for a video
    private boolean sendingVideo;
    private VideoView videoView;
    private Displayable videoFrom;               // where it goes back to
    private List folderList;                     // chooses where videos are saved
    private String folderShown;                  // the folder it shows, "" for the drives
    private Displayable chosenFrom;              // the gallery or the folder list
    private String photoFile;
    private String photoId;                      // send id, kept for a safe repeat
    private final Cache cache = new Cache();
    private List menu;                           // settings menu
    private Displayable options;                 // looks, photos, alerts, T9, or the speed report
    private ChoiceGroup[] groups;
    private Alert confirmDelete;
    private Alert confirmUnsend;
    private Msg unsendMsg;
    private Form setup;
    private Form result;
    private TextField addressField;
    private TextField keyField;

    // ---------------------------------------------------------- life cycle

    protected void startApp() {
        if (display != null) {
            return;                              // only returning from a pause
        }
        display = Display.getDisplay(this);
        list = new ChatList(this);
        list.addCommand(openChat);
        list.addCommand(newChat);
        list.addCommand(newGroup);
        list.addCommand(refresh);
        list.addCommand(settings);
        list.addCommand(exit);
        list.setCommandListener(this);
        Prefs.load();
        Emoji.load();
        loadWords();
        loadSettings();
        if (key.length() == 0) {
            showSetup();
        } else {
            connect();
        }
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        if (videoView != null) {
            videoView.close();
        }
        stopPoller();
        cache.close();
        Text.save();
        if (timer != null) {
            timer.cancel();
        }
    }

    private void loadSettings() {
        address = getAppProperty("Gateway-Address");
        if (address == null) {
            address = "";
        }
        try {
            byte[] b = Prefs.readStore(STORE);
            if (b != null) {
                java.io.DataInputStream in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(b));
                address = in.readUTF();
                key = in.readUTF();
            }
        } catch (Exception e) {
            key = "";                            // ask for them again
        }
    }

    private void saveSettings() {
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
            out.writeUTF(address);
            out.writeUTF(key);
            Prefs.writeStore(STORE, bytes.toByteArray());
        } catch (Exception e) {
            alert("Settings were not saved: " + Net.describe(e), setup);
        }
    }

    private void loadWords() {
        Thread t = new Thread() {
            public void run() {
                Battery.read();
                Text.prepare(Prefs.font(false));
                Text.prepare(Prefs.font(true));
                Text.save();
                Words.load(App.this);
            }
        };
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    // ---------------------------------------------------------- settings menu

    private void showMenu() {
        menu = new List("Settings", List.IMPLICIT);
        menu.append("Look, photos, alerts, T9", null);
        menu.append("Connection", null);
        menu.append("Clear saved photos (" + cache.describe() + ")", null);
        menu.append("Clear all data", null);
        menu.append("Speed report", null);
        menu.append("Video folder (" + Videos.show(Videos.folder()) + ")", null);
        menu.append(playerRow(), null);
        menu.addCommand(back);
        menu.setCommandListener(this);
        display.setCurrent(menu);
    }

    private void pickMenu(int i) {
        if (i == 0) {
            showOptions();
        } else if (i == 1) {
            showSetup();
        } else if (i == 2) {
            cache.clear();
            showMenu();
        } else if (i == 4) {
            Vector rows = Perf.report();
            String info = phoneInfo();
            while (info.length() > 0) {
                int end = info.indexOf('\n');
                rows.addElement(new String[] {info.substring(0, end)});
                info = info.substring(end + 1);
            }
            options = new ReportView(rows);      // Back returns to the menu
            options.addCommand(back);
            options.setCommandListener(this);
            display.setCurrent(options);
        } else if (i == 5) {
            browseFolder("");
        } else if (i == 6) {
            boolean[] now = Videos.outside();
            Videos.setOutside(!now[0], now[1]);
            menu.set(i, playerRow(), null);
        } else if (i == 3) {
            confirmDelete = new Alert("Clear all data", "Delete the gateway address, the key, all settings,"
                    + " saved photos and learned T9 words from this phone? Your messages stay in Messenger, and saved videos in their folder.",
                    null, AlertType.WARNING);
            confirmDelete.setTimeout(Alert.FOREVER);
            confirmDelete.addCommand(delete);
            confirmDelete.addCommand(cancel);
            confirmDelete.setCommandListener(this);
            display.setCurrent(confirmDelete);
        }
    }

    private void deleteAll() {
        stopPoller();
        net = null;
        view = null;
        groupView = null;
        chats = new Hashtable();
        list.setChats(new Vector());
        cache.clear();
        Words.forget();
        Prefs.deleteStore("prefs");
        Prefs.deleteStore(STORE);
        Videos.reset();
        Prefs.reset();
        loadWords();
        key = "";
        loadSettings();                          // brings back the address the app came with
        showSetup();
    }

    private static String playerRow() {
        return "Video player: " + (Videos.outside()[0] ? "RealPlayer" : "built-in");
    }

    /** Lists the folders in where, or the drives, to choose the one for videos. */
    private void browseFolder(final String where) {
        final Displayable from = display.getCurrent();
        new Task() {
            private Vector names;

            void work() throws Exception {
                names = Files.list(where, Files.NOTHING);
            }

            void done() {
                if (display.getCurrent() != from) {
                    return;
                }
                folderShown = where;
                folderList = new List(where.length() == 0 ? "Video folder" : Videos.show(where), List.IMPLICIT);
                folderList.append(where.length() == 0 ? "Usual: " + Videos.show(Videos.usual()) : "..", null);
                for (int i = 0; i < names.size(); i++) {
                    folderList.append((String) names.elementAt(i), null);
                }
                if (where.length() > 0) {
                    folderList.addCommand(useFolder);
                }
                folderList.addCommand(back);
                folderList.setCommandListener(App.this);
                display.setCurrent(folderList);
            }

            void failed() {
                alert(error, from);
            }
        }.start();
    }

    private void saveFolder(String folder) {
        try {
            Videos.setFolder(folder);
            showMenu();
        } catch (Exception e) {
            alert("The folder was not saved: " + Net.describe(e), folderList);
        }
    }

    /** The folder above, "" when that is the list of drives. */
    private static String above(String folder) {
        int cut = folder.lastIndexOf('/', folder.length() - 2);
        // "file:///E:/" is a drive; above it is the list of drives.
        return cut < 0 || folder.substring(0, cut + 1).equals("file:///") ? "" : folder.substring(0, cut + 1);
    }

    private ChoiceGroup group(Form f, String label, String[] choices, int now) {
        ChoiceGroup g = new ChoiceGroup(label, Choice.POPUP, choices, null);
        g.setSelectedIndex(now, true);
        f.append(g);
        return g;
    }

    private void showOptions() {
        Form f = new Form("Settings");
        groups = new ChoiceGroup[] {
            group(f, "Colours", Prefs.THEMES, Prefs.theme),
            group(f, "Text size", new String[] {"Small", "Medium", "Large"}, Prefs.textSize),
            group(f, "Photos in the chat", new String[] {"Small", "Large"}, Prefs.photos),
            group(f, "New message", new String[] {"Sound and vibration", "Sound", "Vibration", "Silent"}, Prefs.alert),
            group(f, "Show others I have read", new String[] {"Yes", "No"}, Prefs.seen),
            group(f, "T9 language", new String[] {"Polish and English", "Polish", "English"}, Prefs.language),
            group(f, "Names in group chats", new String[] {"A colour for each person", "One colour"}, Prefs.names),
        };
        options = f;
        f.addCommand(save);
        f.addCommand(back);
        f.setCommandListener(this);
        display.setCurrent(f);
    }

    private void saveOptions() {
        int language = Prefs.language;
        Prefs.theme = groups[0].getSelectedIndex();
        if (Prefs.textSize != groups[1].getSelectedIndex()) {
            Prefs.textSize = groups[1].getSelectedIndex();
            for (java.util.Enumeration e = chats.elements(); e.hasMoreElements();) {
                ((Chat) e.nextElement()).forgetPicture();   // their size depends on the letters
            }
        }
        Prefs.photos = groups[2].getSelectedIndex();
        Prefs.alert = groups[3].getSelectedIndex();
        Prefs.seen = groups[4].getSelectedIndex();
        Prefs.language = groups[5].getSelectedIndex();
        Prefs.names = groups[6].getSelectedIndex();
        Prefs.save();
        if (Prefs.language != language) {
            loadWords();
        }
        showMenu();
    }

    // ---------------------------------------------------------- settings and test

    private void showSetup() {
        setup = new Form("Connection");
        addressField = new TextField("Gateway address", address, 100, TextField.ANY);
        // PHONENUMBER gives digit keys and, unlike NUMERIC, keeps leading zeros.
        keyField = new TextField("Key (16 digits)", key, 24, TextField.PHONENUMBER);
        setup.append(addressField);
        setup.append(keyField);
        setup.addCommand(test);
        setup.addCommand(net == null ? exit : back);
        setup.setCommandListener(this);
        display.setCurrent(setup);
    }

    private void saveAndTest() {
        String a = addressField.getString().trim();
        if (a.toLowerCase().startsWith("http://")) {
            a = a.substring(7);
        } else if (a.toLowerCase().startsWith("https://")) {
            a = "https://" + a.substring(8);
        }
        while (a.endsWith("/")) {
            a = a.substring(0, a.length() - 1);
        }
        String typed = keyField.getString();
        StringBuffer digits = new StringBuffer();
        for (int i = 0; i < typed.length(); i++) {
            if (Character.isDigit(typed.charAt(i))) {
                digits.append(typed.charAt(i));
            }
        }
        if (a.length() == 0) {
            alert("Enter the gateway address, for example 192.168.1.10:8090 or https://name.duckdns.org", setup);
            return;
        }
        if (digits.length() != 16) {
            alert("The key must have 16 digits. You typed " + digits.length() + ".", setup);
            return;
        }
        if (!a.equals(address)) {
            chats = new Hashtable();             // another gateway has other chats
            list.setChats(new Vector());
        }
        address = a;
        key = digits.toString();
        stopPoller();
        view = null;
        result = new Form("Connection test");
        result.append("1. Contacting " + address + " ...\n");
        result.addCommand(back);
        result.setCommandListener(this);
        display.setCurrent(result);
        saveSettings();
        net = new Net(address, key);
        runTest(net, result);
    }

    private void runTest(final Net n, final Form f) {
        final long start = System.currentTimeMillis();
        new Task() {
            private boolean gateway;

            void work() throws Exception {
                Net.Request r = n.raw("/", null, null, 30);
                String page = r.data == null ? "" : new String(r.data, "UTF-8");
                // From outside, the gateway answers a wrong key like this. Step 2 explains it.
                gateway = page.indexOf("Nokia gateway") >= 0 || r.code == 403 || r.code == 429;
            }

            void done() {
                if (!gateway) {
                    f.append("FAILED: something answered, but it is not the gateway.\n");
                    return;
                }
                f.append("OK, the server answered in " + (System.currentTimeMillis() - start) + " ms\n");
                f.append("2. Checking the key ...\n");
                testKey(n, f);
            }

            void failed() {
                f.append("FAILED: " + error + "\n");
                f.append((n.secure() ? "Is the phone online, and the server on?\n"
                        : "Is the phone on the same Wi-Fi as the server?\n") + phoneInfo());
            }
        }.start();
    }

    private void testKey(final Net n, final Form f) {
        new Task() {
            private Vector rows;

            void work() throws Exception {
                rows = n.call("/chats?n=50", null, 30);
            }

            void done() {
                f.append("OK, " + (rows.size() - 1) + " chats\n" + phoneInfo());
                if (n == net) {
                    takeChats(rows);
                    f.addCommand(showChats);
                }
            }

            void failed() {
                f.append("FAILED: " + error + "\n" + phoneInfo());
            }
        }.start();
    }

    private String phoneInfo() {
        return "\nPhone: " + System.getProperty("microedition.platform") + "\nScreen: "
                + list.getWidth() + "x" + list.getHeight() + "\nFree memory: "
                + Runtime.getRuntime().freeMemory() / 1024 + " KB\nBattery: " + Battery.describe() + "\neSWT: " + hasEswt() + "\nVersion: "
                + getAppProperty("MIDlet-Version") + "\n";
    }

    /** eSWT is the only way to a T9 editor with its own colours on phones of this age. */
    private static String hasEswt() {
        try {
            Class.forName("org.eclipse.swt.widgets.Text");
            return "yes";
        } catch (Throwable t) {
            return "no";
        }
    }

    // ---------------------------------------------------------- chat list

    private void connect() {
        if (net == null) {
            net = new Net(address, key);
        }
        display.setCurrent(list);
        loadChats();
    }

    private void loadChats() {
        list.setStatus("Loading chats...");
        final Net n = net;
        new Task() {
            private Vector rows;

            void work() throws Exception {
                rows = n.call("/chats?n=50", null, 30);
            }

            void done() {
                if (n == net) {
                    takeChats(rows);
                }
            }

            void failed() {
                if (n == net) {
                    list.setStatus(error);
                    if (display.getCurrent() == list) {
                        alert(error, list);
                    }
                }
            }
        }.start();
    }

    private void takeChats(Vector rows) {
        Hashtable old = chats;
        chats = new Hashtable();
        for (int i = 1; i < rows.size(); i++) {
            String[] row = (String[]) rows.elementAt(i);
            Chat c = (Chat) old.get(row[0]);
            if (c == null) {
                c = new Chat(row[0]);
            }
            c.update(row);
            chats.put(c.id, c);
        }
        if (view != null && !chats.containsKey(view.chat.id)) {
            chats.put(view.chat.id, view.chat);  // older than the 50 that were asked for
        }
        sortChats();
        list.setStatus(chats.size() == 0 ? "No Messenger chats yet" : "");
        if (poller == null || !poller.isAlive()) {
            poller = new Poller(net, Net.field((String[]) rows.elementAt(0), 1));
            poller.start();
        } else {
            poller.wake();
        }
    }

    private void sortChats() {
        Vector sorted = new Vector();
        for (java.util.Enumeration e = chats.elements(); e.hasMoreElements();) {
            Chat c = (Chat) e.nextElement();
            int i = 0;
            while (i < sorted.size() && ((Chat) sorted.elementAt(i)).time >= c.time) {
                i++;
            }
            sorted.insertElementAt(c, i);
        }
        list.setChats(sorted);
    }

    /** Applies changed chats from the poller. */
    private void changed(Vector rows) {
        boolean alert = false;
        for (int i = 1; i < rows.size(); i++) {
            String[] row = (String[]) rows.elementAt(i);
            Chat c = (Chat) chats.get(row[0]);
            if (c == null) {
                c = new Chat(row[0]);
                chats.put(c.id, c);
            }
            int before = c.unread;
            c.update(row);
            boolean open = view != null && view.chat == c;
            if (open) {
                loadMessages(view);
            }
            if (c.unread > before && !(open && view.isShown())) {
                alert = true;
            }
        }
        sortChats();
        if (alert) {
            new Thread() {                       // both can take a moment
                public void run() {
                    if (Prefs.alert == 0 || Prefs.alert == 2) {
                        display.vibrate(300);
                    }
                    if (Prefs.alert < 2) {
                        AlertType.INFO.playSound(display);
                    }
                }
            }.start();
        }
    }

    /** Loads the profile pictures on the screen, one after the other. */
    void loadPictures() {
        if (loadingPicture || net == null) {
            return;
        }
        Chat open = view == null || view.chat.tried || view.chat.pictureId.length() == 0 ? null : view.chat;
        final Chat c = open != null ? open : people != null ? people.wanted()
                : groupView != null ? groupView.wanted() : view != null ? null : list.wanted();
        if (c == null) {
            return;
        }
        loadingPicture = true;
        c.tried = true;                          // another try after the next start
        final String id = c.pictureId;
        final int size = ChatList.listPictureSize();
        final int inBar = Screen.pictureSize();
        final Net n = net;
        new Task() {
            private Image picture;
            private Image small;

            void work() throws Exception {
                String key = "a/" + id + "/" + size;
                byte[] b = cache.get(key);
                if (b == null) {
                    b = n.picture("/avatar?" + (c.person != null ? "p=" + c.person : "c=" + Net.encode(c.id))
                            + "&w=" + size).data;
                    cache.put(key, b);
                }
                picture = decode(b, size, size);
                small = Photo.fit(picture, inBar, inBar);
            }

            void done() {
                if (id.equals(c.pictureId) && size == ChatList.listPictureSize()) {
                    c.picture = picture;
                    c.small = small;
                }
                next();
            }

            void failed() {
                next();
            }

            private void next() {
                loadingPicture = false;
                loadPictures();
                if (!loadingPicture && !loadingPhoto && cache.unsaved()) {
                    saveCache();
                }
                if (display.getCurrent() instanceof Screen) {
                    ((Screen) display.getCurrent()).repaint();
                }
            }
        }.start();
    }

    // ---------------------------------------------------------- new chats

    /** For a new chat or group, or with its members for one that exists. */
    private void choosePeople(boolean group, Vector members) {
        if (net == null) {
            return;
        }
        people = new People(this, group, members);
        if (group) {
            people.addCommand(members == null ? createGroup : addPeople);
        }
        people.addCommand(back);
        people.setCommandListener(this);
        display.setCurrent(people);
        askPeople(people, "");
    }

    void search(People p) {
        p.setStatus("Searching...");
        askPeople(p, p.text());
    }

    /** Searches Messenger, or with an empty text asks for the people of the chats. */
    private void askPeople(final People p, final String text) {
        final Net n = net;
        new Task() {
            private Vector found;

            void work() throws Exception {
                Vector rows = n.call("/people", (text + "\n").getBytes("UTF-8"), 75);
                found = new Vector();
                for (int i = 1; i < rows.size(); i++) {
                    String[] row = (String[]) rows.elementAt(i);
                    Chat c = new Chat(Net.field(row, 2));
                    c.person = row[0];
                    c.name = Net.field(row, 1);
                    c.pictureId = Net.field(row, 3);
                    found.addElement(c);
                }
            }

            void done() {
                if (text.length() == 0) {
                    p.setKnown(found);
                } else if (text.equals(p.text())) {
                    p.setFound(found);
                }
            }

            void failed() {
                p.setStatus(error);
            }
        }.start();
    }

    /** Opens the chat with this person, or makes it first. */
    void startChat(People p, Chat person) {
        Chat c = (Chat) chats.get(person.id);
        if (c != null) {
            people = null;
            open(c);
        } else {
            Vector one = new Vector();
            one.addElement(person);
            createChat(p, one, "");
        }
    }

    private void nameGroup() {
        if (people.chosen().size() < 2) {
            people.setStatus("Choose two or more people");
            return;
        }
        groupName = new TextBox("Group name (optional)", groupName == null ? "" : groupName.getString(), 60,
                TextField.ANY | TextField.INITIAL_CAPS_SENTENCE);
        groupName.addCommand(create);
        groupName.addCommand(back);
        groupName.setCommandListener(this);
        display.setCurrent(groupName);
    }

    private void createChat(final People p, Vector with, final String name) {
        if (creating) {
            return;
        }
        final StringBuffer ids = new StringBuffer();
        String names = "";
        for (int i = 0; i < with.size(); i++) {
            Chat c = (Chat) with.elementAt(i);
            ids.append(c.person).append('\n');
            names += (i == 0 ? "" : ", ") + c.name;
        }
        final boolean group = with.size() > 1;
        final String title = name.length() > 0 ? name : names;
        String what = ids + name;
        if (!what.equals(createFor)) {
            createFor = what;
            createId = newId();
        }
        final String id = createId;
        final Net n = net;
        creating = true;
        display.setCurrent(p);
        p.setStatus(group ? "Creating the group..." : "Starting the chat...");
        new Task() {
            private String chat;
            private String note;

            void work() throws Exception {
                Vector rows = n.call("/new?t=" + id + (name.length() == 0 ? "" : "&n=" + Net.encode(name)),
                        ids.toString().getBytes("UTF-8"), 130);
                chat = Net.field((String[]) rows.elementAt(0), 1);
                note = Net.field((String[]) rows.elementAt(0), 2);
            }

            void done() {
                creating = false;
                createFor = "";
                groupName = null;
                Chat c = (Chat) chats.get(chat);
                if (c == null) {
                    c = new Chat(chat);          // the poller brings the rest
                    c.name = title;
                    c.group = group;
                    chats.put(chat, c);
                    sortChats();
                }
                if (p == people) {
                    people = null;
                    open(c);
                    if (note.length() > 0) {
                        alert(note, view);
                    }
                }
            }

            void failed() {
                creating = false;
                p.setStatus("");
                if (p == people) {
                    alert((group ? "The group was not created: " : "The chat was not started: ") + error
                            + "\nCheck the chat list before you try again.", p);
                }
            }
        }.start();
    }

    // ---------------------------------------------------------- settings of a group

    private void showGroup(Chat c) {
        groupView = new GroupView(this, c);
        groupView.addCommand(back);
        groupView.setCommandListener(this);
        display.setCurrent(groupView);
        loadMembers(groupView);
    }

    private void loadMembers(final GroupView v) {
        final Net n = net;
        new Task() {
            private Vector members;

            void work() throws Exception {
                Vector rows = n.call("/group?c=" + Net.encode(v.chat.id), null, 30);
                members = new Vector();
                for (int i = 1; i < rows.size(); i++) {
                    String[] row = (String[]) rows.elementAt(i);
                    Chat c = new Chat("");
                    c.person = row[0];
                    c.name = Net.field(row, 1);
                    c.admin = Net.field(row, 2).equals("a");
                    c.pictureId = Net.field(row, 3);
                    members.addElement(c);
                }
            }

            void done() {
                if (!changing) {
                    v.setStatus("");
                }
                v.setMembers(members);
            }

            void failed() {
                v.setStatus(error);
            }
        }.start();
    }

    void groupAction(GroupView v, int action) {
        if (changing) {
            return;
        }
        if (action == GroupView.LEAVE) {
            confirmLeave = new Alert("Leave group", "Leave \"" + v.chat.name + "\"? Only someone who is still in"
                    + " the group can add you again.", null, AlertType.WARNING);
            confirmLeave.setTimeout(Alert.FOREVER);
            confirmLeave.addCommand(leave);
            confirmLeave.addCommand(cancel);
            confirmLeave.setCommandListener(this);
            display.setCurrent(confirmLeave);
        } else if (action == GroupView.PHOTO) {
            openGallery(Files.PHOTOS);
        } else if (action == GroupView.ADD) {
            if (v.members().size() > 0) {        // known by now
                choosePeople(true, v.members());
            }
        } else {
            newName = new TextBox("Group name", null, 60, TextField.ANY | TextField.INITIAL_CAPS_SENTENCE);
            String name = v.chat.name;
            newName.setString(name.substring(0, Math.min(name.length(), newName.getMaxSize())));
            newName.addCommand(save);
            newName.addCommand(back);
            newName.setCommandListener(this);
            display.setCurrent(newName);
        }
    }

    private void askRemove(Chat member) {
        confirmRemove = new Alert("Remove from group", "Remove " + member.name + " from the group?", null,
                AlertType.WARNING);
        confirmRemove.setTimeout(Alert.FOREVER);
        confirmRemove.addCommand(remove);
        confirmRemove.addCommand(cancel);
        confirmRemove.setCommandListener(this);
        display.setCurrent(confirmRemove);
    }

    /** Changes the group for everyone. The file, if any, is sent instead of the text. */
    private void changeGroup(final String what, final String text, final String file, String status) {
        if (changing) {
            return;
        }
        final GroupView v = groupView;
        final Net n = net;
        changing = true;
        v.setStatus(status);
        display.setCurrent(v);
        new Task() {
            private String note = "";

            void work() throws Exception {
                String path = "/group?c=" + Net.encode(v.chat.id) + "&do=" + what;
                if (file != null) {
                    n.sendFile(path, file);
                } else {
                    note = Net.field((String[]) n.call(path, text.getBytes("UTF-8"), 100).elementAt(0), 1);
                }
            }

            void done() {
                changing = false;
                if (what.equals("leave")) {
                    left(v, note);
                } else {
                    finish(note);
                }
            }

            void failed() {
                changing = false;
                finish("Not changed: " + error);
            }

            private void finish(String problem) {
                v.setStatus("");
                if (problem.length() > 0) {
                    alert(problem, display.getCurrent());
                }
                if (v == groupView) {
                    loadMembers(v);              // after a failure too, it may have worked after all
                }
            }
        }.start();
    }

    private void left(GroupView v, String note) {
        chats.remove(v.chat.id);
        sortChats();
        Displayable next = display.getCurrent();
        if (v == groupView) {
            groupView = null;
            view = null;
            next = list;
        }
        if (note.length() > 0) {
            alert(note, next);
        } else if (next == list) {
            display.setCurrent(list);
        }
    }

    // ---------------------------------------------------------- one chat

    void open(Chat c) {
        view = new MsgView(this, c);
        view.addCommand(sendTyped);
        view.addCommand(replyTo);
        view.addCommand(reactTo);
        view.addCommand(unsend);
        view.addCommand(sendFile);
        if (c.group) {
            view.addCommand(groupSettings);
        }
        view.addCommand(writeMsg);
        view.addCommand(refresh);
        replyChanged(view);
        view.setCommandListener(this);
        loading = false;
        loadingOlder = false;
        loadingPhoto = false;
        display.setCurrent(view);
        loadPictures();
        loadMessages(view);
    }

    private void loadMessages(final MsgView v) {
        if (loading) {
            loadAgain = true;
            return;
        }
        loading = true;
        loadAgain = false;
        final Net n = net;
        new Task() {
            private byte[] reply;
            private Vector page;                 // stays null if nothing has changed
            private String older;

            void work() throws Exception {
                Net.Request r = n.raw("/msgs?c=" + Net.encode(v.chat.id) + "&n=" + PAGE, null, null, 30);
                Vector rows = Net.rows(r);
                reply = r.data;
                if (!v.same(reply)) {
                    page = messages(rows);
                    older = Net.field((String[]) rows.elementAt(0), 1);
                    v.measure(page);
                }
            }

            void done() {
                if (v != view) {
                    return;
                }
                loading = false;
                if (page != null) {
                    v.setLoaded(reply);
                    v.setNewest(page, older);
                }
                v.setStatus(v.chat.sending ? "Sending..." : v.chat.videoStatus);
                markRead(v, false);
                loadPhotos(v);
                if (loadAgain) {
                    loadMessages(v);
                }
            }

            void failed() {
                if (v == view) {
                    loading = false;
                    v.setStatus(error);
                }
            }
        }.start();
    }

    void loadOlder(final MsgView v) {
        final String cursor = v.older();
        if (loadingOlder || cursor.equals("-")) {
            return;
        }
        loadingOlder = true;
        v.setStatus("Loading older messages...");
        final Net n = net;
        new Task() {
            private Vector rows;
            private Vector page;

            void work() throws Exception {
                rows = n.call("/msgs?c=" + Net.encode(v.chat.id) + "&n=" + PAGE
                        + "&b=" + Net.encode(cursor), null, 30);
                page = messages(rows);
                v.measure(page);
            }

            void done() {
                if (v == view) {
                    loadingOlder = false;
                    v.addOlder(page, cursor, Net.field((String[]) rows.elementAt(0), 1));
                    v.setStatus("");
                    loadPhotos(v);
                }
            }

            void failed() {
                if (v == view) {
                    loadingOlder = false;
                    v.setStatus(error);
                }
            }
        }.start();
    }

    private static Vector messages(Vector rows) {
        Vector v = new Vector();
        for (int i = 1; i < rows.size(); i++) {
            v.addElement(new Msg((String[]) rows.elementAt(i)));
        }
        return v;
    }

    /** Reports the newest message as read, but only while the chat is on the screen. */
    void markRead(final MsgView v, boolean showing) {
        final Msg m = v.newest();
        if (Prefs.seen == 1 || v != view || m == null || m.kind == 'o' || m.id.equals(v.chat.lastRead)
                || !(showing || v.isShown())) {
            return;
        }
        final String before = v.chat.lastRead;
        v.chat.lastRead = m.id;
        final Net n = net;
        new Task() {
            void work() throws Exception {
                n.call("/read?c=" + Net.encode(v.chat.id) + "&m=" + Net.encode(m.id),
                        new byte[] {'1'}, 30);   // the gateway ignores this body
            }

            void done() {
            }

            void failed() {
                if (m.id.equals(v.chat.lastRead)) {
                    v.chat.lastRead = before;    // try again with the next change
                }
            }
        }.start();
    }

    // ---------------------------------------------------------- received photos

    private static String photoPath(MsgView v, Photo p, int w, int h) {
        return "/photo?c=" + Net.encode(v.chat.id) + "&m=" + Net.encode(p.msg.id) + "&w=" + w + "&h=" + h;
    }

    private static Image decode(byte[] b, int w, int h) {
        long t = Perf.now();
        Image i = Photo.fit(Image.createImage(b, 0, b.length), w, h);   // the gateway made it fit
        Perf.add(Perf.DECODE, t);
        return i;
    }

    /** Loads the photos on the screen, one after the other. */
    void loadPhotos(final MsgView v) {
        final Photo p = v == view && !loadingPhoto ? v.wanted() : null;
        if (p == null) {
            if (!loadingPhoto && (cache.unsaved() || Text.unsaved())) {
                saveCache();
            }
            return;
        }
        loadingPhoto = true;
        p.loading = true;
        final int w = v.photoWidth();
        final int h = v.photoHeight();
        final Net n = net;
        new Task() {
            private Image image;

            void work() throws Exception {
                String id = p.msg.id + "/" + w;
                byte[] b = cache.get(id);
                if (b == null) {
                    b = n.picture(photoPath(v, p, w, h)).data;
                    cache.put(id, b);
                }
                image = decode(b, w, h);
            }

            void done() {
                p.loading = false;
                if (v == view) {
                    v.loaded(p, image);
                    next();
                }
            }

            void failed() {
                p.loading = false;
                p.failed = true;                 // Refresh tries again
                if (v == view) {
                    v.repaint();
                    next();
                }
            }

            private void next() {
                loadingPhoto = false;
                loadPhotos(v);
            }
        }.start();
    }

    void showPhoto(final MsgView v) {
        final Photo p = v.current() == null ? null : v.current().photo;
        if (p == null) {
            return;
        }
        final PhotoView screen = new PhotoView(this, p);
        photoView = screen;
        loadingTile = false;
        screen.addCommand(back);
        screen.setCommandListener(this);
        if (p.image != null) {
            screen.showFirst(p.image);
        }
        display.setCurrent(screen);
        final int w = screen.getWidth();
        final int h = screen.getHeight();
        final Net n = net;
        new Task() {
            private Image fitted;
            private Image whole;
            private int fullW;
            private int fullH;

            void work() throws Exception {
                Net.Request r = n.picture(photoPath(v, p, w, h));
                int by = r.size == null ? -1 : r.size.indexOf('x');
                if (by > 0) {
                    fullW = Integer.parseInt(r.size.substring(0, by));
                    fullH = Integer.parseInt(r.size.substring(by + 1));
                    fitted = decode(r.data, w, h);
                } else {                         // the gateway can't resize
                    whole = Image.createImage(r.data, 0, r.data.length);
                    fitted = Photo.fit(whole, w, h);
                }
            }

            void done() {
                if (whole != null) {
                    screen.showWhole(fitted, whole);
                } else {
                    screen.show(fitted, fullW, fullH);
                }
            }

            void failed() {
                screen.setStatus(error);
            }
        }.start();
    }

    /** Loads the parts of a zoomed photo that are on the screen, one after the other. */
    void loadTiles(final PhotoView screen) {
        final PhotoView.Tile t = screen == photoView && !loadingTile ? screen.wanted() : null;
        if (t == null || view == null) {
            return;
        }
        loadingTile = true;
        final MsgView v = view;
        final Net n = net;
        new Task() {
            private Image image;

            void work() throws Exception {
                image = decode(n.picture(photoPath(v, screen.photo, t.w, t.h) + "&of=" + t.of
                        + "&x=" + t.x + "&y=" + t.y).data, t.w, t.h);
            }

            void done() {
                if (screen == photoView) {
                    loadingTile = false;
                    screen.loaded(t, image);
                    loadTiles(screen);
                }
            }

            void failed() {
                if (screen == photoView) {
                    loadingTile = false;
                    screen.failed(error);
                }
            }
        }.start();
    }

    private void saveCache() {
        new Thread() {
            public void run() {
                cache.save();
                Text.save();
            }
        }.start();
    }

    // ---------------------------------------------------------- replies and reactions

    void showActions(MsgView v, boolean react) {
        Msg m = v.current();
        if (m != null) {
            actions = new ReactView(this, m, react);
            actions.addCommand(back);
            actions.setCommandListener(this);
            display.setCurrent(actions);
        }
    }

    void reply(Msg m) {
        actions = null;
        if (view != null) {
            view.setReply(m);
            display.setCurrent(view);
        }
    }

    void react(final Msg m, final String code) {
        final MsgView v = view;
        actions = null;
        if (v == null) {
            return;
        }
        display.setCurrent(v);
        final Net n = net;
        new Task() {
            void work() throws Exception {
                n.call("/react?c=" + Net.encode(v.chat.id) + "&m=" + Net.encode(m.id)
                        + (code.length() == 0 ? "" : "&e=" + code), new byte[] {'1'}, 30);
            }

            void done() {
                if (v == view) {
                    loadMessages(v);
                }
            }

            void failed() {
                if (v == view) {
                    v.setStatus("Reaction not sent: " + error);
                }
            }
        }.start();
    }

    /** The right key takes back the reply first, and then leaves the chat again. */
    void replyChanged(MsgView v) {
        v.removeCommand(back);
        v.removeCommand(cancelReply);
        v.addCommand(v.chat.reply == null ? back : cancelReply);
    }

    void askUnsend(Msg m) {
        actions = null;
        if (m.kind != 'o') {
            view.setStatus("You can only unsend your own messages");
            display.setCurrent(view);
            return;
        }
        unsendMsg = m;
        String what = m.photo != null ? "this " + m.thing() : "\"" + (m.text.length() > 80
                ? m.text.substring(0, 80) + "..." : m.text) + "\"";
        confirmUnsend = new Alert("Unsend", "Remove " + what + " for everyone in the chat?", null,
                AlertType.WARNING);
        confirmUnsend.setTimeout(Alert.FOREVER);
        confirmUnsend.addCommand(unsend);
        confirmUnsend.addCommand(cancel);
        confirmUnsend.setCommandListener(this);
        display.setCurrent(confirmUnsend);
    }

    private void unsend(final Msg m) {
        final MsgView v = view;
        final Net n = net;
        v.setStatus("Unsending...");
        new Task() {
            void work() throws Exception {
                n.call("/unsend?c=" + Net.encode(v.chat.id) + "&m=" + Net.encode(m.id), new byte[] {'1'}, 30);
            }

            void done() {
                if (v == view) {
                    if (v.chat.reply != null && v.chat.reply.id.equals(m.id)) {
                        v.setReply(null);
                    }
                    v.setStatus("");
                    loadMessages(v);
                }
            }

            void failed() {
                if (v == view) {
                    v.setStatus("Not unsent: " + error);
                }
            }
        }.start();
    }

    private static String replyPart(Msg m) {
        return m == null ? "" : "&r=" + Net.encode(m.id);
    }

    // ---------------------------------------------------------- sending photos

    private void openGallery(final int kinds) {
        final Gallery g = new Gallery(this, kinds);
        gallery = g;
        picker = null;
        loadingPreview = false;
        g.addCommand(choose);
        g.addCommand(folders);
        g.addCommand(back);
        g.setCommandListener(this);
        display.setCurrent(g);
        new Task() {
            private Vector items;

            void work() throws Exception {
                items = Files.all(kinds);
            }

            void done() {
                g.setItems(items);
                loadPreviews(g);
            }

            void failed() {
                g.setStatus(error);
            }
        }.start();
    }

    /** Loads the previews on the screen, one after the other. */
    void loadPreviews(final Gallery g) {
        final Gallery.Item t = g == gallery && !loadingPreview ? g.wanted() : null;
        if (t == null) {
            return;
        }
        loadingPreview = true;
        final int w = g.tileWidth();
        final int h = g.tileHeight();
        new Task() {
            private Image preview;
            private boolean refused;

            void work() throws Exception {
                try {
                    preview = Files.tile(t.path, w, h, Files.TILE_PIXELS);
                } catch (Files.Refused e) {
                    refused = true;
                    throw e;
                }
            }

            void done() {
                next(preview);
            }

            void failed() {
                if (refused) {
                    g.setStatus(error);          // and stop, or the phone asks for every photo
                } else {
                    next(null);
                }
            }

            private void next(Image i) {
                g.loaded(t, i);
                if (g == gallery) {
                    loadingPreview = false;
                    loadPreviews(g);
                }
            }
        }.start();
    }

    void choose(Gallery g) {
        Gallery.Item t = g.selected();
        if (t != null) {
            read(t.path, t.name, g);
        }
    }

    private void read(String file, String name, Displayable from) {
        if (Files.isVideo(name)) {
            readVideo(file, name, from);
        } else {
            readPhoto(file, name, from);
        }
    }

    /** Repaints when the last typed letter can no longer change. */
    synchronized void repaintLater(final Screen v) {
        if (timer == null) {
            timer = new Timer();
        }
        if (blink != null) {
            blink.cancel();
        }
        blink = new TimerTask() {
            public void run() {
                v.repaint();
            }
        };
        timer.schedule(blink, 1050);
    }

    private void browse(final String where) {
        final MsgView v = view;
        final Displayable from = picker != null ? picker : (Displayable) gallery;
        final int kinds = gallery.kinds;
        new Task() {
            private Vector names;
            private String opened = where;

            void work() throws Exception {
                try {
                    names = Files.list(opened, kinds);
                } catch (java.io.IOException e) {
                    if (!opened.equals(Files.gallery(Files.PHOTOS)) || opened.length() == 0) {
                        throw e;
                    }
                    opened = "";                 // no gallery folder: start at the drives
                    names = Files.list(opened, kinds);
                }
            }

            void done() {
                if (v != view || display.getCurrent() != from) {
                    return;                      // the user went elsewhere meanwhile
                }
                folder = opened;
                picker = new List(names.size() == 0 ? "Nothing here" : kinds == Files.PHOTOS ? "Choose a photo"
                        : "Photos and videos", List.IMPLICIT);
                if (folder.length() > 0) {
                    picker.append("..", null);
                }
                for (int i = 0; i < names.size(); i++) {
                    picker.append((String) names.elementAt(i), null);
                }
                picker.addCommand(back);
                picker.setCommandListener(App.this);
                display.setCurrent(picker);
            }

            void failed() {
                alert(error, from);
            }
        }.start();
    }

    private void pick(String name) {
        if (name.equals("..")) {
            browse(above(folder));
        } else if (name.endsWith("/")) {
            browse((folder.length() == 0 ? "file:///" : folder) + name);
        } else {
            read(folder + name, name, picker);
        }
    }

    private void readPhoto(final String file, final String name, final Displayable from) {
        final MsgView v = view;
        final int w = Math.min(160, view.getWidth() - 20);
        final Ticker busy = new Ticker("Reading the photo...");
        from.setTicker(busy);
        new Task() {
            private Image preview;

            void work() throws Exception {
                preview = Files.tile(file, w, w, Files.PREVIEW_PIXELS);
            }

            void done() {
                from.setTicker(null);
                if (v != view || display.getCurrent() != from) {
                    return;
                }
                chosenFrom = from;
                confirmVideo = false;
                photoFile = file;
                photoId = newId();
                confirm = new Form(groupView != null ? "Group photo" : "Send photo?");
                if (preview != null) {
                    confirm.append(preview);
                }
                confirm.append("\n" + name + (groupView != null ? "\nFor: " : "\nTo: ") + v.chat.name);
                confirm.addCommand(groupView != null ? use : send);
                confirm.addCommand(back);
                confirm.setCommandListener(App.this);
                display.setCurrent(confirm);
            }

            void failed() {
                from.setTicker(null);
                alert(error, from);
            }
        }.start();
    }

    private void sendPhoto(final MsgView v) {
        final Chat c = v.chat;
        final Form form = confirm;
        final String file = photoFile;
        final String id = photoId;
        final Msg answers = c.reply;
        c.sending = true;
        v.setStatus("Sending photo...");
        display.setCurrent(v);
        final Net n = net;
        new Task() {
            void work() throws Exception {
                n.sendFile("/photo?c=" + Net.encode(c.id) + "&t=" + id + replyPart(answers), file);
            }

            void done() {
                c.sending = false;
                if (form == confirm) {
                    confirm = null;
                    gallery = null;
                    picker = null;
                    chosenFrom = null;
                }
                c.reply = null;
                if (v == view) {
                    v.setReply(null);
                    v.showSent();
                    v.setStatus("");
                    loadMessages(v);
                }
            }

            void failed() {
                c.sending = false;
                if (v == view) {
                    v.setStatus("Photo not sent");
                }
                boolean retry = v == view && form == confirm && display.getCurrent() == v;
                alert("Photo not sent: " + error, retry ? form : display.getCurrent());
            }
        }.start();
    }

    // ---------------------------------------------------------- sending videos

    private void readVideo(final String file, final String name, final Displayable from) {
        final MsgView v = view;
        if (sendingVideo) {
            alert("Another video is still being sent.", from);
            return;
        }
        new Task() {
            private long size;

            void work() throws Exception {
                size = Videos.size(file);
                if (size > Videos.MAX) {
                    throw new java.io.IOException("The video has " + Videos.mb(size)
                            + " MB. Messenger takes at most 25 MB.");
                }
            }

            void done() {
                if (v != view || display.getCurrent() != from) {
                    return;
                }
                chosenFrom = from;
                confirmVideo = true;
                photoFile = file;
                photoId = newId();
                confirm = new Form("Send video?");
                confirm.append(name + "\n" + Videos.mb(size) + " MB\nTo: " + v.chat.name);
                confirm.addCommand(send);
                confirm.addCommand(play);
                confirm.addCommand(back);
                confirm.setCommandListener(App.this);
                display.setCurrent(confirm);
            }

            void failed() {
                alert(error, from);
            }
        }.start();
    }

    /** Sends the video in the background, so writing in the chat goes on. */
    private void sendVideo(MsgView v) {
        final Chat c = v.chat;
        final Form form = confirm;
        final String file = photoFile;
        final String id = photoId;
        final Msg answers = c.reply;
        final Net n = net;
        display.setCurrent(v);
        if (sendingVideo) {
            v.setStatus("Another video is still being sent");
            return;
        }
        sendingVideo = true;
        c.reply = null;
        v.setReply(null);
        videoStatus(c, "Sending video...");
        new Task() {
            void work() throws Exception {
                Videos.send(n, "c=" + Net.encode(c.id) + "&t=" + id + replyPart(answers), id, file,
                        new Videos.Progress() {
                    public void at(final String text) {
                        display.callSerially(new Runnable() {
                            public void run() {
                                if (sendingVideo) {
                                    videoStatus(c, text);
                                }
                            }
                        });
                    }
                });
            }

            void done() {
                sendingVideo = false;
                videoStatus(c, "");
                if (form == confirm) {
                    confirm = null;
                    gallery = null;
                    picker = null;
                    chosenFrom = null;
                }
                if (view != null && view.chat == c) {
                    view.showSent();
                    loadMessages(view);
                }
            }

            void failed() {
                sendingVideo = false;
                videoStatus(c, "");
                Displayable now = display.getCurrent();
                boolean retry = form == confirm && view != null && view.chat == c && now == view;
                alert("Video not sent: " + error, retry ? form : now);
            }
        }.start();
    }

    private void videoStatus(Chat c, String text) {
        c.videoStatus = text;
        if (view != null && view.chat == c && !c.sending) {
            view.setStatus(text);
        }
    }

    // ---------------------------------------------------------- watching videos

    private VideoView openVideo(Photo photo, String message, Displayable from) {
        VideoView screen = new VideoView(this, photo, message);
        videoView = screen;
        videoFrom = from;
        screen.addCommand(realPlayer);
        screen.addCommand(back);
        screen.setCommandListener(this);
        display.setCurrent(screen);
        return screen;
    }

    /** Plays a file of the phone, before it is sent. */
    private void playFile(final String file, Displayable from) {
        final VideoView screen = openVideo(null, null, from);
        new Thread() {
            public void run() {
                screen.open(file);
            }
        }.start();
    }

    void showVideo(final MsgView v) {
        final Msg m = v.current();
        final String query = "c=" + Net.encode(v.chat.id) + "&m=" + Net.encode(m.id) + "&u=" + Videos.UPRIGHT;
        final VideoView screen = openVideo(m.photo, query, v);
        final Net n = net;
        new Task() {
            void work() throws Exception {
                String file = Videos.file(m);
                if (!Videos.exists(file)) {
                    Videos.load(n, query, file,
                            new Videos.Progress() {
                        public void at(String text) throws java.io.IOException {
                            if (screen.closed()) {
                                throw new java.io.IOException("Cancelled");
                            }
                            screen.setStatus(text);
                        }
                    });
                }
                screen.open(file);
            }

            void done() {
            }

            void failed() {
                screen.setStatus(error);
            }
        }.start();
    }

    /**
     * Has the phone open a file, or without one the video of a message from the gateway.
     * Returns true if it does so only after this app was closed.
     */
    boolean openOutside(String file, String message) throws Exception {
        if (file != null) {
            StringBuffer b = new StringBuffer();
            for (int i = 0; i < file.length(); i++) {
                char c = file.charAt(i);
                b.append(c == ' ' ? "%20" : String.valueOf(c));
            }
            return platformRequest(b.toString());
        }
        Net n = net;
        String[] row = (String[]) n.call("/link?" + message, null, 30).elementAt(0);
        return platformRequest(n.address(Net.field(row, 1)));
    }

    void closeVideo() {
        if (videoView != null) {
            videoView.close();
            videoView = null;
            display.setCurrent(videoFrom);
            videoFrom = null;
        }
    }

    /** Lets the video show its time while it plays. */
    synchronized void watch(final VideoView screen) {
        if (timer == null) {
            timer = new Timer();
        }
        timer.schedule(new TimerTask() {
            private boolean over;

            public void run() {
                over = over || !screen.tick();
                if (over) {
                    cancel();
                }
            }
        }, 500, 500);
    }

    private static String newId() {
        return Long.toString(System.currentTimeMillis(), 36) + "-"
                + Integer.toString(new Random().nextInt() & 0xFFFFFF, 36);
    }

    // ---------------------------------------------------------- writing

    void write(MsgView v) {
        if (v.chat.sending) {
            return;
        }
        v.finishTyping();
        // The phone's own editor. Pressing # twice switches T9 on and off in it.
        writer = new TextBox(v.chat.name, null, Typing.MAX, TextField.ANY | TextField.INITIAL_CAPS_SENTENCE);
        String draft = v.chat.draft;
        writer.setString(draft.substring(0, Math.min(draft.length(), writer.getMaxSize())));
        writer.addCommand(send);
        writer.addCommand(back);
        writer.setCommandListener(this);
        display.setCurrent(writer);
    }

    void sendText(final MsgView v) {
        final Chat c = v.chat;
        final String text = c.draft.trim();
        if (text.length() == 0 || c.sending) {
            return;
        }
        final Msg answers = c.reply;
        String content = text + replyPart(answers);
        if (c.sendId == null || !content.equals(c.sendText)) {
            c.sendId = newId();
            c.sendText = content;
        }
        c.sending = true;
        v.setStatus("Sending...");
        display.setCurrent(v);
        final Net n = net;
        new Task() {
            void work() throws Exception {
                n.call("/send?c=" + Net.encode(c.id) + "&t=" + c.sendId + replyPart(answers),
                        text.getBytes("UTF-8"), 40);
            }

            void done() {
                c.sending = false;
                c.sendId = null;
                c.draft = "";
                c.reply = null;
                if (v.chat == (view == null ? null : view.chat)) {
                    view.setText("");
                }
                if (v == view) {
                    v.showSent();
                    v.setStatus("");
                    loadMessages(v);
                }
            }

            void failed() {
                c.sending = false;               // the draft stays for another try
                if (v == view) {
                    v.setStatus("Not sent");
                }
                alert("Not sent: " + error + "\nThe text is still in the box.", display.getCurrent());
            }
        }.start();
    }

    // ---------------------------------------------------------- commands

    public void commandAction(Command c, Displayable d) {
        if (c == exit) {
            destroyApp(true);
            notifyDestroyed();
        } else if (c == test) {
            saveAndTest();
        } else if (c == settings) {
            showMenu();
        } else if (d == menu && menu != null) {
            if (c == List.SELECT_COMMAND) {
                pickMenu(menu.getSelectedIndex());
            } else {
                menu = null;
                display.setCurrent(list);
                if (poller == null) {
                    loadChats();
                }
            }
        } else if (d == options && options != null) {
            if (c == save) {
                saveOptions();
            } else {
                showMenu();
            }
        } else if (d == confirmUnsend && confirmUnsend != null) {
            confirmUnsend = null;
            if (view != null) {
                display.setCurrent(view);
                if (c == unsend) {
                    unsend(unsendMsg);
                }
            }
        } else if (d == confirmDelete && confirmDelete != null) {
            confirmDelete = null;
            if (c == delete) {
                deleteAll();
            } else {
                showMenu();
            }
        } else if (c == showChats) {
            display.setCurrent(list);
        } else if (people != null && d == groupName) {
            if (c == create) {
                createChat(people, people.chosen(), groupName.getString().trim());
            } else {
                display.setCurrent(people);
            }
        } else if (people != null && d == people) {
            if (c == createGroup) {
                nameGroup();
            } else if (people.adding() && groupView != null) {
                Vector chosen = people.chosen();
                StringBuffer ids = new StringBuffer();
                for (int i = 0; i < chosen.size(); i++) {
                    ids.append(((Chat) chosen.elementAt(i)).person).append('\n');
                }
                if (c == back) {
                    people = null;
                    display.setCurrent(groupView);
                } else if (chosen.size() == 0) {
                    people.setStatus("Choose one or more people");
                } else {
                    people = null;
                    changeGroup("add", ids.toString(), null, "Adding...");
                }
            } else {
                people = null;
                display.setCurrent(list);
            }
        } else if (d == list) {
            if (c == newChat || c == newGroup) {
                choosePeople(c == newGroup, null);
            } else if (c == refresh) {
                loadChats();
            } else if (c == openChat && list.selected() != null) {
                open(list.selected());
            }
        } else if (d == result) {
            showSetup();
        } else if (d == setup) {
            showMenu();
        } else if (d == writer && view != null) {
            view.setText(writer.getString());
            display.setCurrent(view);
            if (c == send) {
                sendText(view);
            }
        } else if (d == folderList && folderList != null) {
            int i = folderList.getSelectedIndex();
            if (c == useFolder) {
                saveFolder(folderShown);
            } else if (c == back) {
                folderList = null;
                showMenu();
            } else if (i == 0 && folderShown.length() == 0) {
                saveFolder("");
            } else if (i == 0) {
                browseFolder(above(folderShown));
            } else if (i > 0) {
                browseFolder((folderShown.length() == 0 ? "file:///" : folderShown) + folderList.getString(i));
            }
        } else if (d == videoView && videoView != null) {
            if (c == realPlayer) {
                videoView.openOutside(Videos.outside()[1]);
            } else {
                closeVideo();
            }
        } else if (view != null && d == picker) {
            if (c == List.SELECT_COMMAND && picker.getSelectedIndex() >= 0) {
                pick(picker.getString(picker.getSelectedIndex()));
            } else if (c == back) {
                picker = null;
                display.setCurrent(gallery);
            }
        } else if (view != null && d == gallery) {
            if (c == choose) {
                choose(gallery);
            } else if (c == folders) {
                browse(Files.gallery(Files.PHOTOS));
            } else {
                gallery = null;                  // free the previews
                display.setCurrent(groupView == null ? (Displayable) view : groupView);
            }
        } else if (view != null && d == confirm) {
            if (c == play) {
                playFile(photoFile, confirm);
            } else if (c == send && confirmVideo) {
                sendVideo(view);
            } else if (c == send) {
                sendPhoto(view);
            } else if (c == use && groupView != null) {
                gallery = null;
                picker = null;
                chosenFrom = null;
                confirm = null;
                changeGroup("photo", null, photoFile, "Sending the photo...");
            } else {
                display.setCurrent(chosenFrom);
            }
        } else if (groupView != null && d == newName) {
            String name = newName.getString().trim();
            if (c == save && name.length() > 0 && !name.equals(groupView.chat.name)) {
                changeGroup("name", name, null, "Renaming...");
            } else {
                display.setCurrent(groupView);
            }
        } else if (groupView != null && d == confirmRemove) {
            confirmRemove = null;
            display.setCurrent(groupView);
            if (c == remove && groupView.member() != null) {
                changeGroup("remove", groupView.member().person, null, "Removing...");
            }
        } else if (groupView != null && d == confirmLeave) {
            confirmLeave = null;
            display.setCurrent(groupView);
            if (c == leave) {
                changeGroup("leave", "1", null, "Leaving...");
            }
        } else if (groupView != null && d == groupView) {
            Chat m = groupView.member();
            if (c == back) {
                groupView = null;
                display.setCurrent(view);
            } else if (c == select) {
                groupView.choose();
            } else if (c == removeMember && m != null && !changing) {
                askRemove(m);
            }
        } else if (d == actions) {
            actions = null;
            display.setCurrent(view == null ? (Displayable) list : view);
        } else if (d == photoView) {
            photoView = null;                    // free the memory
            display.setCurrent(view == null ? (Displayable) list : view);
        } else if (d == view) {
            if (c == writeMsg) {
                write(view);
            } else if (c == sendTyped) {
                view.finishTyping();
                sendText(view);
            } else if (c == replyTo) {
                if (view.current() != null) {
                    reply(view.current());
                }
            } else if (c == cancelReply) {
                view.setReply(null);
            } else if (c == unsend) {
                if (view.current() != null) {
                    askUnsend(view.current());
                }
            } else if (c == reactTo) {
                showActions(view, true);
            } else if (c == groupSettings) {
                showGroup(view.chat);
            } else if (c == sendFile) {
                if (!view.chat.sending) {
                    openGallery(Files.PHOTOS | Files.VIDEOS);
                }
            } else if (c == refresh) {
                view.setStatus("Loading...");
                view.setLoaded(null);    // also tries failed photos again
                loadMessages(view);
            } else if (c == back) {
                view = null;
                display.setCurrent(list);
            }
        }
    }

    private void alert(String text, Displayable next) {
        Alert a = new Alert("Messenger", text, null, AlertType.ERROR);
        a.setTimeout(Alert.FOREVER);
        if (next == null || next instanceof Alert) {
            display.setCurrent(a);
        } else {
            display.setCurrent(a, next);
        }
    }

    // ---------------------------------------------------------- background work

    /** Runs work() in its own thread, then done() or failed() on the UI thread. */
    private abstract class Task extends Thread {
        String error;

        abstract void work() throws Exception;

        abstract void done();

        abstract void failed();

        public void run() {
            showBusy();
            try {
                work();
            } catch (Throwable t) {
                error = Net.describe(t);
            }
            Busy.end();
            display.callSerially(new Runnable() {
                public void run() {
                    if (error == null) {
                        done();
                    } else {
                        failed();
                    }
                }
            });
        }
    }

    /** Counts a task and moves the bar until no task is left. */
    private synchronized void showBusy() {
        Busy.begin();
        if (busyTask != null) {
            return;
        }
        if (timer == null) {
            timer = new Timer();
        }
        busyTask = new TimerTask() {
            public void run() {
                Displayable d = display.getCurrent();
                boolean more;
                synchronized (App.this) {
                    if (busyTask != this) {      // some timers run it again after cancel()
                        cancel();
                        return;
                    }
                    more = Busy.tick();
                    if (!more) {
                        cancel();
                        busyTask = null;
                    }
                }
                if (d instanceof Screen) {
                    if (more) {
                        ((Screen) d).repaintBusy();
                    } else {
                        ((Screen) d).repaint();
                    }
                }
            }
        };
        timer.schedule(busyTask, 50, 200);
    }

    private void stopPoller() {
        if (poller != null) {
            poller.quit();
            poller = null;
        }
    }

    /** Waits for changes with long requests, so new messages arrive at once. */
    private final class Poller extends Thread {
        private final Net n;
        private String seq;
        private boolean stopped;

        Poller(Net n, String seq) {
            this.n = n;
            this.seq = seq;
        }

        synchronized void quit() {
            stopped = true;
            notifyAll();
        }

        synchronized void wake() {
            notifyAll();
        }

        private synchronized boolean pause(int seconds) {
            try {
                if (!stopped && seconds > 0) {
                    wait(seconds * 1000L);
                }
            } catch (InterruptedException ignored) {
            }
            return !stopped;
        }

        public void run() {
            int delay = 0;
            while (pause(delay)) {
                try {
                    Vector rows = n.call("/poll?w=" + (delay > 0 ? 1 : 25)   // after a failure, find out soon
                            + "&s=" + Net.encode(seq), null, 45);
                    seq = Net.field((String[]) rows.elementAt(0), 1);
                    Battery.read();
                    report(rows, delay > 0 ? "" : null);
                    delay = 0;
                } catch (Throwable t) {
                    boolean fatal = t instanceof SecurityException
                            || t instanceof NetError && ((NetError) t).code.equals("key");
                    if (fatal) {
                        quit();
                    }
                    Battery.read();
                    delay = Math.min(60, delay == 0 ? 3 : delay * 2);
                    report(null, fatal ? Net.describe(t) : "Offline: " + Net.describe(t));
                }
            }
        }

        private void report(final Vector rows, final String status) {
            display.callSerially(new Runnable() {
                public void run() {
                    if (poller != Poller.this) {
                        return;
                    }
                    if (display.getCurrent() instanceof Screen) {
                        ((Screen) display.getCurrent()).repaintClock();
                    }
                    if (status != null) {
                        list.setStatus(status);
                        if (view != null) {
                            view.setStatus(status);
                        }
                    }
                    if (rows != null && rows.size() > 1) {
                        changed(rows);
                    }
                }
            });
        }
    }
}

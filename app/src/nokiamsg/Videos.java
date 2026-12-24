package nokiamsg;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;

/** Moves videos between the gateway and the files of the phone, in small pieces. */
final class Videos {
    static final int MAX = 25000000;         // Messenger's limit
    private static final int PIECE = 65536;
    private static final int TRIES = 3;      // for each piece
    private static final String STORE = "videos";
    /** The largest upright size that the E66 shows. The gateway knows some more. */
    static final String UPRIGHT = "240x288";
    private static final String OUTSIDE = "videoout";
    private static String chosen;            // folder from the settings, "" for the usual one

    /** Hears how far a transfer is, and can stop it. */
    interface Progress {
        void at(String text) throws IOException;
    }

    private Videos() {
    }

    // ---------------------------------------------------------- the folder

    static String folder() {
        if (chosen == null) {
            try {
                byte[] b = Prefs.readStore(STORE);
                chosen = b == null ? "" : new String(b, "UTF-8");
            } catch (Exception e) {
                chosen = "";
            }
        }
        return chosen.length() > 0 ? chosen : usual();
    }

    /** Takes a folder ending in "/", or "" for the usual one. */
    static void setFolder(String folder) throws Exception {
        chosen = folder;
        Prefs.writeStore(STORE, folder.getBytes("UTF-8"));
    }

    /** Two answers: whether RealPlayer plays the videos, and whether it needs the help of the browser. */
    static boolean[] outside() {
        try {
            byte[] b = Prefs.readStore(OUTSIDE);
            return new boolean[] {b != null && b[0] == 1, b != null && b[1] == 1};
        } catch (Exception e) {
            return new boolean[2];
        }
    }

    static void setOutside(boolean always, boolean browser) {
        try {
            Prefs.writeStore(OUTSIDE, new byte[] {(byte) (always ? 1 : 0), (byte) (browser ? 1 : 0)});
        } catch (Exception ignored) {        // then it stays as it was
        }
    }

    static void reset() {
        Prefs.deleteStore(OUTSIDE);
        chosen = "";
        Prefs.deleteStore(STORE);
    }

    static String usual() {
        String card = System.getProperty("fileconn.dir.memorycard");
        if (card == null) {
            card = "file:///E:/";
        }
        java.util.Enumeration drives = FileSystemRegistry.listRoots();
        while (drives.hasMoreElements()) {
            if (card.toLowerCase().endsWith("/" + ((String) drives.nextElement()).toLowerCase())) {
                return card + "Videos/Messenger/";
            }
        }
        return "file:///C:/Data/Videos/Messenger/";    // no card in the phone
    }

    /** A folder as people read it. */
    static String show(String folder) {
        return folder.startsWith("file:///") ? folder.substring(8) : folder;
    }

    private static void makeFolder(String folder) throws IOException {
        int end = folder.indexOf('/', 8);    // after the drive in file:///E:/
        while ((end = folder.indexOf('/', end + 1)) > 0) {
            FileConnection c = (FileConnection) Connector.open(folder.substring(0, end + 1), Connector.READ_WRITE);
            try {
                if (!c.exists()) {
                    c.mkdir();
                }
            } finally {
                c.close();
            }
        }
    }

    /** The file for the video of a message: its time, something from its id, and the size for upright ones. */
    static String file(Msg m) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(new java.util.Date(m.time * 1000L));
        return folder() + c.get(java.util.Calendar.YEAR) + two(c.get(java.util.Calendar.MONTH) + 1)
                + two(c.get(java.util.Calendar.DAY_OF_MONTH)) + "-" + two(c.get(java.util.Calendar.HOUR_OF_DAY))
                + two(c.get(java.util.Calendar.MINUTE)) + "-" + Integer.toHexString(m.id.hashCode()) + "-" + UPRIGHT + ".mp4";
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : "" + n;
    }

    // ---------------------------------------------------------- transfers

    static boolean exists(String file) throws IOException {
        return size(file) > 0;
    }

    /** Bytes in a file, or -1 if there is none. */
    static long size(String file) throws IOException {
        FileConnection c = null;
        try {
            c = (FileConnection) Connector.open(file, Connector.READ);
            return c.exists() ? c.fileSize() : -1;
        } catch (SecurityException e) {
            throw new Files.Refused();
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    /** Has the gateway convert the video of a message, and saves it under the name file. */
    static void load(Net net, String message, String file, Progress progress) throws IOException {
        String path = "/video?" + message;
        int size = 0;
        while (size == 0) {
            String[] row = (String[]) net.call(path, null, 60).elementAt(0);
            size = Net.number(row, 1);
            if (size == 0) {
                progress.at("Converting on the server, " + Net.number(row, 2) + "%");
            }
        }
        FileConnection c = null;
        OutputStream out = null;
        boolean done = false;
        try {
            makeFolder(folder());
            c = (FileConnection) Connector.open(file + ".part", Connector.READ_WRITE);
            if (c.exists()) {
                c.delete();
            }
            c.create();
            long free = c.availableSize();
            if (free >= 0 && free < size) {
                throw new IOException("There is no room for " + mb(size) + " MB in " + show(folder()));
            }
            out = c.openOutputStream();
            int have = 0;
            while (have < size) {
                progress.at("Downloading " + mb(have) + " of " + mb(size) + " MB");
                byte[] b = piece(net, path + "&at=" + have + "&n=" + PIECE);
                out.write(b);
                have += b.length;
                Busy.transfer(have, size);
            }
            out.close();
            out = null;
            c.rename(file.substring(file.lastIndexOf('/') + 1));
            done = true;
        } catch (SecurityException e) {
            throw new IOException("Writing files was refused on the phone");
        } finally {
            if (out != null) {
                out.close();
            }
            if (c != null) {
                try {
                    if (!done && c.exists()) {
                        c.delete();
                    }
                } finally {
                    c.close();
                }
            }
        }
    }

    private static byte[] piece(Net net, String path) throws IOException {
        for (int tries = 1;; tries++) {
            try {
                byte[] b = net.picture(path).data;
                if (b.length == 0) {
                    throw new IOException("The video ended too early");
                }
                return b;
            } catch (NetError e) {
                throw e;
            } catch (IOException e) {
                if (tries == TRIES) {
                    throw e;
                }
            }
        }
    }

    /** Sends a file to the gateway in pieces, and then as a video into the chat. */
    static void send(Net net, String target, String id, String file, Progress progress) throws IOException {
        FileConnection c = null;
        InputStream in = null;
        try {
            c = (FileConnection) Connector.open(file, Connector.READ);
            int size = (int) Math.min(c.fileSize(), Integer.MAX_VALUE);
            if (size > MAX) {
                throw new IOException("The video is over 25 MB");
            }
            in = c.openInputStream();
            int sent = 0;
            while (sent < size) {
                progress.at("Sending video, " + (int) (90L * sent / size) + "%");
                byte[] b = new byte[Math.min(PIECE, size - sent)];
                int have = 0;
                while (have < b.length) {
                    int n = in.read(b, have, b.length - have);
                    if (n < 0) {
                        throw new IOException("The video could not be read to the end");
                    }
                    have += n;
                }
                String path = "/part?t=" + id + "&at=" + sent;
                for (int tries = 1;; tries++) {
                    try {
                        net.call(path, b, 60);
                        break;
                    } catch (NetError e) {
                        throw e;
                    } catch (IOException e) {
                        if (tries == TRIES) {
                            throw e;
                        }
                    }
                }
                sent += b.length;
                Busy.transfer(sent, size);
            }
        } catch (SecurityException e) {
            throw new Files.Refused();
        } finally {
            if (in != null) {
                in.close();
            }
            if (c != null) {
                c.close();
            }
        }
        progress.at("Sending video, 90%");
        while (true) {
            String[] row = (String[]) net.call("/video?" + target, new byte[] {'1'}, 90).elementAt(0);
            if (Net.field(row, 1).length() > 0) {
                return;
            }
            progress.at("Sending video, " + (90 + Net.number(row, 2) / 10) + "%");
        }
    }

    /** Megabytes with one digit after the point. */
    static String mb(long bytes) {
        long tenths = (bytes + 99999) / 100000;
        return tenths / 10 + "." + tenths % 10;
    }
}

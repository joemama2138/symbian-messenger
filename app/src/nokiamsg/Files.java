package nokiamsg;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.HttpConnection;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;
import javax.microedition.lcdui.Image;

/** Reads pictures from the phone, and finds videos. The phone may ask for permission on each call. */
final class Files {
    static final int NOTHING = 0;            // kinds of files, only folders
    static final int PHOTOS = 1;
    static final int VIDEOS = 2;
    static final int MAX = 8 << 20;          // the gateway's limit
    private static final int THUMB_AREA = 65536;

    private Files() {
    }

    /** The folder of the phone for one kind of files, or "" for the list of drives. */
    static String gallery(int kind) {
        String s = System.getProperty(kind == VIDEOS ? "fileconn.dir.videos" : "fileconn.dir.photos");
        return s == null ? "" : s;
    }

    static boolean isVideo(String name) {
        String s = name.toLowerCase();
        return s.endsWith(".mp4") || s.endsWith(".3gp") || s.endsWith(".m4v");
    }

    private static boolean fits(String name, int kinds) {
        String s = name.toLowerCase();
        return (kinds & VIDEOS) != 0 && isVideo(s)
                || (kinds & PHOTOS) != 0 && (s.endsWith(".jpg") || s.endsWith(".jpeg") || s.endsWith(".png"));
    }

    /** Folders (ending in "/") and files, each group with the highest name first. */
    static Vector list(String folder, int kinds) throws IOException {
        Enumeration e;
        FileConnection c = null;
        try {
            if (folder.length() == 0) {
                e = FileSystemRegistry.listRoots();
            } else {
                c = (FileConnection) Connector.open(folder, Connector.READ);
                e = c.list();
            }
            Vector folders = new Vector();
            Vector files = new Vector();
            while (e.hasMoreElements()) {
                String name = (String) e.nextElement();
                if (name.endsWith("/")) {
                    insert(folders, name);
                } else if (fits(name, kinds)) {
                    insert(files, name);
                }
            }
            for (int i = 0; i < files.size(); i++) {
                folders.addElement(files.elementAt(i));
            }
            return folders;
        } catch (SecurityException x) {
            throw new Refused();
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private static void insert(Vector v, String s) {
        int i = 0;
        while (i < v.size() && ((String) v.elementAt(i)).compareTo(s) > 0) {
            i++;
        }
        v.insertElementAt(s, i);
    }

    /** All files of these kinds in the usual folders of the phone memory and the memory card. */
    static Vector all(int kinds) throws IOException {
        Vector folders = new Vector();
        String card = System.getProperty("fileconn.dir.memorycard");
        for (int kind = PHOTOS; kind <= VIDEOS; kind++) {
            if ((kinds & kind) != 0) {
                String usual = kind == VIDEOS ? "Videos/" : "Images/";
                candidate(folders, gallery(kind));
                candidate(folders, (card == null ? "file:///E:/" : card) + usual);
                candidate(folders, "file:///C:/Data/" + usual);
            }
        }
        Vector items = new Vector();
        IOException problem = null;
        for (int i = 0; i < folders.size(); i++) {
            try {
                collect(items, (String) folders.elementAt(i), 3, kinds);
            } catch (Refused e) {
                problem = e;
            } catch (IOException e) {
                // this folder or the memory card is not there
            }
        }
        if (items.size() == 0 && problem != null) {
            throw problem;
        }
        return items;
    }

    private static void candidate(Vector folders, String f) {
        for (int i = 0; i < folders.size(); i++) {
            if (((String) folders.elementAt(i)).toLowerCase().equals(f.toLowerCase())) {
                return;
            }
        }
        if (f.length() > 0) {
            folders.addElement(f);
        }
    }

    private static void collect(Vector items, String folder, int depth, int kinds) throws IOException {
        Vector names = list(folder, kinds);
        for (int i = 0; i < names.size(); i++) {
            String name = (String) names.elementAt(i);
            if (!name.endsWith("/")) {
                Gallery.Item t = new Gallery.Item(folder, name);
                int k = items.size();
                while (k > 0 && ((Gallery.Item) items.elementAt(k - 1)).order.compareTo(t.order) < 0) {
                    k--;
                }
                items.insertElementAt(t, k);
            } else if (depth > 1 && !Videos.folder().equals(folder + name)) {   // not what others sent
                try {
                    collect(items, folder + name, depth - 1, kinds);
                } catch (Refused e) {
                    throw e;
                } catch (IOException e) {
                    // skip a folder that can't be read
                }
            }
        }
    }

    static final class Refused extends IOException {
        Refused() {
            super("Reading files was refused on the phone");
        }
    }

    /** Reads up to max bytes from the start of a file. */
    private static byte[] read(String file, int max) throws IOException {
        long t = Perf.now();
        FileConnection c = null;
        InputStream in = null;
        try {
            c = (FileConnection) Connector.open(file, Connector.READ);
            byte[] b = new byte[(int) Math.max(0, Math.min(c.fileSize(), max))];
            in = c.openInputStream();
            int have = 0;
            while (have < b.length) {
                int n = in.read(b, have, Math.min(4096, b.length - have));
                if (n < 0) {
                    throw new IOException("The photo could not be read to the end");
                }
                have += n;
                Thread.yield();
            }
            return b;
        } catch (SecurityException x) {
            throw new Refused();
        } finally {
            close(in, c);
            Perf.add(Perf.FILES, t);
        }
    }

    private static void close(InputStream in, FileConnection c) throws IOException {
        if (in != null) {
            in.close();
        }
        if (c != null) {
            c.close();
        }
    }

    /** Copies a file into the body of a request, piece by piece. */
    static void send(String file, HttpConnection to) throws IOException {
        FileConnection c = null;
        InputStream in = null;
        OutputStream out = null;
        try {
            c = (FileConnection) Connector.open(file, Connector.READ);
            int size = (int) Math.min(c.fileSize(), Integer.MAX_VALUE);
            if (size > MAX) {
                throw new IOException("The photo is over 8 MB");
            }
            to.setRequestProperty("Content-Length", String.valueOf(size));
            in = c.openInputStream();
            out = to.openOutputStream();
            byte[] b = new byte[Net.PIECE];
            int sent = 0;
            int n;
            while (sent < size && (n = in.read(b, 0, Math.min(b.length, size - sent))) > 0) {
                out.write(b, 0, n);
                sent += n;
                Busy.transfer(sent, size);
                Thread.yield();
            }
            if (sent < size) {
                throw new IOException("The photo could not be read to the end");
            }
        } catch (SecurityException x) {
            throw new Refused();
        } finally {
            if (out != null) {
                out.close();
            }
            close(in, c);
        }
    }

    /** Pictures with more pixels stop the phone for too long while they are decoded. */
    static final int TILE_PIXELS = 500000;
    static final int PREVIEW_PIXELS = 800000;

    /** A small picture of a file, or null if there is none without decoding a large one. */
    static Image tile(String file, int w, int h, int maxPixels) throws IOException {
        byte[] b = read(file, THUMB_AREA);
        long t = Perf.now();
        Image i = embedded(b);
        if (i == null) {
            long pixels = pixels(b);
            if (pixels > 0 && pixels <= maxPixels) {
                i = decode(b.length < THUMB_AREA ? b : read(file, MAX));
            }
        }
        i = i == null ? null : Photo.fit(i, w, h);
        Perf.add(Perf.DECODE, t);
        return i;
    }

    private static Image decode(byte[] b) {
        try {
            return Image.createImage(b, 0, b.length);
        } catch (Throwable t) {
            return null;                     // not a picture, or not enough memory
        }
    }

    /** Width times height of a JPEG or PNG file, 0 for anything else. */
    private static long pixels(byte[] b) {
        long pixels = 0;
        if (b.length > 24 && (b[0] & 255) == 0x89 && b[1] == 'P') {
            pixels = (long) two(b, 18) * two(b, 22);
            if (two(b, 16) != 0 || two(b, 20) != 0) {
                return Integer.MAX_VALUE;
            }
        } else if (b.length > 4 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8) {
            int i = 2;
            while (i + 9 < b.length && (b[i] & 255) == 0xFF && pixels == 0) {
                int mark = b[i + 1] & 255;
                if (mark >= 0xC0 && mark <= 0xCF && mark != 0xC4 && mark != 0xC8 && mark != 0xCC) {
                    pixels = (long) two(b, i + 5) * two(b, i + 7);
                }
                i += mark == 0xFF ? 1 : 2 + two(b, i + 2);
            }
        }
        return pixels;
    }

    private static int two(byte[] b, int i) {
        return (b[i] & 255) << 8 | b[i + 1] & 255;
    }

    /** The small preview that cameras store inside a JPEG, or null. */
    private static Image embedded(byte[] b) {
        int end = Math.min(b.length, THUMB_AREA) - 1;
        int start = -1;
        for (int i = 4; i < end; i++) {
            if ((b[i] & 255) != 0xFF) {
                continue;
            }
            int mark = b[i + 1] & 255;
            if (mark == 0xD8 && start < 0) {
                start = i;
            } else if (mark == 0xD9 && start >= 0) {
                try {
                    return Image.createImage(b, start, i + 2 - start);
                } catch (Throwable t) {
                    return null;
                }
            }
        }
        return null;
    }
}

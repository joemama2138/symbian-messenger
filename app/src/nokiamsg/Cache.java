package nokiamsg;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.Vector;
import javax.microedition.rms.RecordStore;

/**
 * The small pictures of received and sent photos, kept on the phone between
 * starts. Record 1 lists the others: message id, record number and size.
 */
final class Cache {
    private static final String STORE = "photos2";
    private static final String OLD_STORE = "photos";    // until version 0.5
    private static final int MOST = 200;
    private static final int MAX_BYTES = 3 << 20;
    private static final int MAX_ONE = 100 << 10;

    private Vector entries;                  // of Entry, oldest first; null until loaded
    private int bytes;
    private RecordStore store;               // stays open, opening it takes long
    private boolean unsaved;                 // record 1 is behind the entries
    private boolean full;                    // the phone has no more room for it

    private static final class Entry {
        String id;
        int record;
        int size;
    }

    private RecordStore open() throws Exception {
        if (store != null) {
            return store;
        }
        Prefs.deleteStore(OLD_STORE);
        store = read(RecordStore.openRecordStore(STORE, true));
        return store;
    }

    private RecordStore read(RecordStore rs) throws Exception {
        try {
            Vector v = new Vector();
            bytes = 0;
            if (rs.getNumRecords() == 0) {
                rs.addRecord(new byte[] {0, 0}, 0, 2);
            } else {
                DataInputStream in = new DataInputStream(new ByteArrayInputStream(rs.getRecord(1)));
                for (int n = in.readShort(); n > 0; n--) {
                    Entry e = new Entry();
                    e.id = in.readUTF();
                    e.record = in.readInt();
                    e.size = in.readInt();
                    bytes += e.size;
                    v.addElement(e);
                }
            }
            if (v.size() != rs.getNumRecords() - 1) {
                throw new Exception("damaged");
            }
            entries = v;
            return rs;
        } catch (Exception x) {              // the app was stopped while saving: start again
            rs.closeRecordStore();
            RecordStore.deleteRecordStore(STORE);
            entries = new Vector();
            bytes = 0;
            rs = RecordStore.openRecordStore(STORE, true);
            rs.addRecord(new byte[] {0, 0}, 0, 2);
            return rs;
        }
    }

    synchronized byte[] get(String id) {
        long t = Perf.now();
        try {
            RecordStore rs = open();
            for (int i = entries.size() - 1; i >= 0; i--) {
                Entry e = (Entry) entries.elementAt(i);
                if (e.id.equals(id)) {
                    return rs.getRecord(e.record);
                }
            }
        } catch (Exception e) {
            // load it from the gateway instead
        } finally {
            Perf.add(Perf.STORAGE, t);
        }
        return null;
    }

    synchronized void put(String id, byte[] b) {
        if (full || b.length > MAX_ONE) {
            return;
        }
        long t = Perf.now();
        try {
            RecordStore rs = open();
            while (entries.size() > 0 && (entries.size() >= MOST || bytes + b.length > MAX_BYTES)) {
                Entry old = (Entry) entries.elementAt(0);
                rs.deleteRecord(old.record);
                entries.removeElementAt(0);
                bytes -= old.size;
            }
            Entry e = new Entry();
            e.id = id;
            e.size = b.length;
            e.record = rs.addRecord(b, 0, b.length);
            entries.addElement(e);
            bytes += e.size;
            unsaved = true;
        } catch (Exception e) {
            full = true;                     // go on without saving more
        }
        Perf.add(Perf.STORAGE, t);
    }

    boolean unsaved() {
        return unsaved;
    }

    /** Writes the list of pictures. Call after a group of put(), each write takes a while. */
    synchronized void save() {
        if (!unsaved || store == null) {
            return;
        }
        long t = Perf.now();
        try {
            ByteArrayOutputStream list = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(list);
            out.writeShort(entries.size());
            for (int i = 0; i < entries.size(); i++) {
                Entry k = (Entry) entries.elementAt(i);
                out.writeUTF(k.id);
                out.writeInt(k.record);
                out.writeInt(k.size);
            }
            byte[] l = list.toByteArray();
            store.setRecord(1, l, 0, l.length);
            unsaved = false;
        } catch (Exception e) {
            full = true;
        }
        Perf.add(Perf.STORAGE, t);
    }

    synchronized void close() {
        save();
        try {
            if (store != null) {
                store.closeRecordStore();
            }
        } catch (Exception ignored) {
        }
        store = null;
        entries = null;
    }

    synchronized void clear() {
        close();
        Prefs.deleteStore(STORE);
        full = false;
    }

    synchronized String describe() {
        try {
            open();
        } catch (Exception e) {
            return "none";
        }
        return entries.size() == 0 ? "none" : entries.size() + ", " + (bytes + 1023) / 1024 + " KB";
    }
}

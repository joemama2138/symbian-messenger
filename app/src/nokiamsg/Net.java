package nokiamsg;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.HttpConnection;

/** HTTP or HTTPS requests to the gateway. The protocol is described in nokiagw.py. */
final class Net {
    /** Larger writes break in the TLS mod for the phone, see docs/REMOTE.md. */
    static final int PIECE = 2048;

    private final String base;
    private final String key;
    private boolean worked;   // false until the first reply: prompts may be open

    Net(String address, String key) {
        this.base = address.startsWith("https://") ? address : "http://" + address;
        this.key = key;
    }

    boolean secure() {
        return base.startsWith("https://");
    }

    /** The whole address of a path of the gateway, for another program. */
    String address(String path) {
        return base + path;
    }

    /** Sends a request and returns the rows of an OK reply, fields unescaped. */
    Vector call(String path, byte[] body, int seconds) throws IOException {
        return rows(raw(path, body, null, seconds));
    }

    /** Like call(), for a reply that was fetched with raw(). */
    static Vector rows(Request r) throws IOException {
        if (r.data == null || r.data.length == 0) {
            throw new NetError("http", r.code == 403 ? text("key", "")
                    : "Empty reply, HTTP status " + r.code);
        }
        Vector rows = parse(new String(r.data, "UTF-8"));
        String[] first = (String[]) rows.elementAt(0);
        if (first[0].equals("ERR")) {
            throw new NetError(field(first, 1), text(field(first, 1), field(first, 2)));
        }
        if (!first[0].equals("OK")) {
            throw new NetError("http", "This is not the gateway, HTTP status " + r.code);
        }
        return rows;
    }

    /** Sends a file from the phone. */
    void sendFile(String path, String file) throws IOException {
        rows(raw(path, null, file, 180));
    }

    /** Fetches a picture: the reply is the file itself, or an ERR row with an error status. */
    Request picture(String path) throws IOException {
        Request r = raw(path, null, null, 60);
        if (r.code != 200 || r.data == null) {
            if (r.data != null && r.data.length > 0) {
                String[] first = (String[]) parse(new String(r.data, "UTF-8")).elementAt(0);
                throw new NetError(field(first, 1), text(field(first, 1), field(first, 2)));
            }
            throw new NetError("http", "HTTP status " + r.code);
        }
        return r;
    }

    /** Waits at most the given time, even if the phone's own HTTP code hangs. */
    Request raw(String path, byte[] body, String file, int seconds) throws IOException {
        final Request r = new Request(base + path, key, body, file);
        long end = System.currentTimeMillis() + (worked ? seconds : Math.max(seconds, 90)) * 1000L;
        r.start();
        boolean done;
        synchronized (r) {
            long left;
            while (!r.done && (left = end - System.currentTimeMillis()) > 0) {
                try {
                    r.wait(left);
                } catch (InterruptedException e) {
                    break;
                }
            }
            done = r.done;
        }
        if (!done) {
            new Thread() {
                public void run() {
                    r.abort();
                }
            }.start();
            throw new IOException("No answer from the server");
        }
        if (r.error instanceof SecurityException) {
            throw (SecurityException) r.error;
        }
        if (r.error != null && r.code <= 0) {
            String why = describe(r.error);
            // The TLS mod gives this error when it does not trust the certificate.
            throw new IOException(secure() && why.endsWith("Native Error-5")
                    ? "The phone does not trust the server's certificate. Is the phone's date right?" : why);
        }
        worked = true;
        return r;
    }

    static final class Request extends Thread {
        private final String url;
        private final String key;
        private final byte[] body;
        private final String file;          // sent instead of body
        private HttpConnection conn;
        private boolean aborted;
        boolean done;
        int code;
        byte[] data;
        String size;                        // of the original picture, or null
        Throwable error;

        Request(String url, String key, byte[] body, String file) {
            this.url = url;
            this.key = key;
            this.body = body;
            this.file = file;
        }

        public void run() {
            InputStream in = null;
            OutputStream out = null;
            try {
                HttpConnection c = (HttpConnection) Connector.open(url, Connector.READ_WRITE, true);
                synchronized (this) {
                    conn = c;
                    if (aborted) {
                        throw new IOException("Cancelled");
                    }
                }
                c.setRequestMethod(body == null && file == null ? HttpConnection.GET : HttpConnection.POST);
                c.setRequestProperty("X-Key", key);
                if (file != null) {
                    c.setRequestProperty("Content-Type", "application/octet-stream");
                    Files.send(file, c);
                } else if (body != null) {
                    c.setRequestProperty("Content-Type", "application/octet-stream");
                    c.setRequestProperty("Content-Length", String.valueOf(body.length));
                    out = c.openOutputStream();
                    for (int at = 0; at < body.length; at += PIECE) {
                        out.write(body, at, Math.min(PIECE, body.length - at));
                    }
                    out.close();        // no flush(): that would switch to chunked encoding
                    out = null;
                }
                code = c.getResponseCode();
                int length = (int) c.getLength();
                size = c.getHeaderField("X-Size");
                in = c.openInputStream();
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                int n;
                while ((length < 0 || all.size() < length) && (n = in.read(buf)) > 0) {
                    all.write(buf, 0, n);
                    if (length > 0 && url.indexOf("&at=") < 0) {   // not for one piece of many
                        Busy.transfer(all.size(), length);
                    }
                }
                if (all.size() < length) {
                    code = 0;
                    throw new IOException("The reply was cut off");
                }
                data = all.toByteArray();
            } catch (Throwable t) {
                error = t;
                if (code == HttpConnection.HTTP_OK) {
                    code = 0;           // a good status with a broken body is a failure
                }
            } finally {
                try {
                    if (out != null) {
                        out.close();
                    }
                } catch (Throwable ignored) {
                }
                try {
                    if (in != null) {
                        in.close();
                    }
                } catch (Throwable ignored) {
                }
                close();
                synchronized (this) {
                    done = true;
                    notifyAll();
                }
            }
        }

        void abort() {
            synchronized (this) {
                aborted = true;
            }
            close();
        }

        private void close() {
            HttpConnection c;
            synchronized (this) {
                c = conn;
                conn = null;
            }
            try {
                if (c != null) {
                    c.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------------------------------------------------------- text

    static String describe(Throwable t) {
        if (t instanceof SecurityException) {
            return "Network access was refused on the phone";
        }
        if (t instanceof NetError) {
            return t.getMessage();
        }
        String name = t.getClass().getName();
        name = name.substring(name.lastIndexOf('.') + 1);
        String m = t.getMessage();
        if (m == null || m.length() == 0) {
            return name;
        }
        return name.equals("IOException") ? m : name + ": " + m;
    }

    private static String text(String code, String fallback) {
        if (code.equals("key")) {
            return "The gateway refused the key. Check it in Settings.";
        }
        if (code.equals("login")) {
            return "The gateway lost its Matrix login. Run its setup again on the server.";
        }
        return fallback;
    }

    /** Splits a reply into String[] rows. Empty fields are kept, also at the end. */
    static Vector parse(String s) {
        Vector rows = new Vector();
        int start = 0;
        while (start < s.length()) {
            int end = s.indexOf('\n', start);
            if (end < 0) {
                end = s.length();
            }
            Vector fields = new Vector();
            int from = start;
            for (int i = start; i <= end; i++) {
                if (i == end || s.charAt(i) == '\t') {
                    fields.addElement(unescape(s.substring(from, i)));
                    from = i + 1;
                }
            }
            String[] row = new String[fields.size()];
            fields.copyInto(row);
            rows.addElement(row);
            start = end + 1;
        }
        return rows;
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                c = s.charAt(++i);
                c = c == 'n' ? '\n' : c == 't' ? '\t' : c;
            }
            b.append(c);
        }
        return b.toString();
    }

    static String field(String[] row, int i) {
        return i < row.length ? row[i] : "";
    }

    static int number(String[] row, int i) {
        try {
            return Integer.parseInt(field(row, i));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Percent-encodes an ASCII id for use in an address. */
    static String encode(String s) {
        byte[] utf8;
        try {
            utf8 = s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            utf8 = s.getBytes();
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < utf8.length; i++) {
            int c = utf8[i] & 0xFF;
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '-' || c == '_' || c == '.') {
                b.append((char) c);
            } else {
                b.append('%').append(c < 16 ? "0" : "").append(Integer.toHexString(c));
            }
        }
        return b.toString();
    }
}

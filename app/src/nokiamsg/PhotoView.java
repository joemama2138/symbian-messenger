package nokiamsg;

import java.util.Hashtable;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * One picture on the whole screen. The centre key zooms, the arrows move it. The
 * gateway cuts the zoomed picture into tiles of the size of the screen, so the
 * phone never has to decode a large picture.
 */
final class PhotoView extends Screen {
    private static final int KEEP = 9;       // tiles kept in memory
    private final App app;
    final Photo photo;
    private Image fitted;
    private Image whole;                     // for zooming without tiles (old gateway)
    private int fullW;                       // size of the original, 0 if unknown
    private int fullH;

    private int level;                       // index in the widths, 0 = fitted
    private int[] widths = new int[1];       // of the whole picture in each zoom level
    private int x;                           // the part of the zoomed picture on the screen
    private int y;
    private int startX;                      // a corner of the tiles
    private int startY;
    private Hashtable tiles = new Hashtable();
    private Vector order = new Vector();     // keys of the tiles, oldest first
    private boolean failed;
    private String status = "Loading photo...";

    /** A part of the zoomed picture. */
    static final class Tile {
        int of;
        int x;
        int y;
        int w;
        int h;

        String key() {
            return of + "/" + x + "/" + y;
        }
    }

    PhotoView(App app, Photo photo) {
        this.app = app;
        this.photo = photo;
    }

    String head() {
        return null;
    }

    /** Shows a small picture until the real one is there. */
    void showFirst(Image small) {
        if (fitted == null) {
            fitted = small;
            repaint();
        }
    }

    void show(Image fitted, int fullW, int fullH) {
        this.fitted = fitted;
        this.fullW = fullW;
        this.fullH = fullH;
        int w = fitted.getWidth();
        int middle = w * 5 / 2;
        widths = fullW <= w ? new int[] {w} : middle < fullW * 3 / 4 ? new int[] {w, middle, fullW}
                : new int[] {w, fullW};
        setStatus(widths.length > 1 ? "Centre key: zoom" : "");
    }

    void showWhole(Image fitted, Image whole) {
        this.whole = whole;
        show(fitted, whole.getWidth(), whole.getHeight());
        widths = fitted == whole ? new int[] {whole.getWidth()}
                : new int[] {fitted.getWidth(), whole.getWidth()};
    }

    void setStatus(String s) {
        status = s;
        repaint();
    }

    private int height(int width) {
        return Math.max(1, (int) (((long) fullH * width + fullW / 2) / fullW));
    }

    // ---------------------------------------------------------- tiles

    /** The next part of the screen without a picture, or null. */
    Tile wanted() {
        if (level == 0 || whole != null || failed) {
            return null;
        }
        Tile[] all = visible();
        for (int i = 0; i < all.length; i++) {
            if (!tiles.containsKey(all[i].key())) {
                return all[i];
            }
        }
        return null;
    }

    void loaded(Tile t, Image i) {
        tiles.put(t.key(), i);
        order.addElement(t.key());
        if (order.size() > KEEP) {
            tiles.remove(order.elementAt(0));
            order.removeElementAt(0);
        }
        repaint();
    }

    void failed(String error) {
        failed = true;
        setStatus(error);
    }

    private Tile[] visible() {
        int w = getWidth();
        int h = high();
        int of = widths[level];
        int high = height(of);
        Vector v = new Vector();
        int firstX = startX - (startX - x + w - 1) / w * w;
        int firstY = startY - (startY - y + h - 1) / h * h;
        if (x >= startX) {
            firstX = startX + (x - startX) / w * w;
        }
        if (y >= startY) {
            firstY = startY + (y - startY) / h * h;
        }
        for (int ty = firstY; ty < Math.min(y + h, high); ty += h) {
            for (int tx = firstX; tx < Math.min(x + w, of); tx += w) {
                Tile t = new Tile();
                t.of = of;
                t.x = Math.max(0, tx);
                t.y = Math.max(0, ty);
                t.w = Math.min(tx + w, of) - t.x;
                t.h = Math.min(ty + h, high) - t.y;
                v.addElement(t);
            }
        }
        Tile[] all = new Tile[v.size()];
        v.copyInto(all);
        return all;
    }

    // ---------------------------------------------------------- screen

    void draw(Graphics g, int w, int h) {
        g.setColor(0x000000);
        g.fillRect(0, 0, w, h);
        if (level == 0) {
            if (fitted != null) {
                g.drawImage(fitted, (w - fitted.getWidth()) / 2, (h - fitted.getHeight()) / 2,
                        Graphics.TOP | Graphics.LEFT);
            }
        } else {
            int left = Math.max(0, (w - widths[level]) / 2) - x;
            int up = Math.max(0, (h - height(widths[level])) / 2) - y;
            if (whole != null) {
                g.drawImage(whole, left, up, Graphics.TOP | Graphics.LEFT);
            } else {
                Tile[] all = visible();
                for (int i = 0; i < all.length; i++) {
                    Image tile = (Image) tiles.get(all[i].key());
                    if (tile != null) {
                        g.drawImage(tile, left + all[i].x, up + all[i].y, Graphics.TOP | Graphics.LEFT);
                    } else {
                        g.setColor(0x333333);
                        g.fillRect(left + all[i].x, up + all[i].y, all[i].w, all[i].h);
                    }
                }
            }
        }
        if (status.length() > 0) {
            ChatList.statusBar(g, Prefs.font(false), status, w, h);
        }
    }

    private void zoom() {
        int w = getWidth();
        int h = high();
        int before = widths[level];
        int middleX = level == 0 ? before / 2 : x + w / 2;
        int middleY = level == 0 ? height(before) / 2 : y + h / 2;
        level = (level + 1) % widths.length;
        int now = widths[level];
        x = (int) ((long) middleX * now / before) - w / 2;
        y = (int) ((long) middleY * now / before) - h / 2;
        limit();
        startX = x;                          // so that one tile fills the screen
        startY = y;
        tiles.clear();
        order.removeAllElements();
        failed = false;
        status = level == 0 ? "" : level < widths.length - 1 ? "Centre key: closer"
                : (whole == null ? "Full quality " : "") + fullW + "x" + fullH;
    }

    private void limit() {
        x = Math.max(0, Math.min(x, widths[level] - getWidth()));
        y = Math.max(0, Math.min(y, height(widths[level]) - high()));
    }

    void pressed(int key) {
        if (fullW == 0) {
            return;
        }
        int action = ChatList.action(this, key);
        if (action == FIRE) {
            if (widths.length > 1) {
                zoom();
            }
        } else if (level == 0) {
            return;
        } else {
            x += action == LEFT ? -getWidth() / 3 : action == RIGHT ? getWidth() / 3 : 0;
            y += action == UP ? -high() / 3 : action == DOWN ? high() / 3 : 0;
            limit();
            status = "";
        }
        repaint();
        app.loadTiles(this);
    }
}

package nokiamsg;

import javax.microedition.lcdui.Image;

/** The small picture of one message, and the room it takes in the chat. */
final class Photo {
    Msg msg;
    boolean video;            // the picture is only the first one of a video
    Image image;              // null until loaded, or after it was dropped to save memory
    int first;                // its first line in the chat view
    int rows = 1;             // text lines covered; kept when the image is dropped
    boolean loading;
    boolean failed;

    Photo(Msg msg) {
        this.msg = msg;
    }

    /** Shrinks a picture to fit, averaging pixels. Smaller pictures stay as they are. */
    static Image fit(Image src, int maxW, int maxH) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        if (sw <= maxW && sh <= maxH) {
            return src;
        }
        int w = maxW;
        int h = sh * maxW / sw;
        if (h > maxH) {
            h = maxH;
            w = sw * maxH / sh;
        }
        w = Math.max(1, w);
        h = Math.max(1, h);
        int[] out = new int[w * h];
        int[] line = new int[sw];
        int[] r = new int[w];
        int[] g = new int[w];
        int[] b = new int[w];
        int[] n = new int[w];
        for (int y = 0; y < h; y++) {
            Thread.yield();
            for (int x = 0; x < w; x++) {
                r[x] = 0;
                g[x] = 0;
                b[x] = 0;
                n[x] = 0;
            }
            int to = Math.max(y * sh / h + 1, (y + 1) * sh / h);
            for (int sy = y * sh / h; sy < to; sy++) {
                src.getRGB(line, 0, sw, 0, sy, sw, 1);
                for (int sx = 0; sx < sw; sx++) {
                    int x = sx * w / sw;
                    int p = line[sx];
                    r[x] += p >> 16 & 255;
                    g[x] += p >> 8 & 255;
                    b[x] += p & 255;
                    n[x]++;
                }
            }
            for (int x = 0; x < w; x++) {
                out[y * w + x] = 0xFF000000 | r[x] / n[x] << 16 | g[x] / n[x] << 8 | b[x] / n[x];
            }
        }
        return Image.createRGBImage(out, w, h, false);
    }
}

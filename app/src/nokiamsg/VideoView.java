package nokiamsg;

import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.media.Manager;
import javax.microedition.media.MediaException;
import javax.microedition.media.Player;
import javax.microedition.media.PlayerListener;
import javax.microedition.media.control.VideoControl;
import javax.microedition.media.control.VolumeControl;

/** Shows how far the download of a video is, and then plays it or hands it to RealPlayer. */
final class VideoView extends Screen implements PlayerListener {
    private static final int STRIP = 6;      // height of the bar below the video
    private static final long SECOND = 1000000L;
    private final App app;
    private final Photo photo;               // null for a file that is not in a chat
    private final String message;            // the video as the gateway wants it, or null
    private String file;
    private String status = "Looking for the video...";
    private boolean opening;
    private boolean outside;                 // RealPlayer was asked to play it
    private boolean closed;
    private Player player;
    private VideoControl video;
    private boolean playing;
    private boolean ended;
    private long time;                       // microseconds, as last asked
    private long length = -1;
    private int sourceWidth;                 // of the video, when it was put there
    private int sourceHeight;
    private int x;                           // where the video is
    private int y;
    private int width;
    private int height;
    private int laidFor;                     // size of the canvas they are for
    private boolean fresh;                   // the place of the video still shows something else

    VideoView(App app, Photo photo, String message) {
        this.app = app;
        this.photo = photo;
        this.message = message;
    }

    String head() {
        return null;
    }

    /** An upright video needs the whole display. */
    boolean foot() {
        return video == null || height + footHeight() + 2 * STRIP <= getHeight();
    }

    boolean bar() {
        return video == null;
    }

    void setStatus(String s) {
        status = s;
        repaint();
    }

    synchronized boolean closed() {
        return closed;
    }

    private static String error(Throwable e) {
        String s = e.getClass().getName();
        return s.substring(s.lastIndexOf('.') + 1) + (e.getMessage() == null ? "" : " " + e.getMessage());
    }

    /** False if there is something else to finish first. */
    private synchronized boolean begin() {
        if (opening || closed || file == null) {
            return false;
        }
        opening = true;
        return true;
    }

    // ---------------------------------------------------------- opening, not on the UI thread

    /** Opens the file here or in RealPlayer, as the settings say. */
    void open(String name) {
        file = name;
        boolean[] how = Videos.outside();
        if (begin()) {
            if (how[0]) {
                handOver(how[1]);
            } else {
                play();
            }
        }
    }

    /** The left key: RealPlayer has sound even when the warning tones of the phone are off. */
    void openOutside(final boolean browser) {
        if (begin()) {
            new Thread() {
                public void run() {
                    handOver(browser);
                }
            }.start();
        }
    }

    private void handOver(boolean throughBrowser) {
        boolean browser = throughBrowser && message != null;
        free();                              // RealPlayer needs the sound
        outside = true;
        setStatus("Opening RealPlayer...");
        try {
            boolean later = app.openOutside(browser ? null : file, message);
            if (browser) {
                Videos.setOutside(Videos.outside()[0], true);
            }
            setStatus((later ? "The phone opens the video when you close Messenger."
                    : "The video was given to RealPlayer.") + (message == null || browser ? ""
                    : "\n\nIf nothing opens, press * to go through the browser.") + "\n\nThe middle key plays it here.");
        } catch (Exception e) {
            setStatus("The phone did not open it: " + error(e) + (message == null || browser ? ""
                    : "\n\nPress * to go through the browser.") + "\n\nThe middle key plays it here.");
        }
        opening = false;
    }

    private void play() {
        outside = false;
        setStatus("Opening the video...");
        Player p = null;
        try {
            p = Manager.createPlayer(file);
            p.addPlayerListener(this);
            p.realize();
            p.prefetch();
            VideoControl v = (VideoControl) p.getControl("VideoControl");
            if (v == null) {
                throw new MediaException("no picture");
            }
            v.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, this);
            boolean stop;
            synchronized (this) {
                stop = closed;
                if (!stop) {
                    player = p;
                    video = v;
                    ended = false;
                    time = 0;
                    status = "";
                }
            }
            if (stop) {
                p.close();
                return;
            }
            layout();
            repaint();
            serviceRepaints();               // the black has to come before the video
            v.setVisible(true);
            length = p.getDuration();
            p.start();
            playing = true;
            fit();
            app.watch(this);
        } catch (Exception e) {
            free();
            if (p != null) {
                p.close();
            }
            setStatus("The phone can't play it here: " + error(e) + "\n\nThe left key opens it in RealPlayer."
                    + "\nIt is saved as " + Videos.show(file));
        } finally {
            opening = false;
        }
    }

    /** Lets go of the player. */
    private void free() {
        Player p;
        synchronized (this) {
            p = player;
            player = null;
            video = null;
            playing = false;
            laidFor = 0;
        }
        if (p != null) {
            p.close();
        }
    }

    void close() {
        synchronized (this) {
            closed = true;
        }
        new Thread() {                       // closing can take a moment
            public void run() {
                free();
            }
        }.start();
    }

    // ---------------------------------------------------------- the place of the video

    /** The E66 knows the size of a video only when it plays. */
    private void fit() {
        VideoControl v = video;
        if (v != null && v.getSourceWidth() > 1
                && (v.getSourceWidth() != sourceWidth || v.getSourceHeight() != sourceHeight)) {
            layout();
            repaint();
        }
    }

    /** Makes the video as large as the display allows. */
    private synchronized void layout() {
        VideoControl v = video;
        if (v == null) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        sourceWidth = v.getSourceWidth();
        sourceHeight = v.getSourceHeight();
        boolean known = sourceWidth > 1 && sourceHeight > 1;
        int sw = known ? sourceWidth : 320;
        int sh = known ? sourceHeight : 240;
        width = w;
        height = sh * w / sw;
        if (height > h) {
            height = h;
            width = sw * h / sh;
        }
        try {
            v.setDisplaySize(width, height);
        } catch (Exception e) {              // this phone shows it in its own size only
            width = v.getDisplayWidth();
            height = v.getDisplayHeight();
        }
        x = (w - width) / 2;
        y = (foot() ? h - footHeight() - 2 * STRIP - height : h - height) / 2;
        v.setDisplayLocation(x, y);
        laidFor = w << 16 | h;
        fresh = true;
    }

    protected void sizeChanged(int w, int h) {
        if (laidFor != 0 && laidFor != (w << 16 | h)) {
            layout();
        }
        repaint();
    }

    // ---------------------------------------------------------- playing

    private static final int TOGGLE = 0;     // else seconds to jump

    /** Stops, goes on or jumps. The player can take a moment, so not on the UI thread. */
    private void control(final int seconds) {
        new Thread() {
            public void run() {
                synchronized (VideoView.this) {
                    Player p = player;
                    if (p == null) {
                        return;
                    }
                    try {
                        if (seconds != TOGGLE) {
                            long to = Math.max(0, p.getMediaTime() + seconds * SECOND);
                            if (length <= 0 || to < length) {
                                time = p.setMediaTime(to);
                                ended = false;
                            }
                        } else if (playing) {
                            p.stop();
                            playing = false;
                        } else {
                            if (ended) {
                                ended = false;
                                p.setMediaTime(0);
                            }
                            p.start();
                            playing = true;
                        }
                    } catch (Exception ignored) {
                        // then it goes on as before
                    }
                }
                repaint();
            }
        }.start();
    }

    private void louder(int by) {
        Player p = player;
        VolumeControl c = p == null ? null : (VolumeControl) p.getControl("VolumeControl");
        if (c != null) {
            c.setLevel(Math.max(0, Math.min(100, c.getLevel() + by)));
        }
    }

    /** Asks the player for the time. Returns false when there is no need to ask again. */
    boolean tick() {
        Player p = player;
        if (p == null) {
            return false;
        }
        if (playing && foot()) {
            time = p.getMediaTime();
            repaint(0, y + height, getWidth(), 3 * STRIP + Prefs.font(false).getHeight());
        }
        return true;
    }

    public void playerUpdate(Player p, String event, Object data) {
        if (p != player) {
            return;                          // closed already, or not shown yet
        }
        if (event.equals("sizeChanged")) {
            fit();
        } else if (event.equals(END_OF_MEDIA)) {
            playing = false;
            ended = true;
            time = Math.max(time, length);
            repaint();
        } else if (event.equals(ERROR)) {
            playing = false;
            status = "The phone could not go on playing: " + data;
            repaint();
        }
    }

    protected void hideNotify() {
        super.hideNotify();
        if (playing) {
            control(TOGGLE);                 // a call, or another app
        }
    }

    // ---------------------------------------------------------- painting and keys

    void draw(Graphics g, int w, int h) {
        Font f = Prefs.font(false);
        g.setFont(f);
        g.setColor(0);
        if (video == null) {
            g.fillRect(0, 0, w, h);
            int at = h / 3;
            Image i = photo == null ? null : photo.image;
            if (i != null) {
                g.drawImage(i, w / 2, h / 3, Graphics.VCENTER | Graphics.HCENTER);
                at = h / 3 + i.getHeight() / 2 + 8;
            }
            text(g, f, status, w, at);
            return;
        }
        if (fresh) {
            fresh = false;
            g.setClip(0, 0, w, h);
            g.fillRect(0, 0, w, h);
        }
        // From here on only around the video: painting over it would make it flicker.
        int top = y + height;
        g.fillRect(0, 0, w, y);
        g.fillRect(0, y, x, height);
        g.fillRect(x + width, y, w - x - width, height);
        g.fillRect(0, top, w, Math.max(0, h - top));
        if (status.length() > 0) {
            text(g, f, status, w, foot() ? top + 2 : 2);
        } else if (foot()) {
            top += STRIP;
            g.setColor(0x555555);
            g.fillRect(4, top, w - 8, 3);
            g.setColor(0xFFFFFF);
            if (length > 0) {
                g.fillRect(4, top, (int) ((w - 8) * Math.min(time, length) / length), 3);
            }
            if (top + 5 + f.getHeight() <= h) {
                g.drawString(clock(time) + (length > 0 ? " / " + clock(length) : ""), 4, top + 5,
                        Graphics.TOP | Graphics.LEFT);
                g.drawString(playing ? "" : ended ? "The end" : "Paused", w - 4, top + 5,
                        Graphics.TOP | Graphics.RIGHT);
            }
        }
    }

    private static void text(Graphics g, Font f, String s, int w, int y) {
        int[] starts = Text.starts(f, s, w - 12);
        g.setColor(0xFFFFFF);
        for (int i = 0; i < starts.length; i++) {
            g.drawString(Text.line(s, starts, i), w / 2, y + i * f.getHeight(), Graphics.TOP | Graphics.HCENTER);
        }
    }

    private static String clock(long micros) {
        int s = (int) (micros / SECOND);
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    void pressed(int key) {
        int action = ChatList.action(this, key);
        if (key == KEY_STAR) {
            if (outside) {
                openOutside(true);
            }
        } else if (action == FIRE) {
            if (player != null) {
                control(TOGGLE);
            } else if (begin()) {
                new Thread() {
                    public void run() {
                        play();
                    }
                }.start();
            }
        } else if (action == LEFT || action == RIGHT) {
            control(action == LEFT ? -5 : 5);
        } else if (action == UP || action == DOWN) {
            louder(action == UP ? 10 : -10);
        }
    }
}

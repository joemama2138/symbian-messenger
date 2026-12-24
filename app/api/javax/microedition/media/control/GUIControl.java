package javax.microedition.media.control;

/** Declarations of JSR-135 for the compiler only. The phone has the real ones. */
public interface GUIControl extends javax.microedition.media.Control {
    int USE_GUI_PRIMITIVE = 0;

    Object initDisplayMode(int mode, Object arg);
}

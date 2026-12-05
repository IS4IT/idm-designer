package designer.darktheme.fixes;

import java.lang.reflect.Field;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;

/**
 * Modeler zoom slider in the Dark theme (ModelerToolbarProvider$SliderComp in the modeler's
 * control bar, and the identical zoom.ZoomSlider$SliderComp).
 *
 * The slider paints its track with a static color taken from a light system color, and
 * its "100%" box with the toolbar's background and fixed black text, so in the Dark theme
 * it shows a light (textured) track and black text on a dark box. This gives the track a
 * dark grey, removes the texture and, only while the slider paints, lets the box read the
 * scroll bar knob grey from the toolbar (Control.background is set and restored directly, without a
 * redraw). Right after the slider's paint code it redraws the box flat (the slider's 3D edge
 * uses draw2d's fixed white) with the percentage in light grey (#EEEEEE) instead of black.
 * Only active when the toolbar is dark.
 */
final class ModelerZoomSlider {

    // Two copies of the same slider: the modeler's own control bar and the zoom toolbar item
    private static final String SLIDER_TOOLBAR = "com.novell.idm.modeler.ModelerToolbarProvider$SliderComp";
    private static final String SLIDER_ZOOM = "com.novell.idm.modeler.zoom.ZoomSlider$SliderComp";
    private static final String KEY_HOOKED = "designer.darktheme.fixes.zoomHooked";
    // Same grey as the scroll bar knobs (DarkScrollerKnobs), for a consistent look
    private static final double[] BOX = { 0x6B / 255.0, 0x6B / 255.0, 0x6B / 255.0, 1 };

    private static Color track;
    private static Field backgroundField;
    private static Composite swappedComposite;
    private static double[] savedBackground;

    private ModelerZoomSlider() {
    }

    static boolean isSlider(Control c) {
        String n = c.getClass().getName();
        return n.equals(SLIDER_TOOLBAR) || n.equals(SLIDER_ZOOM);
    }

    /** Called from the Paint filter (before the slider's own paint code) and on Skin. */
    static void beforePaint(Control slider, boolean painting) {
        restore();  // in case a previous paint didn't reach the restore listener
        Composite toolbar = toolbarOf(slider);
        if (toolbar == null || toolbar.isDisposed() || isLight(toolbar.getBackground().getRGB())) {
            return;
        }
        setTrackColor(slider);
        removeBackImage(slider);
        if (slider.getData(KEY_HOOKED) == null) {
            slider.setData(KEY_HOOKED, Boolean.TRUE);
            // Added after the slider's own paint listener, so it runs after it
            slider.addListener(SWT.Paint, new Listener() {
                @Override
                public void handleEvent(Event e) {
                    try {
                        if (swappedComposite != null) {
                            redrawPercentage(e);
                        }
                    } finally {
                        restore();
                    }
                }
            });
            slider.redraw();
        }
        if (painting) {
            swapBoxColor(toolbar);
        }
    }

    private static void setTrackColor(Control slider) {
        try {
            Class<?> zoomSlider = slider.getClass().getEnclosingClass();
            Field f = zoomSlider.getDeclaredField("ZoomSliderBackground");
            f.setAccessible(true);
            if (track == null || track.isDisposed()) {
                track = new Color(slider.getDisplay(), 0x4A, 0x4A, 0x4A);
            }
            if (f.get(null) != track) {
                f.set(null, track);
            }
        } catch (Throwable t) {
            // keep Designer's track color
        }
    }

    /** The control bar's slider draws a light texture image over the track. */
    private static void removeBackImage(Control slider) {
        try {
            Field f = slider.getClass().getDeclaredField("backImage");
            f.setAccessible(true);
            if (f.get(slider) != null) {
                f.set(slider, null);
            }
        } catch (NoSuchFieldException e) {
            // the zoom toolbar item's slider has no texture
        } catch (Throwable t) {
            // keep the texture
        }
    }

    private static void swapBoxColor(Composite toolbar) {
        try {
            if (backgroundField == null) {
                backgroundField = Control.class.getDeclaredField("background");
                backgroundField.setAccessible(true);
            }
            restore();
            savedBackground = (double[]) backgroundField.get(toolbar);
            swappedComposite = toolbar;
            backgroundField.set(toolbar, BOX.clone());
        } catch (Throwable t) {
            swappedComposite = null;
        }
    }

    private static Color boxColor;
    private static Color textColor;
    private static Color edgeColor;

    /**
     * The slider draws the percentage in fixed black (draw2d ColorConstants.black). Right after
     * its paint code, draw it again at the same place in light grey: same GC, font still set,
     * same geometry as the slider (box at zoomPos - 48, y 5, 40 wide; text centered, y + 1,
     * drawn opaque on the box color).
     */
    private static void redrawPercentage(Event e) {
        if (e.gc == null || e.widget == null || e.widget.isDisposed()) {
            return;
        }
        try {
            Field zf = e.widget.getClass().getDeclaredField("zoomPos");
            zf.setAccessible(true);
            int zoomPos = zf.getInt(e.widget);
            if (boxColor == null || boxColor.isDisposed()) {
                boxColor = new Color(e.display, (int) Math.round(BOX[0] * 255), (int) Math.round(BOX[1] * 255),
                        (int) Math.round(BOX[2] * 255));
                textColor = new Color(e.display, 0xEE, 0xEE, 0xEE);
            }
            if (edgeColor == null || edgeColor.isDisposed()) {
                edgeColor = new Color(e.display, 0x2A, 0x2A, 0x2A);
            }
            String label = zoomPos + "%";
            int boxX = zoomPos - 48;
            int boxY = 3 + 2;
            int boxW = 40;
            int boxH = ((Control) e.widget).getBounds().height - 7;  // as the slider computes it on macOS
            // Flat box: the slider's 3D edge uses draw2d's fixed white, which stands out on dark grey
            e.gc.setBackground(boxColor);
            e.gc.fillRectangle(boxX, boxY, boxW, boxH);
            e.gc.setForeground(edgeColor);
            e.gc.drawRectangle(boxX, boxY, boxW - 1, boxH - 1);
            int textWidth = e.gc.textExtent(label).x;
            e.gc.setForeground(textColor);
            e.gc.drawString(label, boxX + boxW / 2 - textWidth / 2, boxY + 1, true);
        } catch (Throwable t) {
            // the black percentage stays
        }
    }

    static void restore() {
        if (swappedComposite == null) {
            return;
        }
        try {
            if (!swappedComposite.isDisposed()) {
                backgroundField.set(swappedComposite, savedBackground);
            }
        } catch (Throwable t) {
            // nothing to restore
        }
        swappedComposite = null;
        savedBackground = null;
    }

    /** The outer class's parentComposite, reached through the slider's outer instance. */
    private static Composite toolbarOf(Control slider) {
        try {
            Field outer = slider.getClass().getDeclaredField("this$0");
            outer.setAccessible(true);
            Object zoomSlider = outer.get(slider);
            Field parent = zoomSlider.getClass().getDeclaredField("parentComposite");
            parent.setAccessible(true);
            return (Composite) parent.get(zoomSlider);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isLight(RGB rgb) {
        return (rgb.red * 299 + rgb.green * 587 + rgb.blue * 114) / 1000 > 128;
    }
}

package designer.darktheme.fixes;

import java.lang.reflect.Field;

import org.eclipse.core.runtime.Platform;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.osgi.framework.Bundle;

/**
 * GEF palette (e.g. the modeler's) in dark mode.
 *
 * GEF 3.9 draws the selected and hovered palette entry with fixed light colors
 * (PaletteColorUtil.SELECTED_COLOR 207,227,250 and HOVER_COLOR 252,228,179), under the
 * theme's light text, which is unreadable. The fields are final, but an SWT Color on macOS
 * keeps its RGBA values in the public array Color.handle, so the values of these two color
 * objects are changed in place: selected #6B6B6B (scroll bar knob grey), hover #4A4A4A
 * (zoom track grey). The drawer headers' gradient uses GEF-only blended colors
 * (WIDGET_BACKGROUND_LIST_BACKGROUND_*, WIDGET_BACKGROUND_NORMAL_SHADOW_*), recolored the
 * same way to a dark gradient; the shared base colors and draw2d's white are not touched.
 * Only in dark mode; any failure leaves GEF's colors.
 */
final class PaletteColors {

    private static boolean done;

    private PaletteColors() {
    }

    static void apply(Display display) {
        if (done) {
            return;
        }
        done = true;
        try {
            Bundle gef = Platform.getBundle("org.eclipse.gef");
            if (gef == null) {
                return;
            }
            Class<?> util = gef.loadClass("org.eclipse.gef.internal.ui.palette.PaletteColorUtil");
            recolor(util, "SELECTED_COLOR", 0x6B, 0x6B, 0x6B);
            recolor(util, "HOVER_COLOR", 0x4A, 0x4A, 0x4A);
            // Drawer headers ("Cloud", "Database", ...): gradient from these GEF-only blends
            // (FigureUtilities.mixColors, own Color objects). Dark top to slightly darker bottom.
            for (String n : new String[] { "WIDGET_BACKGROUND_LIST_BACKGROUND_40", "WIDGET_BACKGROUND_LIST_BACKGROUND_60",
                    "WIDGET_BACKGROUND_LIST_BACKGROUND_85", "WIDGET_BACKGROUND_LIST_BACKGROUND_90" }) {
                recolor(util, n, 0x4A, 0x4A, 0x4A);
            }
            for (String n : new String[] { "WIDGET_BACKGROUND_NORMAL_SHADOW_40", "WIDGET_BACKGROUND_NORMAL_SHADOW_45",
                    "WIDGET_BACKGROUND_NORMAL_SHADOW_70", "WIDGET_BACKGROUND_NORMAL_SHADOW_80",
                    "WIDGET_BACKGROUND_NORMAL_SHADOW_90", "WIDGET_BACKGROUND_NORMAL_SHADOW_95" }) {
                recolor(util, n, 0x3C, 0x3F, 0x41);
            }
            recolor(util, "WIDGET_BACKGROUND_NORMAL_SHADOW_65", 0x2A, 0x2A, 0x2A);  // line under an open drawer
            for (Shell shell : display.getShells()) {
                redrawFigureCanvases(shell);
            }
        } catch (Throwable t) {
            // GEF's own colors stay
        }
    }

    private static void recolor(Class<?> util, String name, int r, int g, int b) throws Exception {
        Field f;
        try {
            f = util.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            return;  // not in this GEF version
        }
        f.setAccessible(true);
        Color color = (Color) f.get(null);
        if (color == null || color.isDisposed()) {
            return;
        }
        double[] rgba = (double[]) Color.class.getField("handle").get(color);
        if (rgba != null && rgba.length >= 3) {
            rgba[0] = r / 255.0;
            rgba[1] = g / 255.0;
            rgba[2] = b / 255.0;
        }
    }

    private static void redrawFigureCanvases(Control c) {
        if (c.isDisposed()) {
            return;
        }
        if (ModelerCanvasBackground.isFigureCanvas(c)) {
            c.redraw();
        }
        if (c instanceof Composite) {
            for (Control child : ((Composite) c).getChildren()) {
                redrawFigureCanvases(child);
            }
        }
    }
}

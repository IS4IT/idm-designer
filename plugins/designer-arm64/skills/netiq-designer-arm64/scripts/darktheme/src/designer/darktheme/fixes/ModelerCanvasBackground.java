package designer.darktheme.fixes;

import java.lang.reflect.Method;

import org.eclipse.core.runtime.Platform;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Control;
import org.osgi.framework.Bundle;

/**
 * Keeps the modeler's own background color (e.g. blue) in the Dark theme.
 *
 * The modeler sets its canvas background from its current color theme
 * (ThemeManager.getInstance().getCurrentTheme().getModelerBackground()). The Eclipse Dark
 * theme lists FigureCanvas in its general rule, so whenever Eclipse re-applies the styles
 * (e.g. when the editor becomes active by clicking the zoom slider) the canvas turns dark.
 * A canvas that has once shown exactly the modeler color is remembered; if its color later
 * differs from the modeler's current one, it is set back.
 */
final class ModelerCanvasBackground {

    private static final String KEY_MODELER_CANVAS = "designer.darktheme.fixes.modelerCanvas";

    private static boolean unavailable;
    private static Object themeManager;
    private static Method getCurrentTheme;
    private static Method getModelerBackground;

    private ModelerCanvasBackground() {
    }

    static boolean isFigureCanvas(Control c) {
        for (Class<?> k = c.getClass(); k != null; k = k.getSuperclass()) {
            if (k.getName().equals("org.eclipse.draw2d.FigureCanvas")) {
                return true;
            }
        }
        return false;
    }

    /** Called from the Paint filter and on Skin for FigureCanvas controls. */
    static void check(Control canvas) {
        Color modeler = modelerBackground();
        if (modeler == null || modeler.isDisposed()) {
            return;
        }
        Color current = canvas.getBackground();
        if (current.getRGB().equals(modeler.getRGB())) {
            canvas.setData(KEY_MODELER_CANVAS, Boolean.TRUE);
            return;
        }
        if (canvas.getData(KEY_MODELER_CANVAS) != null) {
            canvas.setBackground(modeler);  // the theme overwrote the modeler's color
        }
    }

    private static Color modelerBackground() {
        if (unavailable) {
            return null;
        }
        try {
            if (themeManager == null) {
                Bundle bundle = Platform.getBundle("com.novell.idm.modeler");
                if (bundle == null || bundle.getState() != Bundle.ACTIVE) {
                    return null;  // not loaded yet; try again later
                }
                Class<?> tm = bundle.loadClass("com.novell.idm.modeler.ThemeManager");
                themeManager = tm.getMethod("getInstance").invoke(null);
                getCurrentTheme = tm.getMethod("getCurrentTheme");
            }
            Object theme = getCurrentTheme.invoke(themeManager);
            if (theme == null) {
                return null;
            }
            if (getModelerBackground == null) {
                getModelerBackground = theme.getClass().getMethod("getModelerBackground");
            }
            return (Color) getModelerBackground.invoke(theme);
        } catch (Throwable t) {
            unavailable = true;  // different Designer version: leave the canvas alone
            return null;
        }
    }
}

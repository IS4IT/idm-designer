package designer.darktheme.fixes;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

/**
 * Policy flow ("fishbone") in the Outline view (com.novell.idm.policy.PolicyFlowPage).
 *
 * Designer paints the flow as an image on a plain Canvas whose background it sets to
 * CoreColors.FORM_BACKGROUND (245,243,236), the image's own cream. The Dark theme overwrites
 * that canvas (and the canvas around the page) with its dark grey, so the image sits in a
 * dark area. This restores the cream before the canvas paints, and black text for the
 * driver name drawn above the flow.
 */
final class PolicyFlowBackground {

    private static final String PAGE = "com.novell.idm.policy.PolicyFlowPage";
    private static final RGB FORM_BACKGROUND = new RGB(245, 243, 236);

    private static Color cream;
    private static Color black;

    private PolicyFlowBackground() {
    }

    /** The flow canvas inside the page, or the canvas that holds the page. */
    static boolean isFlowCanvas(Control c) {
        if (!c.getClass().getName().equals("org.eclipse.swt.widgets.Canvas")) {
            return false;
        }
        if (c.getParent() != null && c.getParent().getClass().getName().equals(PAGE)) {
            return true;
        }
        if (c instanceof Composite) {
            for (Control child : ((Composite) c).getChildren()) {
                if (child.getClass().getName().equals(PAGE)) {
                    return true;
                }
            }
        }
        return false;
    }

    static void restore(Control canvas) {
        if (cream == null || cream.isDisposed()) {
            cream = new Color(canvas.getDisplay(), FORM_BACKGROUND);
            black = new Color(canvas.getDisplay(), 0, 0, 0);
        }
        if (!canvas.getBackground().getRGB().equals(FORM_BACKGROUND)) {
            canvas.setBackground(cream);
        }
        // The driver name above the flow is drawn in the canvas's text color (light in the
        // Dark theme), which would be unreadable on cream
        RGB fg = canvas.getForeground().getRGB();
        if ((fg.red * 299 + fg.green * 587 + fg.blue * 114) / 1000 > 128) {
            canvas.setForeground(black);
        }
    }
}

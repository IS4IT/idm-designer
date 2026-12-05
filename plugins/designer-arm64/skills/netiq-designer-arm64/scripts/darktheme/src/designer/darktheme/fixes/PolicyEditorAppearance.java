package designer.darktheme.fixes;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.internal.cocoa.NSAppearance;
import org.eclipse.swt.internal.cocoa.NSString;
import org.eclipse.swt.internal.cocoa.OS;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IStartup;
import org.eclipse.ui.PlatformUI;

/**
 * Keeps Designer's own editors readable in macOS dark mode with the Eclipse Dark theme.
 *
 * Policy Builder (main window): it paints a fixed light palette but uses native controls
 * and system colors for the rest, which gives white text on light rows and black
 * toolbar/icon boxes in dark mode. This keeps the Policy Builder area in the light (Aqua)
 * appearance and replaces dark system and theme colors there with the row colors.
 * Only active when macOS is in dark mode.
 *
 * Argument Builder (dialog): keeps the expression tree white (Designer paints its text
 * in black) and gives the Editor panel the dark color of the dialog around it.
 *
 * Every fix is wrapped so that a failure can never break Designer. Uses SWT cocoa
 * internals (NSAppearance), so it only builds against the macOS SWT fragment.
 */
public class PolicyEditorAppearance implements IStartup, Listener {

    private static final String PB_PREFIX = "com.novell.idm.policybuilder.";
    private static final String KEY_IN_PB = "designer.darktheme.fixes.inPB";
    private static final String KEY_AQUA = "designer.darktheme.fixes.aqua";

    private Display display;
    private Color lightFg;
    private Color lightWidgetBg;
    private Color lightListBg;
    private NSAppearance aqua;

    @Override
    public void earlyStartup() {
        final Display d = PlatformUI.getWorkbench().getDisplay();
        d.asyncExec(new Runnable() {
            @Override
            public void run() {
                install(d);
            }
        });
    }

    void install(Display d) {
        display = d;
        lightFg = new Color(d, 0, 0, 0);
        lightWidgetBg = new Color(d, 236, 236, 236);
        lightListBg = new Color(d, 255, 255, 255);
        aqua = NSAppearance.appearanceNamed(NSString.stringWith("NSAppearanceNameAqua"));
        try {
            DarkScrollerKnobs.install();
        } catch (Throwable t) {
            // scroll bars keep the native knob
        }
        try {
            if (darkMode()) {
                PaletteColors.apply(d);
            }
        } catch (Throwable t) {
            // GEF palette keeps its colors
        }
        // Listener (not filter) for Skin, so it runs after the CSS engine has styled the widget.
        d.addListener(SWT.Skin, this);
        // Filter for Paint, so colors are corrected before the widget's own paint code runs
        // (Designer resets text colors on enable/disable).
        d.addFilter(SWT.Paint, this);
        // Editors restored at startup already exist.
        for (Shell s : d.getShells()) {
            walk(s);
        }
        try {
            DarkScrollerKnobs.refresh(d);
        } catch (Throwable t) {
            // knobs update on the next redraw
        }
    }

    private void walk(Control c) {
        try {
            if (ModelerZoomSlider.isSlider(c)) {
                // already painted before this plugin started: fix and redraw it now
                ModelerZoomSlider.beforePaint(c, false);
            } else if (HeapStatusColors.isHeapStatus(c)) {
                if (darkMode()) {
                    HeapStatusColors.apply(c);
                }
            } else {
                fix(c);
            }
        } catch (Throwable t) {
            // ignore
        }
        if (c instanceof Composite) {
            for (Control child : ((Composite) c).getChildren()) {
                walk(child);
            }
        }
    }

    @Override
    public void handleEvent(Event e) {
        if (e.widget instanceof Control) {
            try {
                if (e.widget instanceof org.eclipse.swt.widgets.Button) {
                    fixPushButton((org.eclipse.swt.widgets.Button) e.widget);
                }
                if (e.widget instanceof Composite) {
                    fixDialogRowContainer((Composite) e.widget);
                    fixParameterWidget((Composite) e.widget);
                }
                if (PolicyFlowBackground.isFlowCanvas((Control) e.widget)) {
                    PolicyFlowBackground.restore((Control) e.widget);
                    return;
                }
                if (MappingTableGrid.isMappingTableGrid((Control) e.widget)) {
                    MappingTableGrid.fixRows((Control) e.widget);
                    return;
                }
                if (MappingTableGrid.isCellEditor((Control) e.widget)) {
                    MappingTableGrid.fixCellEditor((Control) e.widget);
                    return;
                }
                if (HeapStatusColors.isHeapStatus((Control) e.widget)) {
                    if (darkMode()) {
                        HeapStatusColors.apply((Control) e.widget);
                    }
                    return;
                }
                if (ModelerCanvasBackground.isFigureCanvas((Control) e.widget)) {
                    ModelerCanvasBackground.check((Control) e.widget);
                    return;
                }
                if (ModelerZoomSlider.isSlider((Control) e.widget)) {
                    ModelerZoomSlider.beforePaint((Control) e.widget, e.type == SWT.Paint);
                    return;
                }
                fixArgumentBuilderTree((Control) e.widget);
                fixArgumentEditorPanel((Control) e.widget);
                fix((Control) e.widget);
            } catch (Throwable t) {
                // Never let a cosmetic fix break Designer.
            }
        }
    }

    /**
     * The Argument Builder's expression tree paints its text in hard-coded black (white when
     * selected), assuming a white tree. The Dark theme makes the tree dark grey, so give this
     * one tree its white background back. Applies in light and dark mode alike.
     */
    private void fixArgumentBuilderTree(Control c) {
        if (!(c instanceof org.eclipse.swt.widgets.Tree) || c.getParent() == null
                || !c.getParent().getClass().getName().endsWith(".argbuilder.ArgExpressionViewer")) {
            return;
        }
        if (!c.getBackground().getRGB().equals(lightListBg.getRGB())) {
            c.setBackground(lightListBg);
        }
        if (!c.getForeground().getRGB().equals(lightFg.getRGB())) {
            c.setForeground(lightFg);
        }
    }

    /**
     * The Argument Builder's Editor panel paints Designer's light palette, while the Dark theme
     * makes the labels and fields on it dark. Give the panel the dark color of the dialog
     * around it, so it matches the rest of the dialog. Input fields keep their theme colors.
     */
    private void fixArgumentEditorPanel(Control c) {
        if (c instanceof org.eclipse.swt.widgets.Text || c instanceof org.eclipse.swt.widgets.Combo
                || c instanceof org.eclipse.swt.custom.CCombo || c instanceof org.eclipse.swt.widgets.List
                || c instanceof org.eclipse.swt.widgets.Tree || c instanceof org.eclipse.swt.widgets.Table
                || c instanceof org.eclipse.swt.widgets.Spinner || c instanceof org.eclipse.swt.custom.StyledText) {
            return;
        }
        if (!isLight(c.getBackground().getRGB())) {
            return;
        }
        // Must be inside an ArgTokenEditor, with a dark (themed) container between it and c.
        Color darkBg = null;
        boolean inEditor = false;
        for (Control p = c.getParent(); p != null && !(p instanceof Shell); p = p.getParent()) {
            if (darkBg == null && hasOwnBackground(p) && !isLight(p.getBackground().getRGB())) {
                darkBg = p.getBackground();
            }
            if (p.getClass().getName().endsWith(".argbuilder.ArgTokenEditor")) {
                inEditor = true;
                break;
            }
        }
        if (!inEditor || darkBg == null) {
            return;
        }
        try {
            c.setBackground(darkBg);
        } catch (Throwable t) {
            // Designer override failed; leave it.
        }
    }

    private static boolean isPB(Object o) {
        return o.getClass().getName().startsWith(PB_PREFIX);
    }

    private boolean inPolicyBuilder(Control c) {
        Object cached = c.getData(KEY_IN_PB);
        if (cached instanceof Boolean) {
            return (Boolean) cached;
        }
        boolean in = false;
        // In a workbench window: the whole Policy Builder. In dialogs (they have a parent
        // shell and are styled by the Eclipse Dark theme) only the light rule/condition/
        // action rows, e.g. in the Actions Builder; the Argument Builder has none.
        boolean dialog = isDialog(c);
        for (Control p = c; p != null; p = p.getParent()) {
            if (MappingTableGrid.isEditorClass(p)) {
                break;  // the mapping table editor is dark (MappingTableGrid), not a light area
            }
            if (dialog ? isRowScope(p) : isPB(p)) {
                in = true;
                break;
            }
        }
        c.setData(KEY_IN_PB, Boolean.valueOf(in));
        return in;
    }

    private static boolean isDialog(Control c) {
        Shell shell = c.getShell();
        return shell != null && shell.getParent() != null;
    }

    /**
     * In builder dialogs the row widgets themselves (builders.*BuilderWidget) get the Dark
     * theme's background, which shows as a dark strip left of and under each row. Give such
     * a row its own color (taken from its light text widget), and the same color to its
     * plain containers that are still dark or got the light-grey fallback.
     */
    private void fixDialogRowBackground(Control c) {
        if (!isDialog(c) || !isRowScope(c) || !(c instanceof Composite) || isLight(c.getBackground().getRGB())) {
            return;
        }
        Color rowColor = null;
        for (Control child : ((Composite) c).getChildren()) {
            if (child.getClass().getName().endsWith(".widgets.TextWidget") && isLight(child.getBackground().getRGB())) {
                rowColor = child.getBackground();
                break;
            }
        }
        if (rowColor == null) {
            return;
        }
        try {
            c.setBackground(rowColor);
        } catch (Throwable t) {
            return;  // Designer override failed; leave it
        }
        for (Control child : ((Composite) c).getChildren()) {
            RGB bg = child.getBackground().getRGB();
            if (isPlainSwt(child) && (!isLight(bg) || bg.equals(lightWidgetBg.getRGB()))) {
                child.setBackground(rowColor);
            }
        }
        c.redraw();
    }

    private Color pushButtonBg;

    /**
     * Push buttons (OK, Cancel, Finish, ...) get the dialog's own background from the Dark
     * theme and blend in. Give them a darker background. Runs on Skin, i.e. after the theme
     * has styled the button. (A CSS rule with [style~='SWT.PUSH'] didn't match in Luna.)
     * Buttons in the light Policy Builder areas are left alone, except those of the dark
     * inline editor panels (OK/Cancel when editing an action or condition).
     */
    private void fixPushButton(org.eclipse.swt.widgets.Button b) {
        if ((b.getStyle() & SWT.PUSH) == 0 || b.isDisposed() || !darkMode()) {
            return;
        }
        // In the light Policy Builder areas only the (dark) inline editor panels' buttons
        if (inPolicyBuilder(b) && !insideInlineEditor(b)) {
            return;
        }
        RGB bg = b.getBackground().getRGB();
        if (isLight(bg)) {
            return;
        }
        if (pushButtonBg == null) {
            pushButtonBg = new Color(display, 0x3C, 0x3F, 0x41);
        }
        if (!bg.equals(pushButtonBg.getRGB())) {
            b.setBackground(pushButtonBg);
        }
    }

    private static boolean insideInlineEditor(Control c) {
        for (Control p = c.getParent(); p != null; p = p.getParent()) {
            if (isInlineEditor(p)) {
                return true;
            }
        }
        return false;
    }

    private static final String KEY_CONTAINER_BG = "designer.darktheme.fixes.rowContainerBg";

    /**
     * In builder dialogs the container that holds the row widgets (e.g. the Actions Builder's
     * action list) keeps the Dark theme background, which shows as dark gaps between and
     * around the rows. Give it a lighter tint of its rows' color, so the list forms one light
     * block like the group frame in the Conditions Builder.
     */
    private void fixDialogRowContainer(Composite c) {
        if (c.isDisposed() || !isDialog(c) || isRowScope(c) || !darkMode() || isLight(c.getBackground().getRGB())) {
            return;
        }
        Control row = null;
        for (Control child : c.getChildren()) {
            row = findRow(child, 2);
            if (row != null) {
                break;
            }
        }
        if (row == null) {
            return;
        }
        RGB r = row.getBackground().getRGB();
        RGB tint = new RGB(r.red + (255 - r.red) * 45 / 100, r.green + (255 - r.green) * 45 / 100,
                r.blue + (255 - r.blue) * 45 / 100);
        Object cached = c.getData(KEY_CONTAINER_BG);
        Color color = cached instanceof Color && !((Color) cached).isDisposed() ? (Color) cached : null;
        if (color == null || !color.getRGB().equals(tint)) {
            color = new Color(display, tint);
            c.setData(KEY_CONTAINER_BG, color);
        }
        try {
            c.setBackground(color);
        } catch (Throwable t) {
            // Designer override failed; leave it
        }
    }

    /**
     * A light row widget at c or below it through single-child wrappers (the Actions Builder
     * puts each row in a plain Composite around a builders.*BuilderControl).
     */
    private static Control findRow(Control c, int depth) {
        String n = c.getClass().getName();
        boolean rowWidget = isRowScope(c)
                || (n.startsWith(PB_PREFIX + "internal.builders.") && n.endsWith("BuilderControl"));
        if (rowWidget) {
            return isLight(c.getBackground().getRGB()) ? c : null;
        }
        if (depth > 0 && isPlainSwt(c) && c instanceof Composite) {
            Control[] children = ((Composite) c).getChildren();
            if (children.length == 1) {
                return findRow(children[0], depth - 1);
            }
        }
        return null;
    }

    /**
     * Driver/global configuration parameters (com.novell.idm.gcvwidgets.*, e.g. in the driver
     * properties): the parameter widgets and their help buttons (HoverButton and its toolbar)
     * get no color from the Dark theme and have no background of their own, so SWT draws them
     * with the system default, while the labels and fields inside them have the theme's color.
     * That showed as alternating dark bands. Give them their parent's background.
     */
    private void fixParameterWidget(Composite c) {
        if (c.isDisposed() || !darkMode() || hasOwnBackground(c) || c.getParent() == null) {
            return;
        }
        String n = c.getClass().getName();
        boolean target = n.startsWith("com.novell.idm.gcvwidgets.")
                || n.equals("com.novell.core.ui.widgets.HoverButton")
                || (c instanceof org.eclipse.swt.widgets.ToolBar
                        && c.getParent().getClass().getName().equals("com.novell.core.ui.widgets.HoverButton"));
        if (!target) {
            return;
        }
        Color parentBg = c.getParent().getBackground();
        if (!parentBg.getRGB().equals(c.getBackground().getRGB())) {
            try {
                c.setBackground(parentBg);
            } catch (Throwable t) {
                // Designer override failed; leave it
            }
        }
    }

    /** Designer's inline editors for actions, conditions and rules (rulebuilder.*Editor). */
    private static boolean isInlineEditor(Object o) {
        String n = o.getClass().getName();
        return n.startsWith(PB_PREFIX + "internal.rulebuilder.") && n.endsWith("Editor");
    }

    /** The light row widgets of the Policy Builder, also used inside the builder dialogs. */
    private static boolean isRowScope(Object o) {
        String n = o.getClass().getName();
        return n.startsWith(ROW_PACKAGE)
                || (n.startsWith(PB_PREFIX + "internal.builders.") && n.endsWith("BuilderWidget"));
    }

    private static boolean isLight(RGB rgb) {
        return (rgb.red * 299 + rgb.green * 587 + rgb.blue * 114) / 1000 > 128;
    }

    private boolean darkMode() {
        // In dark mode the system widget text color is light.
        return isLight(display.getSystemColor(SWT.COLOR_WIDGET_FOREGROUND).getRGB());
    }

    private void fix(Control c) {
        if (c == null || c.isDisposed() || c instanceof Shell) {
            return;
        }
        if (!inPolicyBuilder(c) || !darkMode()) {
            return;
        }
        applyAqua(c);
        applyDarkToDialogEditor(c);
        fixDialogRowBackground(c);
        fixConjunction(c);
        if (insideRow(c)) {
            fixRowControl(c);
        }

        RGB fg = c.getForeground().getRGB();
        // White system text, or light theme text (e.g. DARK_FOREGROUND from rules like
        // "Composite > *") on one of the Policy Builder's light backgrounds: make it black.
        if (fg.equals(sys(SWT.COLOR_WIDGET_FOREGROUND)) || fg.equals(sys(SWT.COLOR_LIST_FOREGROUND))
                || (isLight(fg) && isLight(c.getBackground().getRGB()))) {
            c.setForeground(lightFg);
        }

        RGB bg = c.getBackground().getRGB();
        boolean listBg = bg.equals(sys(SWT.COLOR_LIST_BACKGROUND));
        if (listBg || bg.equals(sys(SWT.COLOR_WIDGET_BACKGROUND)) || isDarkSystemBg(bg)
                || (!isLight(bg) && insideRow(c))) {
            Color replacement = null;
            for (Control p = c.getParent(); p != null && !(p instanceof Shell); p = p.getParent()) {
                RGB pbg = p.getBackground().getRGB();
                if (isLight(pbg)) {
                    replacement = p.getBackground();
                    break;
                }
            }
            if (replacement == null) {
                replacement = listBg ? lightListBg : lightWidgetBg;
            }
            c.setBackground(replacement);
        }
    }

    /**
     * The And/Or button in a condition row gets a dark background from the Eclipse Dark
     * theme CSS. Give it the background of its row, like Designer intends.
     */
    private void fixConjunction(Control c) {
        Composite conj = null;
        if (c.getClass().getName().endsWith(".widgets.ConjunctionWidget")) {
            conj = (Composite) c;
        } else if (c.getParent() != null && c.getParent().getClass().getName().endsWith(".widgets.ConjunctionWidget")) {
            conj = c.getParent();
        }
        if (conj == null) {
            return;
        }
        Color rowBg = conj.getBackground();
        for (Control child : conj.getChildren()) {
            if (!child.getBackground().getRGB().equals(rowBg.getRGB())) {
                child.setBackground(rowBg);
            }
            if (!child.getForeground().getRGB().equals(lightFg.getRGB())) {
                child.setForeground(lightFg);
            }
        }
    }

    private static final String KEY_ROW_FIXED = "designer.darktheme.fixes.rowFixed";

    /**
     * Inside rule/condition/action rows: give native toolbar buttons the light appearance
     * explicitly, and give containers without their own background the row color, so
     * SWT's dark-mode default fill does not show.
     */
    private void fixRowControl(Control c) {
        if (!hasOwnBackground(c) && c instanceof Composite && isPlainSwt(c)) {
            Color rowBg = nearestLightBackground(c);
            if (rowBg != null) {
                c.setBackground(rowBg);
            }
        }
        if (c instanceof org.eclipse.swt.widgets.ToolBar && c.getData(KEY_ROW_FIXED) == null) {
            c.setData(KEY_ROW_FIXED, Boolean.TRUE);
            setAqua(c.view);
            for (org.eclipse.swt.widgets.ToolItem item : ((org.eclipse.swt.widgets.ToolBar) c).getItems()) {
                setAqua(nsField(item, "view"));
                setAqua(nsField(item, "button"));
            }
            c.redraw();
        }
    }

    /** Only recolor plain SWT widgets; Designer's own classes override setBackground. */
    private static boolean isPlainSwt(Control c) {
        return c.getClass().getName().startsWith("org.eclipse.swt.");
    }

    private Color nearestLightBackground(Control c) {
        for (Control p = c.getParent(); p != null && !(p instanceof Shell); p = p.getParent()) {
            if (hasOwnBackground(p) && isLight(p.getBackground().getRGB())) {
                return p.getBackground();
            }
        }
        return null;
    }

    private static boolean hasOwnBackground(Control c) {
        try {
            java.lang.reflect.Field f = Control.class.getDeclaredField("background");
            f.setAccessible(true);
            return f.get(c) != null;
        } catch (Exception e) {
            return true;
        }
    }

    private static org.eclipse.swt.internal.cocoa.NSView nsField(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            Object v = f.get(o);
            return v instanceof org.eclipse.swt.internal.cocoa.NSView ? (org.eclipse.swt.internal.cocoa.NSView) v : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void setAqua(org.eclipse.swt.internal.cocoa.NSView v) {
        if (v != null && v.id != 0 && aqua != null) {
            OS.objc_msgSend(v.id, OS.sel_setAppearance_, aqua.id);
            v.setNeedsDisplay(true);
        }
    }

    private static final String ROW_PACKAGE = "com.novell.idm.policybuilder.internal.widgets.";
    private static final String KEY_IN_ROW = "designer.darktheme.fixes.inRow";

    /**
     * True for controls inside a rule/group/condition/action row (the light part of the editor).
     * Dark backgrounds there come from the Eclipse Dark theme CSS and are replaced by the row color.
     * The policy header (overview, forms) is not a row and stays dark.
     */
    private boolean insideRow(Control c) {
        Object cached = c.getData(KEY_IN_ROW);
        if (cached instanceof Boolean) {
            return (Boolean) cached;
        }
        boolean in = false;
        for (Control p = c.getParent(); p != null; p = p.getParent()) {
            // An inline editor panel (Do / Select mode ...) in a builder dialog is dark, not a row
            if (isDialog(p) && isInlineEditor(p)) {
                break;
            }
            // row widgets, and the builder dialogs' own row widgets (Conditions/Actions Builder)
            if (isRowScope(p)) {
                in = true;
                break;
            }
        }
        c.setData(KEY_IN_ROW, Boolean.valueOf(in));
        return in;
    }

    /** Dark backgrounds that Designer copied from a parent before it got its light color. */
    private boolean isDarkSystemBg(RGB bg) {
        return !isLight(bg) && (bg.equals(sys(SWT.COLOR_WIDGET_BACKGROUND))
                || bg.equals(sys(SWT.COLOR_LIST_BACKGROUND))
                || bg.equals(sys(SWT.COLOR_TITLE_INACTIVE_BACKGROUND)));
    }

    private RGB sys(int id) {
        return display.getSystemColor(id).getRGB();
    }

    private static final String KEY_DARK = "designer.darktheme.fixes.dark";
    private NSAppearance darkAqua;

    /**
     * In builder dialogs, the inline editor panel (Do / Select mode / Select object ...)
     * is styled dark by the theme but sits inside the light row area. Give it the dark
     * appearance again, so its native drop-downs match the panel and the theme's light text.
     */
    private void applyDarkToDialogEditor(Control c) {
        if (!isDialog(c) || c.getData(KEY_DARK) != null || c.view == null) {
            return;
        }
        if (!isInlineEditor(c)) {
            return;
        }
        if (darkAqua == null) {
            darkAqua = NSAppearance.appearanceNamed(NSString.stringWith("NSAppearanceNameDarkAqua"));
        }
        if (darkAqua == null) {
            return;
        }
        c.setData(KEY_DARK, Boolean.TRUE);
        OS.objc_msgSend(c.view.id, OS.sel_setAppearance_, darkAqua.id);
        c.redraw();
    }

    /** Give the outermost Policy Builder control the light appearance; native children inherit it. */
    private void applyAqua(Control c) {
        Control top = null;
        boolean dialog = isDialog(c);
        for (Control p = c; p != null; p = p.getParent()) {
            if (dialog ? isRowScope(p) : isPB(p)) {
                top = p;
            }
        }
        if (top == null || top.getData(KEY_AQUA) != null || aqua == null || top.view == null) {
            return;
        }
        top.setData(KEY_AQUA, Boolean.TRUE);
        OS.objc_msgSend(top.view.id, OS.sel_setAppearance_, aqua.id);
        top.redraw();
    }
}

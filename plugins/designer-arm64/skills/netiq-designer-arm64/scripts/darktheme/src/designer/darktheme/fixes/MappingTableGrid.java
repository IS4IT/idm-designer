package designer.darktheme.fixes;

import java.lang.reflect.Method;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Control;

/**
 * Mapping table editor (com.novell.idm.policybuilder.mappingtable) in the Dark theme.
 *
 * The editor uses a Nebula Grid (embedded in com.novell.core) and gives every row
 * (GridItem) a light cyan background, while the text keeps the grid's default, which the
 * Dark theme makes light grey: light text on light rows. This removes the light row
 * background, so rows use the grid's dark background with the theme's light text, and
 * gives the header of the selected column and row the same dark grey as the scroll bar
 * knobs (#6B6B6B) instead of a light blue-grey, and draws the grid lines in a visible grey
 * (#5A5A5A). Rows are recreated when the table changes, so this runs on every paint and
 * marks rows it has done. Uses reflection, so the plugin doesn't depend on the grid
 * classes.
 */
final class MappingTableGrid {

    private static final String GRID = "org.eclipse.nebula.widgets.grid.Grid";
    private static final String EDITOR_PACKAGE = "com.novell.idm.policybuilder.mappingtable.";
    private static final String KEY_IN_EDITOR = "designer.darktheme.fixes.mtdGrid";
    private static final String KEY_ROW_DONE = "designer.darktheme.fixes.mtdRow";

    private static Color headerSelection;
    private static Color lines;

    private MappingTableGrid() {
    }

    static boolean isMappingTableGrid(Control c) {
        if (!c.getClass().getName().equals(GRID)) {
            return false;
        }
        Object cached = c.getData(KEY_IN_EDITOR);
        if (cached instanceof Boolean) {
            return (Boolean) cached;
        }
        boolean in = false;
        for (Control p = c.getParent(); p != null; p = p.getParent()) {
            if (p.getClass().getName().startsWith(EDITOR_PACKAGE)) {
                in = true;
                break;
            }
        }
        c.setData(KEY_IN_EDITOR, Boolean.valueOf(in));
        return in;
    }

    /** Called from the Paint filter (before the grid paints) and on Skin. */
    static void fixRows(Control grid) {
        if (!isLight(grid.getForeground().getRGB())) {
            return;  // light theme: the default text is dark already
        }
        try {
            if (headerSelection == null || headerSelection.isDisposed()) {
                headerSelection = new Color(grid.getDisplay(), 0x6B, 0x6B, 0x6B);  // scroll bar knob grey
            }
            if (lines == null || lines.isDisposed()) {
                lines = new Color(grid.getDisplay(), 0x5A, 0x5A, 0x5A);  // memory indicator edge grey
            }
            // The default grid line color is dark and disappears on the dark rows
            if (grid.getClass().getMethod("getLineColor").invoke(grid) != lines) {
                grid.getClass().getMethod("setLineColor", Color.class).invoke(grid, lines);
            }
            Method getHeaderSel = grid.getClass().getMethod("getCellHeaderSelectionBackground");
            if (getHeaderSel.invoke(grid) != headerSelection) {
                grid.getClass().getMethod("setCellHeaderSelectionBackground", Color.class).invoke(grid, headerSelection);
            }
            Object[] items = (Object[]) grid.getClass().getMethod("getItems").invoke(grid);
            if (items == null || items.length == 0) {
                return;
            }
            Class<?> itemClass = items[0].getClass();
            Method getData = itemClass.getMethod("getData", String.class);
            Method setData = itemClass.getMethod("setData", String.class, Object.class);
            Method getBackground = itemClass.getMethod("getBackground");
            Method setBackground = itemClass.getMethod("setBackground", Color.class);
            for (Object item : items) {
                if (getData.invoke(item, KEY_ROW_DONE) != null) {
                    continue;
                }
                setData.invoke(item, KEY_ROW_DONE, Boolean.TRUE);
                Color bg = (Color) getBackground.invoke(item);
                if (bg != null && !bg.isDisposed() && isLight(bg.getRGB())) {
                    setBackground.invoke(item, (Color) null);  // use the grid's (dark) background
                }
            }
        } catch (Throwable t) {
            // leave the rows as they are
        }
    }

    /** A class of the mapping table editor itself (its composites). */
    static boolean isEditorClass(Control c) {
        return c.getClass().getName().startsWith(EDITOR_PACKAGE);
    }

    /** The text field Designer puts over a cell while it is edited (a child of the grid). */
    static boolean isCellEditor(Control c) {
        return c instanceof org.eclipse.swt.widgets.Text && c.getParent() != null
                && isMappingTableGrid(c.getParent());
    }

    /** Give the cell editor the grid's (dark) background instead of Designer's light one. */
    static void fixCellEditor(Control text) {
        Control grid = text.getParent();
        if (!isLight(grid.getForeground().getRGB())) {
            return;  // light theme
        }
        if (isLight(text.getBackground().getRGB())) {
            text.setBackground(grid.getBackground());
        }
    }

    private static boolean isLight(RGB rgb) {
        return (rgb.red * 299 + rgb.green * 587 + rgb.blue * 114) / 1000 > 128;
    }
}

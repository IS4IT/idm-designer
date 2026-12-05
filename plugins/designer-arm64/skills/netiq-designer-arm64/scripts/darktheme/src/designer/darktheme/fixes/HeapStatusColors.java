package designer.darktheme.fixes;

import java.lang.reflect.Field;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;

/**
 * Memory indicator (org.eclipse.ui.internal.HeapStatus, bottom left) in dark mode.
 *
 * Eclipse 4.4's HeapStatus paints with its own color fields, set once from system colors:
 * the used part with the tooltip background, which stays light in dark mode. It doesn't
 * take colors from CSS. This sets the fields to the greys of the zoom slider and the scroll
 * bar knobs: used memory #6B6B6B, free memory #4A4A4A, light text. The low-memory warning
 * color stays. Only in dark mode.
 */
final class HeapStatusColors {

    private static final String HEAP_STATUS = "org.eclipse.ui.internal.HeapStatus";
    private static final String KEY_DONE = "designer.darktheme.fixes.heapColors";

    private static Color used;
    private static Color free;
    private static Color text;
    private static Color lightEdge;
    private static Color darkEdge;

    private HeapStatusColors() {
    }

    static boolean isHeapStatus(Control c) {
        return c.getClass().getName().equals(HEAP_STATUS);
    }

    static void apply(Control heap) {
        if (heap.getData(KEY_DONE) != null) {
            return;
        }
        heap.setData(KEY_DONE, Boolean.TRUE);
        Display d = heap.getDisplay();
        if (used == null) {
            used = new Color(d, 0x6B, 0x6B, 0x6B);       // scroll bar knob / zoom box grey
            free = new Color(d, 0x4A, 0x4A, 0x4A);       // zoom track grey
            text = new Color(d, 0xEE, 0xEE, 0xEE);
            lightEdge = new Color(d, 0x5A, 0x5A, 0x5A);
            darkEdge = new Color(d, 0x2A, 0x2A, 0x2A);
        }
        set(heap, "usedMemCol", used);
        set(heap, "bgCol", free);
        set(heap, "textCol", text);
        set(heap, "markCol", text);
        set(heap, "topLeftCol", darkEdge);
        set(heap, "sepCol", darkEdge);
        set(heap, "bottomRightCol", lightEdge);
        set(heap, "armCol", lightEdge);
        heap.redraw();
    }

    private static void set(Control heap, String name, Color color) {
        try {
            Field f = heap.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(heap, color);
        } catch (Throwable t) {
            // keep Eclipse's color for this part
        }
    }
}

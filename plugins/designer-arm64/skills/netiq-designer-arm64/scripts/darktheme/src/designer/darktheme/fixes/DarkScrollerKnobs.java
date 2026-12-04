package designer.darktheme.fixes;

import org.eclipse.swt.internal.Callback;
import org.eclipse.swt.internal.cocoa.NSAppearance;
import org.eclipse.swt.internal.cocoa.NSBezierPath;
import org.eclipse.swt.internal.cocoa.NSColor;
import org.eclipse.swt.internal.cocoa.NSRect;
import org.eclipse.swt.internal.cocoa.NSScroller;
import org.eclipse.swt.internal.cocoa.OS;
import org.eclipse.swt.internal.cocoa.objc_super;

/**
 * Dark grey scroll bar knobs in dark mode.
 *
 * With "Show scroll bars: Always", macOS draws a dark track but a nearly white knob in
 * dark mode, also for plain AppKit scroll views; the scroller knob style is ignored
 * there. SWT uses its own NSScroller subclass (SWTScroller), so this adds a drawKnob
 * method to that class: in the dark appearance it draws a rounded dark grey knob,
 * otherwise (light appearance, e.g. the Policy Builder area) it calls NSScroller's own
 * drawKnob. Any failure falls back to the native knob.
 */
final class DarkScrollerKnobs {

    private static final double KNOB_GREY = 0.42;   // 107,107,107 on the ~70,70,70 track
    private static final double THICKNESS = 7;      // like the native knob

    private static Callback callback;               // must stay referenced
    private static long selDrawKnob;
    private static long nsScrollerClass;
    private static long selEffectiveAppearance;

    private DarkScrollerKnobs() {
    }

    /** Call once on the UI thread. */
    static void install() {
        if (callback != null) {
            return;
        }
        long scrollerClass = OS.objc_getClass("SWTScroller");
        if (scrollerClass == 0) {
            return;
        }
        nsScrollerClass = OS.objc_getClass("NSScroller");
        selDrawKnob = OS.sel_registerName("drawKnob");
        selEffectiveAppearance = OS.sel_registerName("effectiveAppearance");
        callback = new Callback(DarkScrollerKnobs.class, "drawKnob", 2);
        long address = callback.getAddress();
        if (address == 0 || !OS.class_addMethod(scrollerClass, selDrawKnob, address, "@:")) {
            callback.dispose();
            callback = null;
        }
    }

    /**
     * Scroll bars already on screen keep their white knob until something redraws them;
     * mark every scroller of every shell for redrawing.
     */
    static void refresh(org.eclipse.swt.widgets.Display display) {
        if (callback == null) {
            return;
        }
        for (org.eclipse.swt.widgets.Shell shell : display.getShells()) {
            refresh(shell);
        }
    }

    private static void refresh(org.eclipse.swt.widgets.Control c) {
        if (c.isDisposed()) {
            return;
        }
        if (c instanceof org.eclipse.swt.widgets.Scrollable) {
            org.eclipse.swt.widgets.Scrollable s = (org.eclipse.swt.widgets.Scrollable) c;
            redraw(s.getVerticalBar());
            redraw(s.getHorizontalBar());
        }
        if (c instanceof org.eclipse.swt.widgets.Composite) {
            for (org.eclipse.swt.widgets.Control child : ((org.eclipse.swt.widgets.Composite) c).getChildren()) {
                refresh(child);
            }
        }
    }

    private static void redraw(org.eclipse.swt.widgets.ScrollBar bar) {
        if (bar == null || bar.isDisposed()) {
            return;
        }
        try {
            java.lang.reflect.Field f = org.eclipse.swt.widgets.ScrollBar.class.getDeclaredField("view");
            f.setAccessible(true);
            Object view = f.get(bar);
            if (view instanceof org.eclipse.swt.internal.cocoa.NSView) {
                ((org.eclipse.swt.internal.cocoa.NSView) view).setNeedsDisplay(true);
            }
        } catch (Throwable t) {
            // redrawn on the next scroll anyway
        }
    }

    /** Objective-C: -[SWTScroller drawKnob] */
    static long drawKnob(long id, long sel) {
        try {
            if (isDark(id)) {
                NSRect r = new NSScroller(id).rectForPart(OS.NSScrollerKnob);
                if (r.height > r.width) {
                    r.x += (r.width - THICKNESS) / 2;
                    r.width = THICKNESS;
                    r.y += 2;
                    r.height -= 4;
                } else {
                    r.y += (r.height - THICKNESS) / 2;
                    r.height = THICKNESS;
                    r.x += 2;
                    r.width -= 4;
                }
                if (r.width > 0 && r.height > 0) {
                    NSColor.colorWithDeviceRed(KNOB_GREY, KNOB_GREY, KNOB_GREY, 1).setFill();
                    NSBezierPath.bezierPathWithRoundedRect(r, THICKNESS / 2, THICKNESS / 2).fill();
                }
                return 0;
            }
        } catch (Throwable t) {
            // fall back to the native knob
        }
        try {
            objc_super sup = new objc_super();
            sup.receiver = id;
            sup.super_class = nsScrollerClass;
            OS.objc_msgSendSuper(sup, sel);
        } catch (Throwable t) {
            // nothing drawn
        }
        return 0;
    }

    private static boolean isDark(long id) {
        long appearance = OS.objc_msgSend(id, selEffectiveAppearance);
        return appearance != 0 && new NSAppearance(appearance).name().getString().contains("Dark");
    }
}

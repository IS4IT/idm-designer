import org.eclipse.swt.SWT;
import org.eclipse.swt.internal.cocoa.NSApplication;
import org.eclipse.swt.internal.cocoa.NSEvent;
import org.eclipse.swt.internal.cocoa.OS;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.*;

/**
 * Reproducer: a lazy Tree that disposes the children of a node when it is
 * collapsed. Collapsing an expanded node with the Left arrow key crashes the
 * JVM on macOS (EXC_BAD_ACCESS in -[NSOutlineView rowForItem:] called from
 * Tree.drawInteriorWithFrame_inView).
 *
 * Usage: java -XstartOnFirstThread -cp swt.jar:. TreeCollapseCrash [auto]
 * "auto" feeds Right/Left arrow key events to NSApp itself (no Accessibility
 * permission needed); without it, press Right/Left by hand.
 */
public class TreeCollapseCrash {
	static final String PLACEHOLDER = "placeholder";

	public static void main(String[] args) {
		boolean auto = args.length > 0 && args[0].equals("auto");
		String mode = args.length > 1 ? args[1] : "children";
		Display display = new Display();
		Shell shell = new Shell(display);
		shell.setText("Tree collapse crash");
		shell.setLayout(new FillLayout());
		Tree tree = new Tree(shell, SWT.BORDER | SWT.SINGLE);
		rebuild(tree);
		tree.addListener(SWT.Expand, e -> {
			TreeItem item = (TreeItem) e.item;
			for (TreeItem child : item.getItems()) child.dispose();
			for (int i = 0; i < 30; i++) {
				TreeItem child = new TreeItem(item, SWT.NONE);
				child.setText(item.getText() + " / child " + i);
				new TreeItem(child, SWT.NONE).setText(PLACEHOLDER);
			}
		});
		final int[] collapses = {0};
		tree.addListener(SWT.Collapse, e -> {
			collapses[0]++;
			TreeItem item = (TreeItem) e.item;
			switch (mode) {
			case "rebuild":       // dispose every item, like a viewer refresh
				rebuild(tree);
				break;
			case "redraw":        // refresh with redraw off, turned back on later
				tree.setRedraw(false);
				for (TreeItem child : item.getItems()) child.dispose();
				new TreeItem(item, SWT.NONE).setText(PLACEHOLDER);
				display.asyncExec(() -> tree.setRedraw(true));
				break;
			case "redrawrebuild":
				tree.setRedraw(false);
				rebuild(tree);
				display.asyncExec(() -> tree.setRedraw(true));
				break;
			case "asyncrebuild":
				display.asyncExec(() -> rebuild(tree));
				break;
			default:              // dispose only the children of the collapsed node
				for (TreeItem child : item.getItems()) child.dispose();
				new TreeItem(item, SWT.NONE).setText(PLACEHOLDER);
			}
		});
		final int[] keys = {0};
		tree.addListener(SWT.KeyDown, e -> keys[0]++);
		shell.setSize(500, 700);
		shell.open();
		tree.setSelection(tree.getItem(0));
		tree.setFocus();

		if (auto) {
			new Thread(() -> {
				for (int round = 0; round < 40; round++) {
					int key = round % 2 == 0 ? SWT.ARROW_RIGHT : SWT.ARROW_LEFT;
					sleep(250);
					display.syncExec(() -> {
						shell.forceActive();
						tree.setFocus();
					});
					display.syncExec(() -> {
						send(key, true);
						send(key, false);
					});
				}
				sleep(1000);
				display.asyncExec(() -> {
					System.out.println("SURVIVED, mode " + mode + ", key events " + keys[0] + ", collapses " + collapses[0]);
					shell.dispose();
				});
			}).start();
		}
		while (!shell.isDisposed()) {
			if (!display.readAndDispatch()) display.sleep();
		}
		display.dispose();
	}

	static void rebuild(Tree tree) {
		tree.removeAll();
		for (int i = 0; i < 20; i++) {
			TreeItem root = new TreeItem(tree, SWT.NONE);
			root.setText("Node " + i);
			new TreeItem(root, SWT.NONE).setText(PLACEHOLDER);
		}
		tree.setSelection(tree.getItem(0));
	}

	/* Builds a key event from a CGEvent and dispatches it inside this process. */
	static void send(int key, boolean down) {
		short macKey = (short) (key == SWT.ARROW_LEFT ? 123 : 124);
		long cgEvent = OS.CGEventCreateKeyboardEvent(0, macKey, down);
		long nsEvent = OS.objc_msgSend(OS.class_NSEvent, OS.sel_registerName("eventWithCGEvent:"), cgEvent);
		NSApplication.sharedApplication().sendEvent(new NSEvent(nsEvent));
		OS.CFRelease(cgEvent);
	}

	static void sleep(long ms) {
		try { Thread.sleep(ms); } catch (InterruptedException e) { }
	}
}

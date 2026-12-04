import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/**
 * Reproducer for full-selection.patch, without Designer.
 *
 * A StyledText with SWT.FULL_SELECTION (as every JFace source viewer creates it)
 * selects all text; the program then copies the widget into an image and counts
 * the pixels behind the second line that have the selection color.
 *
 * Unpatched SWT 3.116.100 on macOS: "selected pixels: 0" (the selection is not
 * drawn on lines that are selected up to their end). Patched: about 90.
 * Without SWT.FULL_SELECTION (argument "nofull") both draw the selection.
 *
 *   javac -cp <swt-host.jar>:<swt-fragment.jar> FullSelectionInvisible.java
 *   java -XstartOnFirstThread -cp <swt-host.jar>:<swt-fragment.jar>:. FullSelectionInvisible [nofull]
 */
public class FullSelectionInvisible {

    public static void main(String[] args) {
        final boolean full = !(args.length > 0 && args[0].equals("nofull"));
        final Display display = new Display();
        Shell shell = new Shell(display);
        shell.setSize(500, 200);
        shell.setLayout(new FillLayout());
        final StyledText text = new StyledText(shell, SWT.MULTI | (full ? SWT.FULL_SELECTION : 0));
        final Color selection = new Color(display, 70, 98, 128);
        text.setBackground(new Color(display, 47, 47, 47));
        text.setForeground(new Color(display, 170, 170, 170));
        text.setSelectionBackground(selection);
        text.setSelectionForeground(new Color(display, 255, 255, 255));
        String line = "        <token-text name=\"x\">abc</token-text>";
        text.setText(line + "\n" + line + "\n" + line);
        shell.open();
        text.setSelection(0, text.getCharCount());
        display.timerExec(800, new Runnable() {
            @Override
            public void run() {
                Image image = new Image(display, text.getSize().x, text.getSize().y);
                GC gc = new GC(text);
                gc.copyArea(image, 0, 0);
                gc.dispose();
                ImageData data = image.getImageData();
                int y = text.getLineHeight() * 3 / 2;  // middle of the second line
                int end = text.getLocationAtOffset(text.getOffsetAtLine(1) + line.length()).x;
                int selected = 0;
                for (int x = 1; x < end; x++) {
                    RGB c = data.palette.getRGB(data.getPixel(x, y));
                    if (Math.abs(c.red - 70) < 12 && Math.abs(c.green - 98) < 12 && Math.abs(c.blue - 128) < 12) {
                        selected++;
                    }
                }
                System.out.println((full ? "FULL_SELECTION" : "no FULL_SELECTION") + ", selected pixels: " + selected);
                image.dispose();
                System.exit(0);
            }
        });
        while (!shell.isDisposed()) {
            if (!display.readAndDispatch()) {
                display.sleep();
            }
        }
    }
}

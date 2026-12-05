# SWT bug fixes for the arm64 copy

SWT is open source (EPL-2.0). The patches here change only SWT, no OpenText code.
`build-swt-fragment.sh` downloads the SWT 3.116.100 sources from Maven Central
(pinned SHA-256), applies every `*.patch`, compiles the changed classes with
javac 8 and builds the fragment
`org.eclipse.swt.cocoa.macosx.aarch64_3.116.100.v20210602-2209-fixes3.jar`
from them (the Eclipse signature is removed because it no longer matches).
`convert.sh` runs the script after installing the JRE; `--no-swt-patches` keeps
the original fragment.

Patches in this folder:

| Patch | Fixes |
|---|---|
| `tree-stale-cell.patch` | Crash when collapsing a tree node with the keyboard |
| `full-selection.patch` | Selection invisible in text editors (all JFace source editors) |
| `tab-selected-text.patch` | Selected tab white with an unreadable label in dark mode (e.g. driver properties) |

Up to 2026-12-04 the fragment had only the tree fix and the version suffix
`-treefix1`; with the second fix it was `-fixes2`, with the third it is
`-fixes3`.

Never leave both fragments in `plugins/`: OSGi would attach both to the host.
After swapping them, start Designer once with `-clean`.

To patch an existing arm64 copy by hand (the script needs the original
fragment; if the copy already has a patched one, download the original
`org.eclipse.swt.cocoa.macosx.aarch64-3.116.100.jar` from Maven Central):

```bash
I=~/Applications/Designer-arm64
./build-swt-fragment.sh $I/plugins/org.eclipse.swt_3.116.100.v20210602-2209.jar \
  $I/plugins/org.eclipse.swt.cocoa.macosx.aarch64_3.116.100.v20210602-2209.jar \
  $I/jre/bin /tmp/swt-out
mkdir -p $I/swt-orig
mv $I/plugins/org.eclipse.swt.cocoa.macosx.aarch64_3.116.100.v20210602-2209.jar $I/swt-orig/
cp /tmp/swt-out/*.jar $I/plugins/
$I/Designer.app/Contents/MacOS/Designer -clean
```

## tree-stale-cell.patch: crash when collapsing with the keyboard

**Symptom (Designer):** in the Outline view, collapse an expanded driver with the
Left arrow key: Designer disappears at once. With the mouse it doesn't happen,
and expanding with Right doesn't either.

**Crash signature** (macOS crash report, main thread):

```
EXC_BAD_ACCESS (SIGABRT after SIGSEGV), KERN_INVALID_ADDRESS, sometimes "possible pointer authentication failure"
Foundation  probeGC
Foundation  -[NSConcreteMapTable objectForKey:]
AppKit      -[NSOutlineView rowForItem:]
libswt-pi-cocoa  OS.objc_msgSend(JJJ)
  (Java) org.eclipse.swt.widgets.Tree.drawInteriorWithFrame_inView
libswt-pi-cocoa  proc_CALLBACK_drawInteriorWithFrame_inView
AppKit      -[NSTextFieldCell drawWithFrame:inView:]
AppKit      -[NSWrapperCellView drawRect:]
...         CA::Transaction::flush (drawing during the Core Animation commit)
```

**Cause (SWT):** `Tree.outlineView_willDisplayCell_forTableColumn_item` stores
the raw pointer of the `SWTTreeItem` in the data cell's `SWT_ROW` ivar. Recent
AppKit versions wrap cell-based outline views in `NSWrapperCellView`s and draw
them later, during the Core Animation commit, using a copy of the cell. If an
item is disposed in the meantime, `TreeItem.releaseHandle()` releases its handle
via `autorelease`; after the next pool drain, `SWT_ROW` in the cell copy points
to freed memory. `Tree.drawInteriorWithFrame_inView` sends that pointer to
`-[NSOutlineView rowForItem:]` (and `Tree.cellSize` to `display.getWidget()`),
which crashes. It triggers reliably when a program disposes children in a
`Collapse` listener under `setRedraw(false)`: SWT then doesn't reload the outline
view (`reloadPending`), but AppKit keeps drawing the old rows.

The code is unchanged in current SWT `master`, so a newer SWT release doesn't fix it.

**Fix:** `TreeItem` keeps a set of handle ids that haven't been deallocated yet
(added in `register()`, removed in `dealloc`). `Tree` checks an id from `SWT_ROW`
against this set before sending it a message, and otherwise skips drawing or
measuring. Everything runs on the UI thread, so no locking is needed. If an
address is reused for a new item, that's harmless: the object is alive, and
`rowForItem:` returns a real row or -1.

**Reproducible without Designer:** `TreeCollapseCrash.java` (in this folder). A
tree whose `Collapse` listener disposes the children under `setRedraw(false)`;
with `auto` the program creates the arrow key events itself (CGEvent →
`NSApp sendEvent:`, no Accessibility permission needed).

```bash
J=~/Applications/Designer-arm64/jre/bin
FRAG=$(ls ~/Applications/Designer-arm64/plugins/org.eclipse.swt.cocoa.macosx.aarch64_*.jar)
$J/javac -cp $FRAG TreeCollapseCrash.java
$J/java -XstartOnFirstThread -cp $FRAG:. TreeCollapseCrash auto redraw
```

Result on 2026-12-04 (macOS 27.2, Zulu 8u514 aarch64): the original fragment
crashed in 3 of 3 runs with the same stack; `-treefix1` (this fix alone) survived 3 of 3 runs and
all other modes (`children`, `rebuild`, `asyncrebuild`, `redrawrebuild`).

### Upstream (tree-stale-cell)

| Date | Status |
|---|---|
| 2026-12-04 | No issue or PR about this crash found in `eclipse-platform/eclipse.platform.swt` (searched: `rowForItem`, `drawInteriorWithFrame_inView`, `SWT_ROW`, `NSWrapperCellView`, Tree crash on collapse). Related, but a different symptom: [#2194](https://github.com/eclipse-platform/eclipse.platform.swt/issues/2194) (NPE in `Tree.checkData` from stale item ids in `NSOutlineView` callbacks, no reproducer, open). |
| | No issue planned: too much effort for a bug that has apparently gone unnoticed so far. |

## full-selection.patch: selection invisible in text editors

**Symptom (Designer):** in the DirXML Script source editor, the XSLT editor and
the ECMAScript editor, selecting several lines shows the selection only in the
indentation and on the last selected line; over the text of the other lines it
is invisible. It doesn't depend on colors or themes. The bug appeared with
macOS 26.1.

**Cause (SWT):** JFace creates every source viewer's `StyledText` with
`SWT.FULL_SELECTION`. For each line that is selected up to its end,
`StyledTextRenderer` passes `FULL_SELECTION | LAST_LINE_SELECTION` to
`TextLayout.draw()`, which appends a rectangle `0x7fffffff` points wide (to the
right edge) to the same `NSBezierPath` as the selection rectangles and fills the
path once. Since macOS 26.1, `NSBezierPath.appendBezierPathWithRect` no longer
handles a rectangle that large, so nothing of the selection is drawn on those
lines. The last line of a selection
gets no such rectangle and is drawn correctly.

**Fix:** an exact backport of the upstream fix: the extension rectangle is
`OS.MAX_TEXT_CONTAINER_SIZE` (5,000,000) points wide instead of `0x7fffffff`.
The constant already exists in SWT 3.116 (`TextLayout` uses it for its text
container); the widget clips the rectangle anyway.

**Reproducible without Designer:** `FullSelectionInvisible.java` (in this
folder) selects all text in a `StyledText`, copies the widget into an image and
counts the selection-colored pixels behind the second line.

```bash
J=~/Applications/Designer-arm64/jre/bin
P=~/Applications/Designer-arm64/plugins
CP=$(ls $P/org.eclipse.swt_3.116*.jar):$(ls $P/org.eclipse.swt.cocoa.macosx.aarch64_*.jar)
$J/javac -cp $CP FullSelectionInvisible.java
$J/java -XstartOnFirstThread -cp $CP:. FullSelectionInvisible          # with FULL_SELECTION
$J/java -XstartOnFirstThread -cp $CP:. FullSelectionInvisible nofull   # without
```

Result on 2026-12-05 (macOS 27.2, Zulu 8u514 aarch64): original fragment 0
selected pixels with `FULL_SELECTION` (126 without), `-fixes2` with the
backport 126 in both cases.
Also checked with styled text (syntax colors), the Monaco font and scroll bars.

### Upstream (full-selection)

| Date | Status |
|---|---|
| 2025-10-29 | Fixed upstream: [#2621](https://github.com/eclipse-platform/eclipse.platform.swt/issues/2621) "[macOS 26.1] Multiline selection highlighing is visually broken", commit [0427abd](https://github.com/eclipse-platform/eclipse.platform.swt/commit/0427abd4df52) (`0x7fffffff` → `OS.MAX_TEXT_CONTAINER_SIZE`). `full-selection.patch` is a backport of that commit. |

## tab-selected-text.patch: selected tab label unreadable in dark mode

**Symptom (Designer):** in tab folders such as the driver properties ("Driver
Module | Authentication | … | Global Configurations"), the selected tab is
white in dark mode and its label is invisible or barely readable: light text
on white.

**Cause (SWT/macOS):** since macOS 11 the selected tab of an `NSTabView` is
drawn white in light and dark mode; no appearance changes that (checked with
Aqua, DarkAqua and VibrantDark). `TabItem.updateText` draws the selected label
with `display.selectedControlTextColor`, which is white in dark mode, or with
the folder's own foreground color if it has one (the Eclipse Dark theme sets a
light one).

**Fix:** in dark mode `TabItem.drawLabelInRect` paints a dark rounded segment
(#3C3F41, the Eclipse Dark theme's control grey) over the white one before drawing the
label, and the selected label uses the light alternate selected text color (or
the folder's foreground). The unselected tabs and light mode are unchanged.

**Checked without Designer** (macOS 27.2): a `TabFolder` in dark mode with the
Dark theme's light foreground, rendered into an image with the first, a middle
and the last tab selected: before, light text on white; after, light text on a
dark segment that covers the white one completely.

### Upstream (tab-selected-text)

| Date | Status |
|---|---|
| 2026-12-05 | Not searched yet. |

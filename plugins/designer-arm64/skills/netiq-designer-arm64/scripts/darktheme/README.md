# Dark mode for the arm64 copy

The arm64 copy follows macOS dark mode; the x86 original never did. This folder
holds what `convert.sh` adds so that Designer is usable with the Eclipse **Dark**
theme: the Eclipse 4.20 themes, adapted for Designer's Eclipse 4.4
(`adapt-themes.sh`), and the plugin `designer.darktheme.fixes` for Designer's own
editors (`build.sh`). `--no-dark-theme` skips both.

## Why the arm64 copy turns dark

macOS decides per app whether it may use dark mode, by the SDK version recorded
in the main executable. The original launcher (Eclipse 4.4) was built against a
pre-10.14 SDK, so macOS always draws it light. The arm64 launcher from Eclipse
4.20 is built against SDK 11.1, so Designer follows the system setting. SWT
3.116 then draws native controls dark, while Designer and Eclipse 4.4 still set
many colors directly for a light look. The result is a mixed, partly unreadable
palette.

Forcing light mode for Designer only (`defaults write com.netiq.designer.arm64
NSRequiresAquaSystemAppearance -bool yes`) was tried and works, but turns menus,
dialogs and scrollbars light again. This plugin keeps real dark mode instead.

## What gets installed

| Part | Source | Purpose |
|---|---|---|
| `org.eclipse.ui.themes_1.2.1400.v20210315-1604-designer3.jar` | Eclipse 4.20 update site, pinned SHA-256, adapted by `adapt-themes.sh` | The Eclipse themes, including **Dark**. Designer's product asks for the theme engine but ships without the themes, so Preferences → General → Appearance has no theme choice. |
| `org.eclipse.e4.ui.workbench.renderers.swt_0.12.1.v20140903-1023-designer1.jar` | Designer's own renderer bundle, rebuilt by `build-renderer.sh` with `ctabrendering-hot.patch` (source from the Eclipse 4.4.1 update site, pinned SHA-256) | Replaces the original: a hovered, unselected tab is no longer filled white in the Dark theme. |
| `designer.darktheme.fixes_<version>.jar` | built from this folder | The fixes for Designer's own editors, see below. |

### Why the 4.20 themes

Eclipse 4.4 (Luna, 2014) shipped the first Dark theme; 4.5 to 4.20 reworked it
(colors, tabs, forms, dialogs, editor and workbench colors). The 4.20 themes are
the same release as the arm64 copy's SWT and launcher, and they expect what the
arm64 copy has: native dark mode drawn by macOS. The bundle only requires
`org.eclipse.e4.ui.css.swt.theme` (no version), so it resolves on Luna.

`adapt-themes.sh` makes four changes, each found while testing in Designer:

1. **Theme entry for macOS 10.11–10.13** (attribute `os_version`) removed: Luna
   doesn't know the attribute and would see two Mac Dark themes.
2. **`unset`** removed from `css/e4-dark_mac.css`: since 4.18 it resets buttons
   to the native look; Luna's engine turns the unknown value into black, so
   buttons, checkboxes and radio buttons in dialogs were black on black. Without
   it they get the general Dark colors.
3. **Pseudo-class `:org-eclipse-ui-themes`** removed from the
   `IEclipsePreferences` selectors (added in 4.5, bug 466075): Luna skipped both
   blocks, so the editor colors (near-white current line, background,
   selection, line numbers, …) and workbench colors weren't applied. Side
   effect: EGit 4.6 also sets `org-eclipse-ui-workbench` preferences, and
   without the pseudo-class only one of the two blocks wins (minor colors such
   as hyperlinks and content assist; Luna's own Dark theme had the same overlap).
4. **Signature** removed (it no longer matches), version suffix `-designer3`.

What doesn't work on Luna (ignored, nothing breaks): about 15 CSS properties
the Luna engine doesn't know, e.g. Tree/Table header colors, link color, the
selected-tab highlight line, the Forms title bar, the toggle colors of minimized
stacks, and the `[swt-lines-visible=true]` selector. Anything that needs a newer
engine (the newer tab renderer, theme-aware icons) isn't portable without
replacing large parts of Designer's workbench.

### Why the tab renderer is patched

Eclipse 4.4's `CTabRendering.drawUnselectedTab` fills a hovered (`SWT.HOT`),
unselected tab with the hard-coded system color white. Eclipse 4.5 made the
color configurable (`swt-unselected-hot-tab-color-background`, bug 465711), which
Luna's CSS engine doesn't know, so no theme can change it. Supplying a renderer
subclass through `swt-tab-renderer` was tried first, but the theme's own rule
won and the subclass was never used. `ctabrendering-hot.patch` changes the one
place instead: on a dark tab folder the hover fill is `#161616` (the 4.20 Dark
color) with a dark border; on a light tab folder it stays white as before.
`build-renderer.sh` checks that the installation has exactly the Eclipse 4.4.1
renderer jar (pinned SHA-256), compiles only `CTabRendering.java` from the
matching source bundle, replaces those classes in a copy of the jar, removes
the signature and appends `-designer1` to the version (the version ranges of
the bundles that use it, `[0.10.0,1.0.0)` and `0.9.1`, still match).

## What the plugin fixes

Only active with the Eclipse Dark theme selected (the CSS) or in macOS dark mode
(the code). No OpenText code is changed.

- **XML/XSLT source editor** (`css/wst-xml-dark.css`): Designer's XML editor uses
  the WST XML highlighter; the Dark theme has no colors for it, so the light
  defaults (dark blue, purple, teal) end up on black. The stylesheet sets syntax
  colors for a dark background, via the theme's preference support.
- **ECMAScript editor** (`css/ecmascript-dark.css`): Designer's ECMAScript editor
  uses the old WST JavaScript highlighter (bundle
  `com.novell.core.wst.javascript.ui`), whose light defaults (dark red keywords,
  blue strings) are hard to read on the dark background. The stylesheet sets the
  Eclipse Dark theme's Java colors: orange bold keywords, teal strings, green
  italic comments; other code keeps the editor's text color.
- **Push buttons**: OK, Cancel, Finish and the like get the dialog's own
  background in the Dark theme and blend in; they get a darker background
  (#3C3F41), set in code after the theme has styled them (a CSS rule with
  `[style~='SWT.PUSH']` didn't match in Luna). This includes OK/Cancel of the
  inline editor panels in the builder dialogs; checkboxes, radio buttons and
  buttons in the light Policy Builder areas are not affected.
- **Policy Builder** (main window): it paints a fixed light palette
  (`com.novell.core.CoreColors`) but takes text and native control colors from
  the system, so in dark mode the text is white on light rows and the toolbars
  behind the enable/trace icons are black. The plugin gives the Policy Builder
  area the light (Aqua) appearance, replaces dark system colors there with
  their light equivalents (again on every repaint, because Designer resets text
  colors on enable/disable), and gives theme-colored containers, toolbars and the
  And/Or button the row color. The policy header above the rules stays dark.
- **Builder dialogs** (Actions/Conditions Builder): they show the same light
  rows as the Policy Builder, so the same fixes apply there, limited to the row
  area (the rest of the dialog keeps the Dark theme). The row widgets themselves
  (builders.*BuilderWidget) get the Dark theme background, which showed as a
  dark strip left of and under each row; they get their row color (from the
  row's text widget), as do dark leftovers inside the rows; the inline editor
  panel stays dark. The container holding the rows (e.g. the action list) gets a
  lighter tint of the row color instead of the dark gaps, like the group frame
  in the Conditions Builder.
- **Argument Builder** (dialog): the expression tree paints its text in fixed
  black (white when selected), so the tree keeps its white background. The
  Editor panel paints Designer's light palette under dark labels and fields; it
  gets the dark color of the dialog around it.

- **Mapping table editor**: a Nebula Grid whose rows get a light cyan background
  from Designer while their text keeps the grid default, which the Dark theme
  makes light grey. The plugin removes the light row background (rows use the
  grid's dark background with the theme's light text) and gives the header of
  the selected column and row the scroll bar knob grey (#6B6B6B) instead of
  light blue-grey. The grid lines get a visible grey (#5A5A5A), as their default
  disappears on the dark rows. The cell editor gets the grid's dark background,
  and unlike the Policy Builder the editor stays in the dark appearance (light
  text selections were unreadable).
- **Modeler zoom slider** (in the modeler's control bar and the zoom toolbar
  item): it paints its track with a static color from a light system color and
  its "100%" box with the toolbar background and fixed black text, plus a light
  texture over the track. In the Dark theme the plugin sets the track to dark
  grey, removes the texture and, only while the slider paints, lets the box read
  the same dark grey as the scroll bar knobs (the toolbar's background field is
  set and restored directly, without a redraw). Right after the slider's paint
  code the box is redrawn flat (its 3D edge uses draw2d's fixed white) with the
  percentage in light grey (#EEEEEE) instead of fixed black.
- **Modeler background**: the modeler sets its canvas color from its own color
  theme (`ThemeManager…getModelerBackground()`), but the Dark theme lists
  `FigureCanvas` in its general rule, so each time Eclipse re-applies the styles
  (e.g. when the editor becomes active) the canvas turned dark. The plugin
  remembers a canvas that has shown the modeler color and sets it back.
- **Memory indicator** (bottom left, `HeapStatus`): Eclipse 4.4 paints it with its
  own colors from system colors (a light bar) and ignores CSS. In dark mode the
  plugin sets the zoom slider greys: used memory #6B6B6B, free memory #4A4A4A,
  light text; the low-memory warning color stays.
- **Driver parameters** (driver properties and other `gcvwidgets` editors): the
  parameter widgets and their help buttons get no theme color and no background
  of their own, so SWT drew them with the system default around the themed
  labels and fields: alternating dark bands. They get their parent's background.
- **Policy flow** ("fishbone" in the Outline view, `PolicyFlowPage`): Designer
  sets the flow canvas to its form background (245,243,236), the image's own
  cream; the Dark theme overwrote it with dark grey. The plugin restores it,
  with black text for the driver name above the flow.
- **GEF palette** (e.g. in the modeler): GEF draws the selected and hovered
  entry with fixed light blue/orange under the theme's light text. In dark mode
  the values of those two color objects are changed in place (`Color.handle`;
  the fields are final): selected #6B6B6B, hover #4A4A4A. The drawer headers
  ("Cloud", "Database", ...) get a dark gradient (#4A4A4A to #3C3F41) the same
  way; their thin white highlight line uses draw2d's shared white and stays.
- **Scroll bar knobs**: with "Show scroll bars: Always", macOS draws a dark
  track but a nearly white knob in dark mode, also in plain AppKit scroll views,
  and ignores the knob style there. The plugin adds a `drawKnob` method to SWT's
  scroller class (`SWTScroller`, via SWT's `Callback`): in the dark appearance it
  draws a rounded dark grey knob (107,107,107), otherwise it calls the native
  `drawKnob` (light knobs in the light Policy Builder area stay native).

Every fix is wrapped, so a failure can never stop an editor from opening.
Designer's own widget classes are never recolored through `setBackground` while
they are being built (their overrides can fail at that point).

## After installing

Select Preferences → General → Appearance → Theme: **Dark** and restart
Designer. In the Light/Classic theme, the CSS part is inactive; Eclipse 4.4
keeps the XML colors it applied once, so use **Restore Defaults** under XML →
XML Files → Editor → Syntax Coloring after switching back.

## Build and install by hand

```bash
I=~/Applications/Designer-arm64
curl -fsSLO https://download.eclipse.org/eclipse/updates/4.20/R-4.20-202106111600/plugins/org.eclipse.ui.themes_1.2.1400.v20210315-1604.jar
shasum -a 256 org.eclipse.ui.themes_1.2.1400.v20210315-1604.jar  # ef298ea18df5b0830db172895273d8a1f01ece616d359855d8ad317a263963ab
./adapt-themes.sh org.eclipse.ui.themes_1.2.1400.v20210315-1604.jar $I/jre/bin /tmp/darktheme
./build.sh $I /tmp/darktheme
./build-renderer.sh $I /tmp/darktheme
mkdir -p $I-orig
mv $I/plugins/org.eclipse.e4.ui.workbench.renderers.swt_0.12.1.v20140903-1023.jar $I-orig/
rm -f $I/plugins/org.eclipse.ui.themes_*.jar $I/plugins/designer.darktheme.fixes_*.jar
cp /tmp/darktheme/*.jar $I/plugins/
```

All three are singleton bundles: keep only one `org.eclipse.ui.themes_*`, one
`org.eclipse.e4.ui.workbench.renderers.swt_*` and one
`designer.darktheme.fixes_*` in `plugins/`. `Designer.ini` already contains
`-clean`, so the next start picks the jars up. To remove: delete the themes and
fixes jars, put the original renderer jar back instead of the `-designer1` one,
and restart.

## Limits

- Tested with Designer CE 25.2 (4.10.1, build 20250709) on macOS 27.2: policy
  editor (rules, conditions, actions, And/Or, enable/trace icons), Argument
  Builder (expression tree, Editor panel), XSLT and DirXML Script source editors
  (colors, current line, selection), Preferences dialog, tab hover.
- Other Designer editors and dialogs (mapping tables, filters, modeler, …) may
  still show mixed colors; the same approach can be extended to them.
- Invisible selections in text editors were an SWT bug, not a theme problem:
  see `../swt-patches/README.md` (`full-selection.patch`).

# How we get there

Designer only exists as an x86_64 app for macOS, and macOS 28 drops Rosetta. We
want to keep Designer exactly as it is and only swap what really has to be
swapped. When you move an app from x86_64 to arm64, those are the native parts;
plain Java runs anywhere. So the plan is simple: find the native parts, replace
them one at a time, start Designer, and see what breaks next.

## Finding the native parts

The bundled JRE in `jre/` is the obvious one. For the rest we let `file` look at
everything outside `jre/` and `configuration/` (that's just Eclipse's cache) and
list the native libraries packed into jars. On Designer CE 25.2 that turns up:

- `Designer.app` and `org.eclipse.equinox.launcher.cocoa.macosx.x86_64` – the
  launcher
- the SWT libraries in `org.eclipse.swt.cocoa.macosx.x86_64_3.106.2…jar`
- `FormBuilder.app`, twice (`plugins/` and `packages/eclipse/plugins/`), with 35
  Mach-O files each
- a JNA library in `com.novell.core.versioncontrol_*/lib/jna.jar`, the SVN plugin

## JRE and launcher

Designer comes with Java 8, so we take Zulu 8 for arm64 from Azul, the same
Java version as the original.

The native launcher is x86_64 too. Eclipse 4.20 is the first release with a
native arm64 launcher for macOS, the same release as the SWT below. We take its
`eclipse` executable as `Designer.app/Contents/MacOS/Designer`, plus its launcher
library fragment and the matching launcher jar 1.6.200. The library and the jar
have to come from the same release; with Designer's old launcher jar the start
fails with a `NoSuchMethodError` in `JNIBridge`.

This launcher reads its ini from `Contents/Eclipse/` instead of `Contents/MacOS/`,
so `Designer.ini` moves there and gets `-startup`, `--launcher.library` and `-vm`
pointing to the new parts. Everything else in `Designer.app` stays as in the
original. The Eclipse signature doesn't match Designer's `Info.plist`, and Apple
silicon only runs signed code, so the app gets an ad-hoc signature. Designer then
starts like any other app, with its splash screen and a bouncing Dock icon.

## SWT

We also need an arm64 SWT that still runs on Java 8. On Maven Central the first
`org.eclipse.swt.cocoa.macosx.aarch64` release is 3.116.100, and everything after
it needs Java 11 or newer. That leaves exactly one choice: SWT 3.116.100.

## TableTree

With the new JRE and SWT, Designer throws:

```
java.lang.NoClassDefFoundError: org/eclipse/swt/custom/TableTreeItem
```

The class simply isn't in SWT 3.116.100 any more; the old SWT jar still has the
`TableTree*` classes. So we put them, unchanged, into a small fragment for
`org.eclipse.swt`. After that the workbench comes up without errors.

## The crash when collapsing a tree node

In daily use, Designer vanished when an expanded node in the Outline view was
collapsed with the Left arrow key. The macOS crash report shows the main thread
in `-[NSOutlineView rowForItem:]`, called from SWT's
`Tree.drawInteriorWithFrame_inView` while Core Animation draws an
`NSWrapperCellView`. Reading the open SWT source explains it: SWT keeps the raw
pointer of the tree item in the drawn cell, and AppKit draws a copy of that cell
after the item has been disposed and freed. A small standalone SWT program
(a tree that disposes children on collapse under `setRedraw(false)`) crashes the
same way, without Designer. Current SWT has the same code, so we patch SWT
3.116.100 itself: `scripts/swt-patches/` (patch, build script, reproducer,
details).

## The restart

On the first start with a new JRE, Designer shows its usual dialog that files
are missing from the JRE's endorsed directory, copies them and wants to restart.
It then exits with code 23, which is Eclipse's restart code (`EXIT_RESTART`; 24
is `EXIT_RELAUNCH`), and the native launcher restarts on those codes.
`convert.sh` copies the endorsed jars from the old JRE up front, so the dialog
doesn't come up at all.

## FormBuilder

The 35 Mach-O files in `FormBuilder.app` all belong to Electron: the `Frameworks`
folder has `Electron Framework.framework` and the `FormBuilder Helper*.app`
helpers, and the framework's `Info.plist` says 23.0.0. `app.asar` lists no native
`.node` modules, so only the Electron runtime has to go.

That's the standard layout from Electron's application distribution docs. We
take the arm64 build of Electron 23.0.0 (checksum from its `SHASUMS256.txt`),
rename the main binary and helpers to the FormBuilder names, and keep the
`Info.plist` files, `app.asar`, the icon and `commons/` as they are. Apple
requires every executable on Apple silicon to be signed, and an ad-hoc signature
is enough, so the app gets one. FormBuilder then starts standalone with all its
Electron processes. Opening it from a workflow isn't tested.

## Dark mode

In macOS dark mode the arm64 copy came up with a mixed palette, while the x86
original stays light. The original launcher has no SDK version load command and
links AppKit from the 10.5 era; the Eclipse 4.20 launcher records SDK 11.1. macOS
keeps apps built before 10.14 in the light appearance and lets newer ones follow
the system, so the new launcher opts Designer into dark mode.

Designer's product definition asks for the CSS theme
`org.eclipse.e4.ui.css.theme.e4_default`, but the plugin that defines the themes,
`org.eclipse.ui.themes`, isn't installed. Adding it from Eclipse 4.4.1 (the
release of Designer's platform) brings the Dark theme back. The 4.20 version of
the bundle fits better: same release as SWT and the launcher, seven years of
Dark theme work, made for native dark mode, and it resolves on Luna. Comparing
its CSS with the property names in Luna's CSS bundles (as strings in the class
files and `plugin.xml`) showed that only about 15 properties are unknown to Luna
and simply ignored. Testing in Designer found three things Luna reads
differently: `unset` becomes black (buttons black on black), the 4.5
pseudo-class `:org-eclipse-ui-themes` makes Luna skip the editor and workbench
preference blocks (near-white current line), and the `os_version` attribute is
unknown (two Mac Dark themes). `darktheme/adapt-themes.sh` removes all three. Three places still
needed work, each found by reading the bytecode with `javap` and by dumping the
widget tree with colors and effective appearance from a small diagnostic plugin:

- The XML/XSLT editor is a WST `StructuredTextEditor`; the Luna Dark theme has no
  colors for WST XML, so the light defaults stay on the black background. A
  stylesheet contributed to the Dark theme sets them through the theme's
  `IEclipsePreferences` support.
- The Policy Builder paints its rows from a fixed light palette
  (`com.novell.core.CoreColors`), draws its text itself with the system
  `COLOR_WIDGET_FOREGROUND` (white in dark mode, reset on every enable/disable),
  and uses native toolbars and buttons that macOS draws dark. CSS can't reach
  that, so a startup plugin gives the Policy Builder's `NSView` the Aqua
  appearance (`setAppearance:`; native children inherit it) and corrects dark
  system and theme colors there on every paint.
- The Argument Builder's expression tree draws its text in hard-coded black, so
  the tree keeps its white background; its Editor panel gets the dialog's dark
  color.

Selections in the source editors were still invisible over the text. The
editors' colors were right (a diagnostic dump of the `StyledText` showed no
opaque style backgrounds), and a standalone `StyledText` reproduced it as soon as
`SWT.FULL_SELECTION` was set, which every JFace source viewer uses. The cause is
in SWT's `TextLayout.draw`: a `0x7fffffff`-wide rectangle in the selection path,
which Core Graphics drops. That's `swt-patches/full-selection.patch`.

Hovering an unselected tab still turned it white: Luna's `CTabRendering` fills
the hovered tab with `SWT.COLOR_WHITE`, and the CSS property that 4.5 added for
it doesn't exist in Luna. A renderer subclass set through `swt-tab-renderer` was
never used (a dump of the tab folders' renderers showed the original class), so
`darktheme/build-renderer.sh` patches that one line in the renderer bundle,
built from the matching 4.4.1 source bundle (Designer's jar is byte-identical to
the Eclipse release).

One trap: calling `setBackground` on Designer's own widget classes during
`SWT.Skin` hits overrides that aren't ready yet (an NPE in
`AbstractEditor.setBackground` stopped the policy editor from opening). The
plugin therefore only recolors plain SWT widgets there and wraps every fix.
Everything is in `scripts/darktheme/`; `convert.sh` builds and installs it.

## SVN

The JNA library sits in the SVN plugin. We don't use SVN any more, so we don't
look into it any further. The SVNKit FAQ says SVNKit uses JNA only optionally and
falls back to slower calls without it, so SVN may well work. Try it yourself.

## Links

- Eclipse launcher:
  https://help.eclipse.org/latest/topic/org.eclipse.platform.doc.isv/reference/misc/launcher.html
- Eclipse 4.20 platform for macOS aarch64 (source of the arm64 launcher):
  https://archive.eclipse.org/eclipse/downloads/drops4/R-4.20-202106111600/
- Eclipse runtime options (`-startup`, `--launcher.library`, `-vm`, `-data`, `-clean`):
  https://help.eclipse.org/latest/topic/org.eclipse.platform.doc.isv/reference/misc/runtime-options.html
- `eclipse.ini` format: https://wiki.eclipse.org/Eclipse.ini
- `IApplication` exit codes:
  https://help.eclipse.org/latest/topic/org.eclipse.platform.doc.isv/reference/api/org/eclipse/equinox/app/IApplication.html
  and their values in the Equinox source:
  https://github.com/eclipse-equinox/equinox/blob/master/bundles/org.eclipse.equinox.app/src/org/eclipse/equinox/app/IApplication.java
- SWT for macOS aarch64 on Maven Central:
  https://repo1.maven.org/maven2/org/eclipse/platform/org.eclipse.swt.cocoa.macosx.aarch64/
- Azul Zulu 8 for macOS arm64:
  https://www.azul.com/downloads/?version=java-8-lts&os=macos&architecture=arm-64-bit&package=jdk
- Electron application distribution:
  https://www.electronjs.org/docs/latest/tutorial/application-distribution
- Electron 23.0.0 release with `SHASUMS256.txt`:
  https://github.com/electron/electron/releases/tag/v23.0.0
- Apple, code signing on Apple silicon:
  https://developer.apple.com/documentation/macos-release-notes/macos-big-sur-11_0_1-universal-apps-release-notes
- SVNKit FAQ: https://wiki.svnkit.com/SVNKit_FAQ

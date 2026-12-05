---
name: netiq-designer-arm64
description: >
  Run OpenText (NetIQ) Designer for Identity Manager natively on Apple Silicon
  (arm64), without Rosetta and without a VM, including FormBuilder. Use when the
  user wants to start Designer on an M-series Mac, asks what happens to Designer
  when macOS drops Rosetta / x86 apps (macOS 28), starts Designer with an arm64
  JRE and gets SWT or UnsatisfiedLinkError failures, FormBuilder doesn't start on
  the Mac, wants to rebuild an existing arm64 copy after a Designer patch, or the
  arm64 copy looks wrong in macOS dark mode (unreadable Policy Builder, Argument
  Builder or XSLT colors).
version: 1.4.0
---

# Designer natively on Apple Silicon (arm64)

Designer is an Eclipse 4.4 RCP application (2014) with an x86_64 JRE (Java 8). On
macOS it runs only through Rosetta, and macOS 28 no longer supports x86 apps.
`scripts/convert.sh` builds a native arm64 copy from the x86 installation.

## Usage and licensing notes

- This conversion is not supported by OpenText. Use it at your own risk and
  without warranty; keep the x86 installation as a fallback.
- You need a valid license for Designer / Identity Manager. The script works only
  on your own licensed installation and leaves it unchanged; it contains and
  distributes no OpenText software.
- **Do not redistribute** the converted installation (not as a zip, not via
  shares): it contains OpenText software. Everyone builds their own copy.
- The open source components (Azul Zulu, Eclipse SWT, Electron) are downloaded
  directly from their publishers and are subject to their licenses.
- OpenText, NetIQ, Micro Focus, Identity Manager and Designer are trademarks of
  their respective owners.

## Versions used

`convert.sh` has been used with Designer CE 25.2 (v4.10.1), build 20250709, on
macOS 27.2. For other builds the script stops if the SWT/JFace versions differ
from this combination. Use `--force` to build anyway and check the log (see below).

## Why it works

Designer's own code is almost entirely plain Java. x86_64 code exists in four
places, which the script converts:

| Part | x86 installation | arm64 copy |
|---|---|---|
| JRE | Zulu 8 x86_64 | Zulu 8 aarch64 (8u514), pinned SHA-256 |
| SWT | host `org.eclipse.swt_3.103.1` + fragment `cocoa.macosx.x86_64_3.106.2` | SWT **3.116.100** host + `cocoa.macosx.aarch64` from Maven Central, pinned SHA-256; fragment rebuilt with three bug fixes (`-fixes3`, see below) |
| Launcher | native `Designer.app` + `equinox.launcher.cocoa.macosx.x86_64` | native arm64 launcher from Eclipse 4.20 (`eclipse` as `Designer`, fragment `equinox.launcher.cocoa.macosx.aarch64_1.2.200`, launcher jar 1.6.200), platform archive pinned SHA-512; `Designer.app` otherwise as the original, signed ad hoc |
| FormBuilder | Electron 23.0.0 x86_64 | Electron 23.0.0 arm64, app content unchanged (see below) |

How we get there, step by step: see `METHOD.md` in the repository root.

### SWT

- **Exactly 3.116.100**: Designer stays on Java 8 like the original, and 3.116.100
  is the only SWT release that has arm64 libraries for macOS and still runs on
  Java 8. Earlier releases have no arm64 build; later ones need Java 11+.
- **TableTree compatibility fragment**: SWT 3.116.100 no longer contains the
  `org.eclipse.swt.custom.TableTree*` classes, and Designer stops with
  `NoClassDefFoundError: org/eclipse/swt/custom/TableTreeItem`. The fragment adds
  the missing classes back; the script takes them unchanged from the source
  installation's SWT x86_64 jar (open source, EPL).
- **SWT bug fixes `-fixes3`**: three bugs in SWT 3.116.100 on current macOS,
  both still in current SWT. The script rebuilds the fragment from the SWT
  sources with `scripts/swt-patches/*.patch` (version
  `…v20210602-2209-fixes3`, only SWT changed; earlier `-treefix1` and
  `-fixes2` with fewer fixes):
  - Collapsing an expanded node in the Outline view with the Left arrow key
    crashes Designer (`EXC_BAD_ACCESS` in `-[NSOutlineView rowForItem:]` from
    `Tree.drawInteriorWithFrame_inView`; a cell copy holds a pointer to a tree
    item that was already freed).
  - Selections in text editors (DirXML Script source, XSLT, ECMAScript) are
    invisible over the text: with `SWT.FULL_SELECTION`, `TextLayout.draw`
    fills a path with a `0x7fffffff`-wide rectangle, which Core Graphics drops.
  - The selected tab in tab folders (e.g. driver properties) is white in dark
    mode with an unreadable light label (macOS 11+ draws it white in every
    appearance); in dark mode SWT now paints a dark segment behind the label.
  Details, reproducers without Designer and the upstream status:
  `scripts/swt-patches/README.md`. `--no-swt-patches` keeps the original.
- With a new Designer version: if it ships its own SWT or Eclipse bundles, the
  script stops (see above). After the first start, check the log for
  `NoClassDefFoundError`, `NoSuchMethodError` and `UnsatisfiedLinkError`.

### FormBuilder

- `com.mf.mac.cocoa.formbuilder` (form editor for User App workflows) is an
  Electron app without native Node modules. The script therefore replaces only
  the Electron runtime (main binary, helpers, frameworks) with arm64 of the same
  version; the checksum comes from Electron's `SHASUMS256.txt`. `Info.plist`
  files, `app.asar`, icon and `commons/` stay unchanged; the app is then signed
  ad hoc.
- The path `lib/FormBuilder.app/Contents/MacOS/FormBuilder` stays the same, so
  Designer finds the app as before.
- The bundle exists twice (`plugins/` and `packages/eclipse/plugins/`); both are
  converted.
- Tested: standalone start of the converted FormBuilder. Not tested: starting it
  from a workflow.

### Dark mode

- The arm64 copy follows macOS dark mode; the x86 original never did. macOS
  decides by the SDK the main executable was built with: the Eclipse 4.4
  launcher predates macOS 10.14, so macOS always drew it light; the Eclipse 4.20
  launcher (SDK 11.1) opts in. SWT 3.116 then draws native controls dark while
  Designer still sets light colors directly, which gives a mixed, partly
  unreadable palette.
- Designer ships without the Eclipse themes (its product asks for the theme
  engine, but `org.eclipse.ui.themes` is missing), so there is no Dark theme to
  choose. The script adds the themes of Eclipse 4.20 (same release as SWT and
  the launcher, pinned SHA-256), adapted for Luna by
  `scripts/darktheme/adapt-themes.sh` (version `…-designer3`: no `unset`, no
  4.5 pseudo-class on the preference blocks, no 10.11–10.13 entry, unsigned).
- It patches Designer's tab renderer (`org.eclipse.e4.ui.workbench.renderers.swt`,
  `scripts/darktheme/build-renderer.sh`, version `…-designer1`): Eclipse 4.4
  fills a hovered tab with hard-coded white, which no theme can change.
- It also builds the plugin `designer.darktheme.fixes` from `scripts/darktheme/`
  with javac from the new `jre/`: XML/XSLT syntax colors for a dark background,
  a readable Policy Builder (kept in the light appearance inside the dark
  window, text and icon boxes corrected), and a readable Argument Builder.
  Details: `scripts/darktheme/README.md`.
- The user picks the theme: Preferences → General → Appearance → Theme: Dark,
  then restart. `--no-dark-theme` adds neither jar. If the plugin build fails,
  the script only warns and adds the themes alone.
- Forcing light mode for Designer only (`defaults write com.netiq.designer.arm64
  NSRequiresAquaSystemAppearance -bool yes`) is the alternative without the
  plugin; it turns menus, dialogs and scrollbars light again.

## How Claude should proceed

The script runs from anywhere; source and target are passed as arguments. Always
have the user confirm both paths before starting:

1. **Find the source:** look for Designer installations in `~/Applications` and
   `/Applications` (folders with `plugins/` and `Designer.app`). An x86
   installation has `plugins/org.eclipse.swt.cocoa.macosx.x86_64_*`; an already
   converted copy has `plugins/org.eclipse.swt.cocoa.macosx.aarch64_*` and can't
   be used as the source. With exactly one match, suggest it; with several or
   none, ask.
2. **Suggest the target:** `<source>-arm64` in the same folder. If the target
   already exists (e.g. an older arm64 copy), suggest renaming it to a backup
   (`<target>-old-<date>`) and move it only after the user agrees; never delete it.
3. **Check write permissions:** `[ -w <parent folder of the target> ]`. This also
   applies to renaming a target into a backup. `/Applications` belongs to
   `root:admin`; a standard user can't write there. Then offer two options:
   - a target under `~/Applications` (Designer runs from there just the same), or
   - the user gets temporary admin rights. If Privileges is installed
     (`/Applications/Privileges.app`), point to it. If not, the user needs an admin
     account or IT. Never request the rights yourself and never use `sudo`: with
     `sudo` the files belong to root, and Designer later can't write to its
     `configuration/` folder. `convert.sh` therefore stops when run as root.

   After the conversion the files belong to the user; they can drop the admin
   rights again and Designer still runs. Note: a running Claude session keeps the
   group rights it had when it started, in both directions. After changing admin
   rights, start a new session so the check sees the current state (`id -Gn`
   doesn't show this reliably).
4. **Check for running instances:** `pgrep -fl '<path>/'` for source and target.
   If Designer is running from either folder, ask the user to quit it.
5. **Only after both paths are confirmed**, run `scripts/convert.sh <source> <target>`
   from the skill folder (takes about 20–60 s, depending on downloads). Then give
   the start command and log path from the script's output. If the script ends
   with `ERROR`, show the message and don't try to fix things on your own; a
   `WARNING` about FormBuilder affects only FormBuilder.

## Procedure

1. Install the Designer patch into the **x86 installation** as usual (it stays
   the source and the fallback).
2. Build a new copy (the target must not exist; rename an old copy first):
   ```
   scripts/convert.sh ~/Applications/Designer ~/Applications/Designer-arm64
   ```
   Downloads about 290 MB (JDK, Eclipse platform for the launcher, Electron,
   SWT), clones the installation with APFS clones (hardly any extra disk space),
   and leaves the source unchanged. `--no-formbuilder` keeps FormBuilder on x86;
   if its conversion fails, the script only warns and builds the rest anyway.
3. Start: `open ~/Applications/Designer-arm64/Designer.app`. Designer starts as
   usual, with its splash screen and a bouncing Dock icon; the JVM runs inside
   the Designer process. In macOS dark mode, choose Preferences → General →
   Appearance → Theme: Dark once and restart (see Dark mode above).
4. Log: `<workspace>/.metadata/.log`, as with the original. Look for
   `NoClassDefFoundError`, `NoSuchMethodError`, `UnsatisfiedLinkError`.

Notes:
- **`Designer.ini` has moved:** it's now `Designer.app/Contents/Eclipse/Designer.ini`
  instead of `Contents/MacOS/`. The Eclipse 4.20 launcher only reads it there.
  Format and content are as in the original, plus `-startup`,
  `--launcher.library` and `-vm` (relative paths, leave them as they are). JDWP
  listens on `127.0.0.1` only.
- **App icon:** the original carries a Finder icon. macOS stores it in the
  hidden file `Designer.app/Icon\r` (the name ends with a carriage return, the
  image is in its resource fork) plus a flag in the bundle's
  `com.apple.FinderInfo`; the same applies to the install folder. `xattr -cr`
  before signing removes it, and without it macOS 26+ shows a grey frame. The
  script therefore puts it back from the original after signing. By hand: open
  Get Info on `Designer.app` and drag `Contents/Resources/Designer.icns` onto the
  icon at the top left.
- After editing the ini, `codesign --verify` reports the signature as invalid;
  Designer still starts. With the icon present, `codesign --verify --strict` and
  re-signing fail ("resource fork, Finder information, or similar detritus not
  allowed"). To sign again, use this order:
  ```bash
  A=~/Applications/Designer-arm64/Designer.app; O=~/Applications/Designer/Designer.app
  xattr -cr "$A"
  codesign --force --deep --sign - "$A"
  ditto "$O/Icon"$'\r' "$A/Icon"$'\r'
  xattr -wx com.apple.FinderInfo "$(xattr -px com.apple.FinderInfo "$O")" "$A"
  ```
- The native launcher handles restarts itself (exit code 23/24, e.g. after the
  endorsed jars are copied). The script copies the endorsed jars from the x86
  JRE directly, so that dialog normally doesn't appear.
- **Own bundle ID:** the original uses Eclipse's generic
  `org.eclipse.platform.ide`, shared by every Eclipse installation and the x86
  copy. macOS ties the Dock icon, relaunch and window restoration to this ID and
  may then start the wrong copy. The script therefore sets
  `com.netiq.designer.arm64`; `--keep-bundle-id` keeps the old ID (e.g. for
  scripts that address the app by it). After the switch, macOS may ask again for
  access permissions (e.g. for external volumes), because it stores them per app ID.
- The workspace is the same as for the x86 installation
  (`osgi.instance.area.default` in `configuration/config.ini`); only one
  instance can open it at a time.

## Known, harmless messages

- CoreText notes about `.SFNSText` (Designer) or `.NewYork-Regular` (FormBuilder):
  an old font lookup by name, cosmetic only.
- NPE in `wst.sse.ui...SpellcheckStrategy` in the ECMAScript editor: an old WST
  bug that only affects spell checking. Turn it off under Preferences → General →
  Editors → Text Editors → Spelling.
- Keybinding conflicts, "Unable to read NAT Mappings file" (INFO).

## Not converted

- **SVN plugin:** we don't use SVN any more, so we don't look into it; it stays
  as installed. According to the
  [SVNKit FAQ](https://wiki.svnkit.com/SVNKit_FAQ), SVNKit uses its native
  library (JNA) only optionally and otherwise falls back to slower calls, so SVN
  may well work. Try it yourself.

#!/bin/bash
# convert.sh - Builds a native arm64 copy from an x86_64 Designer installation
# on macOS. The source is only read.
#
#   convert.sh [--force] [--jdk <zulu.tar.gz>] [--no-formbuilder] [--no-swt-patches] [--no-dark-theme] <x86-installation> <target>
#
# Example:
#   convert.sh ~/Applications/Designer ~/Applications/Designer-arm64
#
# What it does:
#   1. Downloads SWT 3.116.100 (host + cocoa.macosx.aarch64) from Maven Central,
#      Zulu 8 arm64 from Azul and the Eclipse 4.20 platform (only for the arm64
#      launcher), checks pinned SHA-256/SHA-512 checksums.
#   2. Clones the installation into the target with APFS clones (cp -c),
#      without the OSGi caches.
#   3. Replaces SWT 3.103/3.106 x86_64 with SWT 3.116.100 aarch64 in the target,
#      replaces the x86_64 launcher fragment with the arm64 fragment and the
#      launcher jar from Eclipse 4.20, and builds the TableTree compatibility
#      fragment from the source's SWT x86_64 jar.
#   4. Rebuilds the SWT fragment with the bug fixes from swt-patches/
#      (version ...-fixes3, see swt-patches/README.md). If that fails, the
#      unchanged fragment stays.
#   5. Creates jre/ (Zulu 8 arm64) and builds Designer.app from the original
#      with the native arm64 launcher from Eclipse 4.20, signed ad hoc.
#      Designer.ini then lives in Designer.app/Contents/Eclipse/ (instead of
#      Contents/MacOS/); -startup, --launcher.library and -vm are set, JDWP is
#      restricted to 127.0.0.1. The original's Finder icon (app and install
#      folder) is carried over after signing. The app gets its own bundle ID
#      (com.netiq.designer.arm64) instead of Eclipse's generic
#      org.eclipse.platform.ide.
#   6. Switches FormBuilder (Electron app for workflow forms) to the arm64
#      Electron runtime of the same version. app.asar and the app's files stay
#      unchanged. If this fails, the x86 FormBuilder stays.
#   7. Adds dark mode support (the arm64 copy follows macOS dark mode, the x86
#      original never did): the Eclipse themes of Eclipse 4.20 (pinned
#      SHA-256), which Designer lacks, adapted for Designer's Eclipse 4.4 by
#      darktheme/adapt-themes.sh, the tab renderer patched so a hovered tab
#      isn't white (darktheme/build-renderer.sh), and the plugin
#      designer.darktheme.fixes built from darktheme/ (readable Policy Builder,
#      Argument Builder and XML/XSLT colors with the Dark theme, see
#      darktheme/README.md). Choose the theme in
#      Preferences > General > Appearance. If one part fails, the script only
#      warns and adds the others.
#
# --force           continue even with untested SWT/JFace versions
# --jdk             use a local Zulu archive instead of downloading (checksum must match)
# --no-formbuilder  don't convert FormBuilder
# --no-swt-patches  leave the SWT fragment unchanged (without bug fixes)
# --no-dark-theme   don't add the Eclipse themes and the dark mode fixes
# --keep-bundle-id  keep the original's bundle ID (org.eclipse.platform.ide),
#                   e.g. for scripts that address the app by it

set -euo pipefail

# --- Pinned downloads ---------------------------------------------------------
ZULU_NAME="zulu8.98.0.201-ca-jdk8.0.514-macosx_aarch64"
ZULU_URL="https://cdn.azul.com/zulu/bin/${ZULU_NAME}.tar.gz"
ZULU_SHA256="792935f732653f5c4fd4cdc68e3ade65cb1fa1fda6b6769fc5dd8098b330b298"

SWT_VER="3.116.100"
SWT_QUAL="v20210602-2209"
MAVEN="https://repo1.maven.org/maven2/org/eclipse/platform"
SWT_HOST_SHA256="700cbf83511fb8e1f0fd080374c6265d3c2cebc3a068cff5ea39d7e2b6d9f389"
SWT_FRAG_SHA256="025ddbdb5cec6c2c04a3e123dd0772848afa87a77d588ffb6fd4d35e32f0c806"

# Native arm64 launcher: from the Eclipse 4.20 platform (same release as SWT)
ECLIPSE_TGZ="eclipse-platform-4.20-macosx-cocoa-aarch64.tar.gz"
ECLIPSE_URL="https://archive.eclipse.org/eclipse/downloads/drops4/R-4.20-202106111600/${ECLIPSE_TGZ}"
ECLIPSE_SHA512="79381a6e03e008301e82c882d8706fc4a35ed9a7e1538e8deecc705845cc85aba2e2f5e4d296407e7a6dc5a6dba8f2c8a71468079783dec7fe96af04761b262b"
LAUNCHER_JAR="org.eclipse.equinox.launcher_1.6.200.v20210416-2027.jar"
LAUNCHER_FRAG="org.eclipse.equinox.launcher.cocoa.macosx.aarch64_1.2.200.v20210527-0259"

# Eclipse themes (incl. Dark) from Eclipse 4.20 (same release as SWT and the
# launcher), adapted for Luna by darktheme/adapt-themes.sh
THEMES_JAR="org.eclipse.ui.themes_1.2.1400.v20210315-1604.jar"
THEMES_URL="https://download.eclipse.org/eclipse/updates/4.20/R-4.20-202106111600/plugins/${THEMES_JAR}"
THEMES_SHA256="ef298ea18df5b0830db172895273d8a1f01ece616d359855d8ad317a263963ab"

# Own bundle ID for the arm64 copy (--keep-bundle-id keeps the original's)
BUNDLE_ID="com.netiq.designer.arm64"

# Tested combination (Designer CE 25.2 / 4.10.1, build 20250709)
TESTED_SWT_HOST="org.eclipse.swt_3.103.1.v20140903-1938.jar"
TESTED_SWT_X86="org.eclipse.swt.cocoa.macosx.x86_64_3.106.2.v20171129-0543.jar"
TESTED_JFACE="org.eclipse.jface_3.10.1.v20140813-1009.jar"

# --- Helpers ------------------------------------------------------------------
die()  { echo "ERROR: $*" >&2; exit 1; }
info() { echo "==> $*"; }
warn() { echo "WARNING: $*" >&2; }

usage() {
  sed -n '2,51p' "$0" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

checksum_check() {  # <file> <expected-checksum>: SHA-256 or SHA-512 by length
  local algo actual
  case ${#2} in
    64) algo=256 ;;
    128) algo=512 ;;
    *) die "Unknown checksum format for $1" ;;
  esac
  actual=$(shasum -a $algo "$1" | cut -d' ' -f1)
  [ "$actual" = "$2" ] || die "Checksum mismatch for $1 (expected $2, got $actual)"
}

download() {  # <url> <target> <sha256|sha512>
  info "Downloading $(basename "$1")"
  curl -fsSL --retry 3 -o "$2" "$1" || die "Download failed: $1"
  checksum_check "$2" "$3"
}

clone() {  # <source> <target-dir>: APFS clone, otherwise a normal copy
  cp -cR "$1" "$2" 2>/dev/null || cp -R "$1" "$2" || die "Copy failed: $1"
}

copy_custom_icon() {  # <source-folder> <target-folder>: carry over the Finder icon
  # Finder stores a custom folder/bundle icon in the hidden file "Icon\r"
  # (resource fork) plus a flag in the folder's com.apple.FinderInfo.
  local ic="Icon"$'\r'
  [ -f "$1/$ic" ] || return 0
  ditto "$1/$ic" "$2/$ic" \
    && xattr -wx com.apple.FinderInfo "$(xattr -px com.apple.FinderInfo "$1")" "$2" \
    || warn "Could not carry over the icon: $2"
}

one_match() {  # <dir> <regex>: exactly one entry, otherwise empty
  local hits
  hits=$(ls "$1" | grep -E "$2" || true)
  [ "$(printf '%s\n' "$hits" | grep -c .)" -eq 1 ] && printf '%s\n' "$hits"
  return 0
}

# --- Arguments ----------------------------------------------------------------
FORCE=0
JDK_TGZ=""
FORMBUILDER=1
SWT_PATCHES=1
DARK_THEME=1
KEEP_BUNDLE_ID=0
HERE="$(cd "$(dirname "$0")" && pwd)"
while [ $# -gt 0 ]; do
  case "$1" in
    --force) FORCE=1; shift ;;
    --no-formbuilder) FORMBUILDER=0; shift ;;
    --no-swt-patches) SWT_PATCHES=0; shift ;;
    --no-dark-theme) DARK_THEME=0; shift ;;
    --keep-bundle-id) KEEP_BUNDLE_ID=1; shift ;;
    --jdk) [ $# -ge 2 ] || die "--jdk needs a path"; JDK_TGZ="$2"; shift 2 ;;
    -h|--help) usage 0 ;;
    -*) die "Unknown option: $1" ;;
    *) break ;;
  esac
done
[ $# -eq 2 ] || usage 1

[ "$(uname -s)" = "Darwin" ] || die "macOS only"
for cmd in curl unzip zip shasum tar file codesign ditto xattr; do
  command -v "$cmd" >/dev/null || die "Required program missing: $cmd"
done

# Not as root: the files in the target must belong to the user who starts
# Designer, otherwise Designer can't write to its configuration/ folder.
[ "$(id -u)" -ne 0 ] || die "Don't run with sudo or as root: the files in the target would belong to root and Designer couldn't write to its configuration/ folder. For /Applications, get temporary admin rights instead (e.g. with Privileges) and run the script as a normal user."

[ -d "$1/plugins" ] || die "Not a Designer installation (plugins/ missing): $1"
SRC="$(cd "$1" && pwd)"
[ -e "$2" ] && die "Target already exists: $2"
PARENT="$(dirname "$2")"
EXISTING="$PARENT"
while [ ! -d "$EXISTING" ]; do EXISTING="$(dirname "$EXISTING")"; done
[ -w "$EXISTING" ] || die "No write permission in $EXISTING. Either choose a target under ~/Applications or get temporary admin rights (e.g. with Privileges) and run the script again as a normal user."
mkdir -p "$PARENT"
DST="$(cd "$PARENT" && pwd)/$(basename "$2")"
case "$DST/" in "$SRC/"*) die "Target must not be inside the source" ;; esac

# --- Check source -------------------------------------------------------------
P="$SRC/plugins"
SWT_HOST=$(one_match "$P" '^org\.eclipse\.swt_[0-9].*\.jar$')
SWT_X86=$(one_match "$P" '^org\.eclipse\.swt\.cocoa\.macosx\.x86_64_.*\.jar$')
JFACE=$(one_match "$P" '^org\.eclipse\.jface_[0-9].*\.jar$')
LAUNCHER_X86=$(ls "$P" | grep -E '^org\.eclipse\.equinox\.launcher\.cocoa\.macosx\.x86_64_' || true)
[ -f "$SRC/Designer.app/Contents/Info.plist" ] || die "Designer.app missing in the source: $SRC"

[ -n "$SWT_HOST" ] || die "SWT host bundle not found uniquely in $P"
[ -n "$SWT_X86" ]  || die "SWT x86_64 fragment (jar) not found uniquely in $P"
[ -n "$JFACE" ]    || die "JFace bundle not found uniquely in $P"
unzip -l "$P/$SWT_X86" 'org/eclipse/swt/custom/TableTree.class' >/dev/null 2>&1 \
  || die "$SWT_X86 contains no TableTree classes"

if [ "$SWT_HOST" != "$TESTED_SWT_HOST" ] || [ "$SWT_X86" != "$TESTED_SWT_X86" ] || [ "$JFACE" != "$TESTED_JFACE" ]; then
  warn "Untested bundle versions:"
  warn "  SWT host $SWT_HOST (tested: $TESTED_SWT_HOST)"
  warn "  SWT x86  $SWT_X86 (tested: $TESTED_SWT_X86)"
  warn "  JFace    $JFACE (tested: $TESTED_JFACE)"
  [ $FORCE -eq 1 ] || die "Aborting. Use --force to build anyway, then check the log for NoClassDefFoundError/NoSuchMethodError."
fi

BRANDING=$(ls -d "$P"/com.novell.idm.branding_* 2>/dev/null | sort | tail -1 || true)
BUILD=$(sed -n 's/^0=//p' "$BRANDING/about.mappings" 2>/dev/null | head -1 || true)
BUILD=${BUILD:-unknown}
info "Source: $SRC (build $BUILD)"
info "Target: $DST"

# --- Downloads (before any change) --------------------------------------------
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

download "$MAVEN/org.eclipse.swt/$SWT_VER/org.eclipse.swt-$SWT_VER.jar" \
  "$TMP/swt-host.jar" "$SWT_HOST_SHA256"
download "$MAVEN/org.eclipse.swt.cocoa.macosx.aarch64/$SWT_VER/org.eclipse.swt.cocoa.macosx.aarch64-$SWT_VER.jar" \
  "$TMP/swt-aarch64.jar" "$SWT_FRAG_SHA256"
if [ -n "$JDK_TGZ" ]; then
  [ -f "$JDK_TGZ" ] || die "JDK archive not found: $JDK_TGZ"
  info "Checking local JDK archive"
  checksum_check "$JDK_TGZ" "$ZULU_SHA256"
  cp "$JDK_TGZ" "$TMP/jdk.tar.gz"
else
  download "$ZULU_URL" "$TMP/jdk.tar.gz" "$ZULU_SHA256"
fi
download "$ECLIPSE_URL" "$TMP/eclipse.tar.gz" "$ECLIPSE_SHA512"
if [ $DARK_THEME -eq 1 ]; then
  download "$THEMES_URL" "$TMP/$THEMES_JAR" "$THEMES_SHA256"
fi
mkdir -p "$TMP/eclipse"
tar -xzf "$TMP/eclipse.tar.gz" -C "$TMP/eclipse" \
  "Eclipse.app/Contents/MacOS/eclipse" \
  "Eclipse.app/Contents/Eclipse/plugins/$LAUNCHER_JAR" \
  "Eclipse.app/Contents/Eclipse/plugins/$LAUNCHER_FRAG" \
  || die "Launcher not found in the Eclipse archive"
EL="$TMP/eclipse/Eclipse.app/Contents"

# --- Clone installation -------------------------------------------------------
info "Cloning installation"
mkdir -p "$DST/configuration"
for d in features packages plugins p2 docs; do
  [ -e "$SRC/$d" ] && clone "$SRC/$d" "$DST/"
done
for f in "$SRC"/*.txt; do
  [ -f "$f" ] && clone "$f" "$DST/"
done
for c in "$SRC"/configuration/* "$SRC"/configuration/.settings; do
  [ -e "$c" ] || continue
  case "$(basename "$c")" in
    org.eclipse.osgi|org.eclipse.update|org.eclipse.equinox.app) continue ;;
  esac
  clone "$c" "$DST/configuration/"
done

# --- Replace SWT --------------------------------------------------------------
info "Replacing SWT with $SWT_VER aarch64"
DP="$DST/plugins"
rm -f "$DP/$SWT_HOST" "$DP/$SWT_X86"
for l in $LAUNCHER_X86; do
  rm -rf "${DP:?}/$l"
done
cp "$TMP/swt-host.jar"    "$DP/org.eclipse.swt_${SWT_VER}.${SWT_QUAL}.jar"
cp "$TMP/swt-aarch64.jar" "$DP/org.eclipse.swt.cocoa.macosx.aarch64_${SWT_VER}.${SWT_QUAL}.jar"
# arm64 launcher library and the matching launcher jar (both from Eclipse 4.20)
cp "$EL/Eclipse/plugins/$LAUNCHER_JAR" "$DP/"
ditto "$EL/Eclipse/plugins/$LAUNCHER_FRAG" "$DP/$LAUNCHER_FRAG"

info "Building TableTree compatibility fragment"
TT="$TMP/tabletree"
mkdir -p "$TT/META-INF"
unzip -q "$P/$SWT_X86" 'org/eclipse/swt/custom/TableTree*' -d "$TT"
cat > "$TT/META-INF/MANIFEST.MF" <<EOF
Manifest-Version: 1.0
Bundle-ManifestVersion: 2
Bundle-Name: SWT TableTree compatibility (classes from $SWT_X86)
Bundle-SymbolicName: org.eclipse.swt.tabletree.compat
Bundle-Version: 1.0.0
Fragment-Host: org.eclipse.swt;bundle-version="$SWT_VER"
Bundle-RequiredExecutionEnvironment: JavaSE-1.8
EOF
(cd "$TT" && zip -q -r -X "$DP/org.eclipse.swt.tabletree.compat_1.0.0.jar" META-INF org)

# --- JRE ----------------------------------------------------------------------
info "Installing Zulu 8 arm64 as jre/"
mkdir -p "$TMP/jdk"
tar -xzf "$TMP/jdk.tar.gz" -C "$TMP/jdk"
[ -d "$TMP/jdk/$ZULU_NAME/Contents/Home" ] || die "Unexpected layout of the JDK archive"
mv "$TMP/jdk/$ZULU_NAME/Contents/Home" "$DST/jre"
case "$(file -b "$DST/jre/bin/java")" in
  *arm64*) ;;
  *) die "jre/bin/java is not arm64" ;;
esac
"$DST/jre/bin/java" -version >/dev/null 2>&1 || die "jre/bin/java does not start"

# Copy the endorsed jars from the source; saves the prompt on first start
if [ -d "$SRC/jre/jre/lib/endorsed" ]; then
  mkdir -p "$DST/jre/jre/lib/endorsed"
  cp "$SRC"/jre/jre/lib/endorsed/*.jar "$DST/jre/jre/lib/endorsed/" 2>/dev/null || true
fi

# --- SWT bug fixes (needs javac from jre/) ------------------------------------
if [ $SWT_PATCHES -eq 1 ]; then
  info "Building SWT fragment with bug fixes"
  SWT_FRAG_JAR="$DP/org.eclipse.swt.cocoa.macosx.aarch64_${SWT_VER}.${SWT_QUAL}.jar"
  if "$HERE/swt-patches/build-swt-fragment.sh" "$DP/org.eclipse.swt_${SWT_VER}.${SWT_QUAL}.jar" \
       "$SWT_FRAG_JAR" "$DST/jre/bin" "$TMP/swt-patched"; then
    # Never two fragments of the same name in plugins/: both would attach
    rm -f "$SWT_FRAG_JAR"
    mv "$TMP"/swt-patched/org.eclipse.swt.cocoa.macosx.aarch64_*.jar "$DP/"
  else
    warn "SWT bug fixes not built, the unchanged SWT fragment stays (collapsing a tree node with the keyboard may crash, selections in text editors and selected tab labels may be invisible)"
  fi
fi

# --- Dark mode (needs javac from jre/ and the arm64 SWT) ----------------------
# The arm64 launcher lets macOS draw Designer in dark mode (the x86 original was
# always light). Add the Eclipse themes Designer lacks, plus the fixes for
# Designer's own editors (see darktheme/README.md).
if [ $DARK_THEME -eq 1 ]; then
  info "Adding the Eclipse themes (4.20, adapted) and the dark mode fixes"
  # Singleton bundle: replace any themes version (Designer normally has none)
  if "$HERE/darktheme/adapt-themes.sh" "$TMP/$THEMES_JAR" "$DST/jre/bin" "$TMP/themes" >/dev/null; then
    rm -f "$DP"/org.eclipse.ui.themes_*.jar
    rm -rf "$DP"/org.eclipse.ui.themes_*/
    mv "$TMP"/themes/org.eclipse.ui.themes_*.jar "$DP/"
  else
    warn "Eclipse themes not adapted; no Dark theme to choose"
  fi
  # Tab renderer: Eclipse 4.4 fills a hovered tab white, also in the Dark theme
  if "$HERE/darktheme/build-renderer.sh" "$DST" "$TMP/renderer" >/dev/null; then
    rm -f "$DP/org.eclipse.e4.ui.workbench.renderers.swt_0.12.1.v20140903-1023.jar"
    mv "$TMP"/renderer/org.eclipse.e4.ui.workbench.renderers.swt_*.jar "$DP/"
  else
    warn "Tab renderer not patched; a hovered tab turns white in the Dark theme"
  fi
  # Singleton bundle: never two versions in plugins/ (e.g. one taken over from the source)
  rm -f "$DP"/designer.darktheme.fixes_*.jar
  if "$HERE/darktheme/build.sh" "$DST" "$TMP/darktheme" >/dev/null; then
    mv "$TMP"/darktheme/designer.darktheme.fixes_*.jar "$DP/"
  else
    warn "Dark mode fixes not built; the Eclipse Dark theme is available, but parts of the Policy Builder may be unreadable with it"
  fi
fi

# --- Designer.app -------------------------------------------------------------
info "Building Designer.app with the native arm64 launcher"
# The original bundle (Info.plist, icon) with the arm64 launcher from Eclipse 4.20
ditto "$SRC/Designer.app" "$DST/Designer.app"
APP="$DST/Designer.app/Contents"
EXE=$(plutil -extract CFBundleExecutable raw "$APP/Info.plist")
# Own bundle ID: the original uses Eclipse's generic org.eclipse.platform.ide,
# shared by every Eclipse installation and the x86 copy. macOS ties the Dock icon,
# relaunch and window restoration to this ID and may start the wrong copy.
if [ $KEEP_BUNDLE_ID -eq 0 ]; then
  plutil -replace CFBundleIdentifier -string "$BUNDLE_ID" "$APP/Info.plist"
fi
cp -f "$EL/MacOS/eclipse" "$APP/MacOS/$EXE"
chmod 755 "$APP/MacOS/$EXE"

# The Eclipse 4.20 launcher reads its ini from Contents/Eclipse/, no longer from
# Contents/MacOS/. Paths are relative to the launcher.
SRC_INI="$SRC/Designer.app/Contents/MacOS/$EXE.ini"
INI="$APP/Eclipse/$EXE.ini"
mkdir -p "$APP/Eclipse"
rm -f "$APP/MacOS/$EXE.ini"
if [ ! -f "$SRC_INI" ]; then
  warn "No $EXE.ini in the source, using defaults"
  SRC_INI="$TMP/default.ini"
  printf '%s\n' -clean -vmargs -Xms1024m -Xmx2048m -Dfile.encoding=UTF-8 \
    -Dcom.sun.jndi.ldap.object.disableEndpointIdentification=true -XstartOnFirstThread \
    > "$SRC_INI"
fi
{
  printf '%s\n' -startup "../../../plugins/$LAUNCHER_JAR" \
                --launcher.library "../../../plugins/$LAUNCHER_FRAG"
  # replace existing -startup/--launcher.library/-vm, put -vm before -vmargs,
  # JDWP on localhost only
  awk -v vm="../../../jre/jre/lib/server/libjvm.dylib" '
    skip { skip=0; next }
    $0=="-vm" || $0=="-startup" || $0=="--launcher.library" { skip=1; next }
    $0=="-vmargs" && !done { print "-vm"; print vm; done=1 }
    { print }
    END { if (!done) { print "-vm"; print vm } }' "$SRC_INI" \
    | sed -E 's/((-Xrunjdwp:|-agentlib:jdwp=).*address=)([0-9]+)(,|$)/\1127.0.0.1:\3\4/'
} > "$INI"
grep -q -- '-XstartOnFirstThread' "$INI" || echo "-XstartOnFirstThread" >> "$INI"

# Sign ad hoc: on Apple silicon every executable must be signed, and the Eclipse
# signature no longer matches Designer's Info.plist
xattr -cr "$DST/Designer.app"
codesign --force --deep --sign - "$DST/Designer.app" >/dev/null 2>&1 || die "codesign failed for Designer.app"
codesign --verify --deep --strict "$DST/Designer.app" || die "Signature verification failed for Designer.app"
# The original has a Finder icon (Icon\r + FinderInfo) that xattr -cr just
# removed. Put it back only after signing: codesign rejects resource forks and
# Finder info. Without the icon, macOS 26+ shows a grey frame.
copy_custom_icon "$SRC/Designer.app" "$DST/Designer.app"
copy_custom_icon "$SRC" "$DST"
# Register with Launch Services so macOS knows the (new) bundle ID right away
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister \
  -f "$DST/Designer.app" 2>/dev/null || true

# --- FormBuilder (Electron) ---------------------------------------------------
# Replaces only the Electron runtime (main binary, helpers, frameworks) with
# arm64 of the same version. Info.plist files, app.asar, icon and commons/ are
# taken unchanged from the existing app.
convert_formbuilder() {
  local apps first exe ever zip base expected E N h hb new f
  apps=$(ls -d "$DST"/plugins/com.mf.mac.cocoa.formbuilder_*/lib/FormBuilder.app \
               "$DST"/packages/eclipse/plugins/com.mf.mac.cocoa.formbuilder_*/lib/FormBuilder.app 2>/dev/null || true)
  if [ -z "$apps" ]; then info "No FormBuilder found, skipped"; return 0; fi
  first="$(printf '%s\n' "$apps" | head -1)/Contents"
  exe=$(plutil -extract CFBundleExecutable raw "$first/Info.plist")
  case "$(file -b "$first/MacOS/$exe")" in
    *arm64*) info "FormBuilder is already arm64"; return 0 ;;
  esac
  ever=$(plutil -extract CFBundleVersion raw "$first/Frameworks/Electron Framework.framework/Resources/Info.plist")
  info "Switching FormBuilder to Electron $ever arm64"

  zip="electron-v$ever-darwin-arm64.zip"
  base="https://github.com/electron/electron/releases/download/v$ever"
  curl -fsSL --retry 3 -o "$TMP/SHASUMS256.txt" "$base/SHASUMS256.txt" \
    || die "Cannot download SHASUMS256.txt for Electron $ever"
  expected=$(awk -v z="*$zip" '$2==z {print $1}' "$TMP/SHASUMS256.txt")
  [ -n "$expected" ] || die "No checksum for $zip in SHASUMS256.txt"
  download "$base/$zip" "$TMP/$zip" "$expected"
  ditto -x -k "$TMP/$zip" "$TMP/electron"
  E="$TMP/electron/Electron.app/Contents"
  N="$TMP/FormBuilder-arm64.app"
  ditto "$TMP/electron/Electron.app" "$N"

  mv "$N/Contents/MacOS/Electron" "$N/Contents/MacOS/$exe"
  for h in "$N/Contents/Frameworks/Electron Helper"*.app; do
    hb=$(basename "$h" .app)
    new="${hb/Electron/$exe}"
    mv "$h/Contents/MacOS/$hb" "$h/Contents/MacOS/$new"
    mv "$h" "$N/Contents/Frameworks/$new.app"
    [ -f "$first/Frameworks/$new.app/Contents/Info.plist" ] \
      && cp -f "$first/Frameworks/$new.app/Contents/Info.plist" "$N/Contents/Frameworks/$new.app/Contents/Info.plist"
  done
  for f in "$first"/*; do
    case "$(basename "$f")" in Frameworks|MacOS|Resources|_CodeSignature) continue ;; esac
    rm -rf "${N:?}/Contents/$(basename "$f")"
    ditto "$f" "$N/Contents/$(basename "$f")"
  done
  for f in "$first"/Resources/*; do
    case "$f" in *.lproj) continue ;; esac
    ditto "$f" "$N/Contents/Resources/$(basename "$f")"
  done

  xattr -cr "$N"
  codesign --force --deep --sign - "$N" >/dev/null 2>&1 || die "codesign failed"
  codesign --verify --deep --strict "$N" || die "Signature verification failed"

  printf '%s\n' "$apps" | while IFS= read -r f; do
    ditto "$N" "$f.arm64"
    rm -rf "$f"
    mv "$f.arm64" "$f"
    info "FormBuilder arm64: ${f#$DST/}"
  done
}

if [ $FORMBUILDER -eq 1 ]; then
  set +e
  ( set -e; convert_formbuilder )
  fb_rc=$?
  set -e
  [ $fb_rc -eq 0 ] || warn "FormBuilder conversion failed, the x86 FormBuilder stays (Designer still works)"
fi

info "Done: $DST"
cat <<EOF

Start:    open "$DST/Designer.app"
Options:  $INI
          (new location: Contents/Eclipse/ instead of Contents/MacOS/)
Log:      <workspace>/.metadata/.log
EOF
if [ $DARK_THEME -eq 1 ]; then
  echo "Theme:    for macOS dark mode, choose Preferences > General > Appearance > Theme: Dark"
fi
cat <<EOF

After editing the ini, "codesign --verify" reports the signature as invalid;
Designer still starts. To sign again if needed (codesign rejects the Finder
icon, so remove it first and put it back from the original afterwards):
  xattr -cr "$DST/Designer.app"
  codesign --force --deep --sign - "$DST/Designer.app"
  ditto "$SRC/Designer.app/Icon"\$'\r' "$DST/Designer.app/Icon"\$'\r'
  xattr -wx com.apple.FinderInfo "\$(xattr -px com.apple.FinderInfo "$SRC/Designer.app")" "$DST/Designer.app"
A workspace can only be opened by one instance at a time.
EOF

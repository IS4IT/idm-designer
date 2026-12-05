#!/bin/bash
# build-renderer.sh - Rebuilds Designer's tab renderer bundle
# org.eclipse.e4.ui.workbench.renderers.swt 0.12.1 (Eclipse 4.4.1) with
# ctabrendering-hot.patch: a hovered, unselected tab is no longer filled white
# on a dark tab folder (Dark theme).
#
#   build-renderer.sh <designer-installation> <output-dir>
#
# What it does:
#   1. Checks that the installation has exactly the Eclipse 4.4.1 renderer jar
#      (pinned SHA-256), then downloads the matching source bundle from the
#      Eclipse 4.4.1 update site (pinned SHA-256).
#   2. Applies the patch, compiles CTabRendering.java with javac from the
#      installation's jre/ against all jars in its plugins/.
#   3. Replaces the classes in a copy of the jar, removes the Eclipse signature
#      (it no longer matches) and appends "-$TAG" to the version.
# Output: <output-dir>/org.eclipse.e4.ui.workbench.renderers.swt_<version>.jar
# The installation is only read.

set -euo pipefail

NAME="org.eclipse.e4.ui.workbench.renderers.swt"
VER="0.12.1.v20140903-1023"
JAR_SHA256="f29742016ac65bf75c022bc0a355410f0c88c1400ae902915eb2f0c05f81f041"
SRC_URL="https://download.eclipse.org/eclipse/updates/4.4/R-4.4.1-201409250400/plugins/${NAME}.source_${VER}.jar"
SRC_SHA256="95dbaaed6faecbd6a8460a5dc9dc1f65b9dd9f321bd00909b333d62aacfda655"
TAG="designer1"
NEW_VER="$VER-$TAG"

die()  { echo "ERROR: $*" >&2; exit 1; }
info() { echo "==> $*"; }

[ $# -eq 2 ] || { sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
HERE="$(cd "$(dirname "$0")" && pwd)"
DESIGNER="$(cd "$1" && pwd)" || die "Not a directory: $1"
OUT="$2"
P="$DESIGNER/plugins"
JDK_BIN="$DESIGNER/jre/bin"
for cmd in curl unzip zip shasum patch; do
  command -v "$cmd" >/dev/null || die "Required program missing: $cmd"
done
[ -x "$JDK_BIN/javac" ] || die "No javac in $JDK_BIN"
JAR="$P/${NAME}_$VER.jar"
[ -f "$JAR" ] || die "Renderer bundle not found: $JAR"
[ "$(shasum -a 256 "$JAR" | cut -d' ' -f1)" = "$JAR_SHA256" ] || die "$JAR is not the Eclipse 4.4.1 build the patch was made for"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

info "Downloading the renderer sources (Eclipse 4.4.1)"
curl -fsSL --retry 3 -o "$TMP/src.jar" "$SRC_URL" || die "Download failed: $SRC_URL"
[ "$(shasum -a 256 "$TMP/src.jar" | cut -d' ' -f1)" = "$SRC_SHA256" ] || die "Checksum mismatch for the renderer sources"
mkdir -p "$TMP/src"
unzip -q "$TMP/src.jar" 'org/*' -d "$TMP/src"

info "Applying ctabrendering-hot.patch"
patch -p1 -d "$TMP/src" --forward --batch --quiet < "$HERE/ctabrendering-hot.patch" || die "Patch does not apply"
CHANGED=$(sed -n 's#^+++ b/\([^[:space:]]*\).*#\1#p' "$HERE/ctabrendering-hot.patch")

CP=$(ls "$P"/*.jar | tr '\n' ':')
mkdir -p "$TMP/classes"
(cd "$TMP/src" && "$JDK_BIN/javac" -nowarn -encoding UTF-8 -source 1.8 -target 1.8 \
   -cp "$CP" -d "$TMP/classes" $CHANGED) || die "javac failed"

info "Building ${NAME}_$NEW_VER"
mkdir -p "$TMP/b"
unzip -q "$JAR" -d "$TMP/b"
(cd "$TMP/classes" && find . -name '*.class') | while IFS= read -r c; do
  [ -f "$TMP/b/$c" ] || die "Class missing in the original jar: $c"
done
cp -R "$TMP/classes/" "$TMP/b/"
rm -f "$TMP"/b/META-INF/*.SF "$TMP"/b/META-INF/*.RSA "$TMP"/b/META-INF/*.DSA "$TMP"/b/META-INF/*.EC
# Via a file, not a pipe: awk stops at the first empty line, and with pipefail a
# still-writing tr would get SIGPIPE and silently abort the script
tr -d '\r' < "$TMP/b/META-INF/MANIFEST.MF" > "$TMP/manifest.orig"
awk -v v="$NEW_VER" '/^$/ { exit } /^Bundle-Version: / { print "Bundle-Version: " v; next } { print }' \
  "$TMP/manifest.orig" > "$TMP/MANIFEST.MF"
grep -q "^Bundle-Version: $NEW_VER" "$TMP/MANIFEST.MF" || die "Manifest lacks the new version"
rm -f "$TMP/b/META-INF/MANIFEST.MF"

mkdir -p "$OUT"
OUT_JAR="$(cd "$OUT" && pwd)/${NAME}_$NEW_VER.jar"
rm -f "$OUT_JAR"
(cd "$TMP/b" && "$JDK_BIN/jar" cfm "$OUT_JAR" "$TMP/MANIFEST.MF" .) || die "jar failed"
info "Done: $OUT_JAR"

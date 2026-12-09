#!/bin/bash
# build-swt-fragment.sh - Rebuilds the SWT fragment cocoa.macosx.aarch64 3.116.100
# with the bug fixes from *.patch in this directory.
#
#   build-swt-fragment.sh <swt-host.jar> <swt-aarch64.jar> <jdk-bin> <output-dir>
#
# Example (existing arm64 installation):
#   I=~/Applications/Designer-arm64
#   build-swt-fragment.sh $I/plugins/org.eclipse.swt_3.116.100.v20210602-2209.jar \
#     $I/plugins/org.eclipse.swt.cocoa.macosx.aarch64_3.116.100.v20210602-2209.jar \
#     $I/jre/bin /tmp/swt-out
#
# What it does:
#   1. Downloads the SWT 3.116.100 sources from Maven Central (pinned SHA-256).
#   2. Applies the patches (patch -p1, paths relative to the sources jar).
#   3. Compiles the changed classes with javac 8 against host and fragment.
#   4. Replaces the classes in a copy of the fragment, removes the Eclipse
#      signature (it no longer matches) and appends "-$PATCH_TAG" to the version.
# Output: <output-dir>/org.eclipse.swt.cocoa.macosx.aarch64_<version>.jar
# The original fragment is only read.

set -euo pipefail
# macOS tools first: GNU versions from Homebrew (e.g. coreutils gnubin) behave
# differently, e.g. GNU cp copies "dir/" itself instead of its contents
export PATH="/usr/bin:/bin:/usr/sbin:/sbin:$PATH"

SWT_VER="3.116.100"
SWT_QUAL="v20210602-2209"
SWT_SRC_URL="https://repo1.maven.org/maven2/org/eclipse/platform/org.eclipse.swt.cocoa.macosx.aarch64/$SWT_VER/org.eclipse.swt.cocoa.macosx.aarch64-$SWT_VER-sources.jar"
SWT_SRC_SHA256="b2abfb01a1730f175e9e67bfa70adf3ca0df607c03226573eac197cc8999ada4"
PATCH_TAG="fixes5"
NEW_VER="$SWT_VER.$SWT_QUAL-$PATCH_TAG"

die()  { echo "ERROR: $*" >&2; exit 1; }
info() { echo "==> $*"; }

[ $# -eq 4 ] || { sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
HOST_JAR="$1"; FRAG_JAR="$2"; JDK_BIN="$3"; OUT="$4"
HERE="$(cd "$(dirname "$0")" && pwd)"

for cmd in curl unzip zip shasum patch awk; do
  command -v "$cmd" >/dev/null || die "Required program missing: $cmd"
done
[ -f "$HOST_JAR" ] || die "SWT host jar not found: $HOST_JAR"
[ -f "$FRAG_JAR" ] || die "SWT fragment jar not found: $FRAG_JAR"
[ -x "$JDK_BIN/javac" ] || die "No javac in $JDK_BIN"
"$JDK_BIN/javac" -version 2>&1 | grep -q '^javac 1\.8\.' || die "javac in $JDK_BIN is not Java 8"

PATCHES=$(ls "$HERE"/*.patch 2>/dev/null || true)
[ -n "$PATCHES" ] || die "No *.patch files in $HERE"

# The patches only fit exactly this SWT version
FRAG_VER=$(unzip -p "$FRAG_JAR" META-INF/MANIFEST.MF | tr -d '\r' | sed -n 's/^Bundle-Version: //p')
[ "$FRAG_VER" = "$SWT_VER.$SWT_QUAL" ] || die "Fragment has version '$FRAG_VER', expected $SWT_VER.$SWT_QUAL"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

info "Downloading SWT $SWT_VER sources"
curl -fsSL --retry 3 -o "$TMP/src.jar" "$SWT_SRC_URL" || die "Download failed: $SWT_SRC_URL"
ACTUAL=$(shasum -a 256 "$TMP/src.jar" | cut -d' ' -f1)
[ "$ACTUAL" = "$SWT_SRC_SHA256" ] || die "Checksum mismatch for the SWT sources (expected $SWT_SRC_SHA256, got $ACTUAL)"
mkdir -p "$TMP/src"
unzip -q "$TMP/src.jar" 'org/*' -d "$TMP/src"

# Compile only the files a patch changes
CHANGED=""
for p in $PATCHES; do
  info "Applying $(basename "$p")"
  patch -p1 -d "$TMP/src" --forward --batch --quiet < "$p" || die "Patch does not apply: $p"
  CHANGED="$CHANGED $(sed -n 's#^+++ b/\([^[:space:]]*\).*#\1#p' "$p")"
done
CHANGED=$(printf '%s\n' $CHANGED | sort -u)

info "Compiling:" $CHANGED
mkdir -p "$TMP/classes"
(cd "$TMP/src" && "$JDK_BIN/javac" -nowarn -encoding UTF-8 -source 1.8 -target 1.8 \
   -cp "$HOST_JAR:$FRAG_JAR" -d "$TMP/classes" $CHANGED) || die "javac failed"

info "Building fragment $NEW_VER"
mkdir -p "$TMP/frag"
unzip -q "$FRAG_JAR" -d "$TMP/frag"
# Every new class must replace an existing one, otherwise the patch doesn't
# match the binary jar. Exception: a new inner class (e.g. an anonymous class a
# backported fix adds) of a class that was compiled here as well.
(cd "$TMP/classes" && find . -name '*.class') | while IFS= read -r c; do
  [ -f "$TMP/frag/$c" ] && continue
  outer="${c%%\$*}.class"
  case "$c" in
    *'$'*) [ -f "$TMP/classes/$outer" ] && { info "New inner class: $c"; continue; } ;;
  esac
  die "Class missing in the original fragment: $c"
done
cp -R "$TMP/classes/." "$TMP/frag/"
# Remove the signature, keep the main manifest section with the new version
rm -f "$TMP"/frag/META-INF/*.SF "$TMP"/frag/META-INF/*.RSA "$TMP"/frag/META-INF/*.DSA "$TMP"/frag/META-INF/*.EC
tr -d '\r' < "$TMP/frag/META-INF/MANIFEST.MF" > "$TMP/manifest.orig"
awk -v v="$NEW_VER" '/^$/ { exit } /^Bundle-Version: / { print "Bundle-Version: " v; next } { print }' \
  "$TMP/manifest.orig" | sed 's/$/\r/' > "$TMP/frag/META-INF/MANIFEST.MF"
printf '\r\n' >> "$TMP/frag/META-INF/MANIFEST.MF"
grep -q "^Bundle-Version: $NEW_VER" "$TMP/frag/META-INF/MANIFEST.MF" || die "Manifest lacks the new version"

mkdir -p "$OUT"
OUT_JAR="$(cd "$OUT" && pwd)/org.eclipse.swt.cocoa.macosx.aarch64_$NEW_VER.jar"
rm -f "$OUT_JAR"
(cd "$TMP/frag" && zip -q -X "$OUT_JAR" META-INF/MANIFEST.MF \
   && zip -q -X -r "$OUT_JAR" . -x META-INF/MANIFEST.MF) || die "zip failed"
# Every compiled class must be in the jar at its package path, unchanged
# (a wrong copy once put them under classes/, where nothing loads them)
(cd "$TMP/classes" && find . -name '*.class' | sed 's#^\./##') | while IFS= read -r c; do
  [ "$(unzip -p "$OUT_JAR" "$c" 2>/dev/null | shasum | cut -d' ' -f1)" = "$(shasum < "$TMP/classes/$c" | cut -d' ' -f1)" ] \
    || die "Patched class not in the jar at its package path: $c"
done
info "Done: $OUT_JAR"

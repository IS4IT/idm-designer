#!/bin/bash
# build.sh - Builds the plugin designer.darktheme.fixes against the plugins of an
# arm64 Designer copy (built with convert.sh).
#
#   build.sh <designer-arm64-installation> [output-dir]
#
# Uses javac/jar from the installation's jre/ (Java 8). Needs the macOS SWT
# fragment (cocoa.macosx.aarch64) in plugins/, because the plugin uses SWT cocoa
# internals. Output:
# <output-dir>/designer.darktheme.fixes_<version>.jar (default: this folder)

set -euo pipefail

die() { echo "ERROR: $*" >&2; exit 1; }

[ $# -ge 1 ] && [ $# -le 2 ] || { sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
HERE="$(cd "$(dirname "$0")" && pwd)"
DESIGNER="$(cd "$1" && pwd)" || die "Not a directory: $1"
OUT="${2:-$HERE}"
[ -d "$DESIGNER/plugins" ] || die "No Designer installation (plugins/ missing): $DESIGNER"
[ -x "$DESIGNER/jre/bin/javac" ] || die "No javac in $DESIGNER/jre/bin (not an arm64 copy from convert.sh?)"
"$DESIGNER/jre/bin/javac" -version 2>&1 | grep -q '^javac 1\.8\.' || die "javac in $DESIGNER/jre/bin is not Java 8"

# Compile against the API jars the plugin uses (newest match per bundle)
CP=""
for b in org.eclipse.swt org.eclipse.swt.cocoa.macosx.aarch64 org.eclipse.ui.workbench \
         org.eclipse.core.runtime org.eclipse.equinox.common org.eclipse.osgi; do
  j=$(ls "$DESIGNER"/plugins/${b}_*.jar 2>/dev/null | sort | tail -1 || true)
  [ -n "$j" ] || die "Bundle $b not found in $DESIGNER/plugins"
  CP="$CP:$j"
done

VERSION=$(sed -n 's/^Bundle-Version: *//p' "$HERE/META-INF/MANIFEST.MF" | tr -d '\r')
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/classes"
"$DESIGNER/jre/bin/javac" -source 1.8 -target 1.8 -nowarn -encoding UTF-8 -cp "${CP#:}" \
  -d "$TMP/classes" $(find "$HERE/src" -name '*.java') || die "javac failed"
cp "$HERE/plugin.xml" "$TMP/classes/"
cp -R "$HERE/css" "$TMP/classes/"

mkdir -p "$OUT"
JARFILE="$(cd "$OUT" && pwd)/designer.darktheme.fixes_$VERSION.jar"
"$DESIGNER/jre/bin/jar" cfm "$JARFILE" "$HERE/META-INF/MANIFEST.MF" -C "$TMP/classes" . || die "jar failed"
echo "Built: $JARFILE"

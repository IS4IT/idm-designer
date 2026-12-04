#!/bin/bash
# build.sh - Builds the plugin com.brummelhook.dirxml.sitelistfix against the
# plugins of a Designer installation.
#
#   build.sh <designer-installation> [output-dir]
#
# Uses javac/jar from the installation's jre/ (Java 8, as on macOS and Linux)
# or, if there is none, from the PATH with --release 8. Output:
# <output-dir>/com.brummelhook.dirxml.sitelistfix_<version>.jar (default: this folder)

set -euo pipefail

die() { echo "ERROR: $*" >&2; exit 1; }

[ $# -ge 1 ] && [ $# -le 2 ] || { sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
HERE="$(cd "$(dirname "$0")" && pwd)"
DESIGNER="$(cd "$1" && pwd)" || die "Not a directory: $1"
OUT="${2:-$HERE}"
[ -d "$DESIGNER/plugins" ] || die "No Designer installation (plugins/ missing): $DESIGNER"

if [ -x "$DESIGNER/jre/bin/javac" ]; then
  JAVAC=("$DESIGNER/jre/bin/javac" -source 1.8 -target 1.8)
  JAR="$DESIGNER/jre/bin/jar"
else
  command -v javac >/dev/null || die "No javac in $DESIGNER/jre/bin or on the PATH"
  JAVAC=(javac --release 8)
  JAR=jar
fi

# Compile against the API jars the plugin uses
CP=""
for b in org.eclipse.ui.workbench org.eclipse.core.runtime org.eclipse.equinox.common \
         org.eclipse.osgi org.eclipse.update.configurator; do
  j=$(ls "$DESIGNER"/plugins/${b}_*.jar 2>/dev/null | sort | tail -1 || true)
  [ -n "$j" ] || die "Bundle $b not found in $DESIGNER/plugins"
  CP="$CP:$j"
done

VERSION=$(sed -n 's/^Bundle-Version: *//p' "$HERE/META-INF/MANIFEST.MF" | tr -d '\r')
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/classes"
"${JAVAC[@]}" -nowarn -encoding UTF-8 -cp "${CP#:}" -d "$TMP/classes" \
  $(find "$HERE/src" -name '*.java') || die "javac failed"
cp "$HERE/plugin.xml" "$TMP/classes/"

mkdir -p "$OUT"
JARFILE="$(cd "$OUT" && pwd)/com.brummelhook.dirxml.sitelistfix_$VERSION.jar"
"$JAR" cfm "$JARFILE" "$HERE/META-INF/MANIFEST.MF" -C "$TMP/classes" . || die "jar failed"
echo "Built: $JARFILE"

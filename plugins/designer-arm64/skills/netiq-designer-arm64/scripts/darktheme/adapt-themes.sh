#!/bin/bash
# adapt-themes.sh - Adapts the Eclipse themes bundle (org.eclipse.ui.themes) of
# Eclipse 4.20 for Designer's Eclipse 4.4 (Luna) workbench.
#
#   adapt-themes.sh <org.eclipse.ui.themes_1.2.1400.v20210315-1604.jar> <jdk-bin> <output-dir>
#
# The 4.20 themes contain seven years of Dark theme work and fit the arm64 copy,
# which already uses SWT 3.116 from Eclipse 4.20 with native dark mode. The
# bundle only requires org.eclipse.e4.ui.css.swt.theme (no version), so it
# resolves on Luna. Changes:
#   1. Removes the theme entry for macOS 10.11-10.13 (attribute os_version):
#      Luna doesn't know the attribute and would see two Mac Dark themes.
#   2. Removes the "unset" declarations from css/e4-dark_mac.css. Since 4.18
#      the CSS engine resets a color to the native one with "unset"; Luna's
#      engine turns the unknown value into black, which made buttons, checkboxes
#      and radio buttons black on black. Without them the general Dark rules
#      apply (dark background, light text), as in Luna's own Dark theme.
#   3. Removes the pseudo-class ":org-eclipse-ui-themes" from the
#      IEclipsePreferences selectors (added in Eclipse 4.5, bug 466075). Luna
#      doesn't know it and skips the whole block, so the editor colors (current
#      line, selection, background, ...) and workbench colors were not applied.
#   4. Removes the Eclipse signature (it no longer matches) and appends
#      "-$TAG" to the version.
# The rest of the CSS stays unchanged: properties Luna's engine doesn't know
# are ignored.
# Output: <output-dir>/org.eclipse.ui.themes_<version>.jar

set -euo pipefail

EXPECTED="org.eclipse.ui.themes_1.2.1400.v20210315-1604.jar"
TAG="designer3"

die()  { echo "ERROR: $*" >&2; exit 1; }

[ $# -eq 3 ] || { sed -n '2,25p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
IN="$1"; JDK_BIN="$2"; OUT="$3"
[ -f "$IN" ] || die "Themes jar not found: $IN"
[ -x "$JDK_BIN/jar" ] || die "No jar tool in $JDK_BIN"
command -v unzip >/dev/null || die "Required program missing: unzip"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
unzip -q "$IN" -d "$TMP/b"
B="$TMP/b"

VER=$(tr -d '\r' < "$B/META-INF/MANIFEST.MF" | sed -n 's/^Bundle-Version: //p')
[ "$(tr -d '\r' < "$B/META-INF/MANIFEST.MF" | sed -n 's/^Bundle-SymbolicName: //p' | cut -d';' -f1)" = "org.eclipse.ui.themes" ] \
  || die "Not org.eclipse.ui.themes: $IN"
[ "org.eclipse.ui.themes_$VER.jar" = "$EXPECTED" ] || die "Version $VER found, expected ${EXPECTED#org.eclipse.ui.themes_}"
NEW_VER="$VER-$TAG"

# 1. Drop the <theme> element with os_version (macOS 10.11-10.13)
awk '
  /<theme[ \t\n>]/ || /<theme$/ { buf=$0; inblk=1; next }
  inblk { buf=buf "\n" $0; if ($0 ~ /<\/theme>/) { if (buf !~ /os_version=/) print buf; inblk=0 } ; next }
  { print }' "$B/plugin.xml" > "$TMP/plugin.xml"
grep -q 'os_version' "$TMP/plugin.xml" && die "Could not remove the os_version theme entry"
grep -q 'css/e4-dark_mac.css' "$TMP/plugin.xml" || die "Mac Dark theme entry missing after editing plugin.xml"
mv "$TMP/plugin.xml" "$B/plugin.xml"

# 2. No "unset" for Luna's CSS engine (it becomes black there)
sed -E '/^[[:space:]]*(background-color|color)[[:space:]]*:[[:space:]]*unset[[:space:]]*;/d' \
  "$B/css/e4-dark_mac.css" > "$TMP/e4-dark_mac.css"
grep -q 'unset[[:space:]]*;' "$TMP/e4-dark_mac.css" && die "Could not remove the unset declarations"
mv "$TMP/e4-dark_mac.css" "$B/css/e4-dark_mac.css"

# 3. IEclipsePreferences selectors without the 4.5 pseudo-class
for f in $(grep -rl 'IEclipsePreferences#[a-z0-9-]*:org-eclipse-ui-themes' "$B/css" || true); do
  sed -E 's/(IEclipsePreferences#[a-z0-9-]+):org-eclipse-ui-themes/\1/g' "$f" > "$TMP/pref.css"
  mv "$TMP/pref.css" "$f"
done
grep -rq ':org-eclipse-ui-themes' "$B/css" && die "Could not remove the :org-eclipse-ui-themes pseudo-class"

# 4. Main manifest section only (drop per-file digests), new version, no signature
tr -d '\r' < "$B/META-INF/MANIFEST.MF" \
  | awk 'BEGIN{main=1} /^$/{main=0} main' \
  | sed "s/^Bundle-Version: .*/Bundle-Version: $NEW_VER/" > "$TMP/MANIFEST.MF"
rm -f "$B"/META-INF/*.SF "$B"/META-INF/*.RSA "$B"/META-INF/*.DSA "$B"/META-INF/*.EC "$B/META-INF/MANIFEST.MF"

mkdir -p "$OUT"
JARFILE="$(cd "$OUT" && pwd)/org.eclipse.ui.themes_$NEW_VER.jar"
rm -f "$JARFILE"
(cd "$B" && "$JDK_BIN/jar" cfm "$JARFILE" "$TMP/MANIFEST.MF" .) || die "jar failed"
echo "Built: $JARFILE"

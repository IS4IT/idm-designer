#!/bin/bash
# Native arm64 launcher for Designer (Designer.app/Contents/MacOS/Designer).
# Replaces the x86_64 Eclipse launcher: starts the bundled arm64 JRE with the
# plain Java launcher of Equinox. Arguments come from Designer.ini next to this
# script, in the format of the original launcher (program arguments, then
# -vmargs, then VM arguments). Restarts Designer on exit code 23 (restart) or
# 24 (relaunch).

MACOS_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_DIR="$(cd "$MACOS_DIR/../.." && pwd)"
INSTALL_DIR="$(cd "$APP_DIR/.." && pwd)"
JAVA="$INSTALL_DIR/jre/bin/java"
INI="$MACOS_DIR/Designer.ini"
ICON="$APP_DIR/Contents/Resources/Designer.icns"
LOG_DIR="$HOME/Library/Logs"
LOG="$LOG_DIR/$(basename "$INSTALL_DIR").log"

fail() {
  /usr/bin/osascript -e "display alert \"Designer (arm64) cannot start\" message \"$1\" as critical" >/dev/null 2>&1
  echo "ERROR: $1" >&2
  exit 1
}

[ -x "$JAVA" ] || fail "Java not found: $JAVA"

LAUNCHER_JAR=$(ls "$INSTALL_DIR"/plugins/org.eclipse.equinox.launcher_*.jar 2>/dev/null | sort | tail -1)
[ -n "$LAUNCHER_JAR" ] || fail "Equinox launcher jar missing in $INSTALL_DIR/plugins"
[ -r "$INI" ] || fail "Launcher settings missing: $INI"

PROG_ARGS=()
VM_ARGS=()
in_vm=0
skip_next=0
while IFS= read -r line || [ -n "$line" ]; do
  line="${line%$'\r'}"
  [ -z "$line" ] && continue
  case "$line" in \#*) continue ;; esac
  if [ $skip_next -eq 1 ]; then skip_next=0; continue; fi
  if [ "$line" = "-vm" ]; then skip_next=1; continue; fi   # always the bundled JRE
  if [ "$line" = "-vmargs" ]; then in_vm=1; continue; fi
  if [ $in_vm -eq 1 ]; then VM_ARGS+=("$line"); else PROG_ARGS+=("$line"); fi
done < "$INI"

mkdir -p "$LOG_DIR"
[ -f "$LOG" ] && mv -f "$LOG" "$LOG.1"

cd "$INSTALL_DIR" || fail "Cannot change to $INSTALL_DIR"

while :; do
  echo "=== $(date '+%Y-%m-%d %H:%M:%S') starting Designer (arm64) ===" >> "$LOG"
  "$JAVA" \
    "${VM_ARGS[@]}" \
    -Xdock:name=Designer \
    "-Xdock:icon=$ICON" \
    -jar "$LAUNCHER_JAR" \
    -os macosx -ws cocoa -arch aarch64 \
    -install "$INSTALL_DIR" \
    -configuration "$INSTALL_DIR/configuration" \
    -nosplash \
    "${PROG_ARGS[@]}" "$@" >> "$LOG" 2>&1
  rc=$?
  echo "=== $(date '+%Y-%m-%d %H:%M:%S') Designer exited with code $rc ===" >> "$LOG"
  case $rc in
    23|24) continue ;;   # restart requested by Designer
    0|130|143) exit 0 ;; # normal exit or SIGINT/SIGTERM (e.g. logout)
    *) fail "Designer exited with code $rc. See $LOG" ;;
  esac
done

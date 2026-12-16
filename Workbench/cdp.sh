#!/bin/sh
# DevTools on a Lunacy page from the command line: forwards the running Lunacy process's
# WebView DevTools socket, then runs cdp.mjs. See Docs/dev-workflow.md.
#   ./cdp.sh eval 'document.title' com.jmtk.apollo
#   ./cdp.sh send Page.reload '{}' com.jmtk.apollo
#   ./cdp.sh inject 'console.log("before any script")' com.jmtk.apollo
#   ./cdp.sh list
# LUNACY_PKG names another package: org.webosarchive.lunacy.test for a -PtestId build.
cd "$(dirname "$0")"
PORT=${CDP_PORT:-9223}
PKG=${LUNACY_PKG:-org.webosarchive.lunacy}
# Android 8 and later list only the shell's own processes without -A; Android 5's ps has no -A.
PID=$(adb shell ps -A 2>/dev/null | awk -v p="$PKG" '{ sub(/\r$/, "", $NF) } $NF == p {print $2}' | head -1)
[ -n "$PID" ] || PID=$(adb shell ps | awk -v p="$PKG" '{ sub(/\r$/, "", $NF) } $NF == p {print $2}' | head -1)
[ -n "$PID" ] || { echo "Lunacy isn't running" >&2; exit 1; }
adb forward tcp:$PORT localabstract:webview_devtools_remote_$PID >/dev/null
CDP_PORT=$PORT exec node cdp.mjs "$@"

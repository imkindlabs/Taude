#!/bin/bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
#
# Installs Taude from its setup file on a clean Mac, presses Get Started and waits for its server. Takes pictures of the
# screen on the way.   bash scripts/try_mac.sh Taude-Mac.dmg pictures
set -uo pipefail

setup="$1"; pictures="$2"; mkdir -p "$pictures"
say() { printf '[%s s] %s\n' "$SECONDS" "$1"; }
picture() { screencapture -x "$pictures/$1.png" && say "picture $1"; }

mount=$(mktemp -d)
hdiutil attach "$setup" -nobrowse -readonly -mountpoint "$mount" > /dev/null || exit 1
ls -la "$mount"
ditto "$mount/Taude.app" /Applications/Taude.app && hdiutil detach "$mount" > /dev/null
codesign --verify --deep --strict /Applications/Taude.app && say "the signature is whole"
open /Applications/Taude.app || exit 1
sleep 12; picture 1-first-start
pgrep -x taude > /dev/null || { say "PROBLEM: the app is not running"; ls -t ~/Library/Logs/DiagnosticReports | head; exit 1; }

# The button is in the middle of the window, 137 points above its lower edge.
osascript <<'A' || { say "PROBLEM: could not press the button"; exit 1; }
tell application "System Events" to tell process "taude"
  set frontmost to true
  delay 1
  set {leftEdge, topEdge} to position of window 1
  set {wide, high} to size of window 1
  click at {leftEdge + (wide div 2), topEdge + high - 137}
end tell
A
sleep 5; picture 2-pressed

port=""
for round in $(seq 1 120); do
  sleep 10
  for try in $(seq 8888 8908); do
    curl -fsS -m 2 "http://127.0.0.1:$try/api/health" > "$pictures/health.json" 2>/dev/null && port=$try && break
  done
  [ -n "$port" ] && break
  [ $((round % 6)) = 0 ] && picture "3-installing-$round"
done
[ -n "$port" ] || { say "PROBLEM: the server never came"; find ~/.taude -name '*.log' -exec tail -40 {} \; 2>/dev/null; exit 1; }
say "the server answers on $port: $(head -c 300 "$pictures/health.json")"
sleep 25; picture 4-open
ps -axo rss,comm | sort -rn | head -12 | awk '{ printf "%6d MB  %s\n", $1 / 1024, $2 }'
du -sh ~/.taude

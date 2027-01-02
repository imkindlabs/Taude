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

# A script can't press a button inside a web page, so the mouse does it: the button is in the middle of the window, 137
# points above its lower edge.
place=$(osascript <<'A'
tell application "System Events" to tell process "taude"
  set frontmost to true
  delay 1
  set {leftEdge, topEdge} to position of window 1
  set {wide, high} to size of window 1
  return ((leftEdge + wide div 2) as text) & " " & ((topEdge + high - 137) as text)
end tell
A
) || { say "PROBLEM: no window"; exit 1; }
say "the button is at $place"
cat > /tmp/press.swift <<'S'
import CoreGraphics
import Foundation
let at = CGPoint(x: Double(CommandLine.arguments[1])!, y: Double(CommandLine.arguments[2])!)
for kind in [CGEventType.mouseMoved, .leftMouseDown, .leftMouseUp] {
  CGEvent(mouseEventSource: nil, mouseType: kind, mouseCursorPosition: at, mouseButton: .left)!.post(tap: .cghidEventTap)
  usleep(200_000)
}
S
swift /tmp/press.swift $place
sleep 8; picture 2-pressed
for second in $(seq 1 60); do [ -d ~/.taude/studio ] && break; sleep 1; done
[ -d ~/.taude/studio ] || { say "PROBLEM: Get Started did nothing"; picture 2-nothing; exit 1; }

port=""
for round in $(seq 1 120); do
  sleep 10
  for try in $(seq 8888 8908); do
    curl -fsS -m 2 "http://127.0.0.1:$try/api/health" > "$pictures/health.json" 2>/dev/null && port=$try && break
  done
  [ -n "$port" ] && break
  [ $((round % 6)) = 0 ] && picture "3-installing-$round"
  pgrep -f install.sh > /dev/null && idle=0 || idle=$((${idle:-0} + 1))
  [ "$idle" -lt 9 ] || { picture 3-stopped; break; }
done
[ -n "$port" ] || { say "PROBLEM: the server never came"; find ~/.taude -name '*.log' -exec tail -40 {} \; 2>/dev/null; exit 1; }
say "the server answers on $port: $(head -c 300 "$pictures/health.json")"
sleep 25; picture 4-open
ps -axo rss,comm | sort -rn | head -12 | awk '{ printf "%6d MB  %s\n", $1 / 1024, $2 }'
du -sh ~/.taude

# The engine that came with the setup answers with a model of one megabyte.
engine=$(find ~/.taude -name llama-server -type f -perm -u+x | head -1)
[ -n "$engine" ] || { say "PROBLEM: no engine"; exit 1; }
curl -fsSL -o /tmp/tiny.gguf https://huggingface.co/ggml-org/models/resolve/main/tinyllamas/stories260K.gguf || exit 1
"$engine" -m /tmp/tiny.gguf --port 9911 > "$pictures/engine.log" 2>&1 &
for second in $(seq 1 60); do curl -fsS -m 2 http://127.0.0.1:9911/health > /dev/null 2>&1 && break; sleep 1; done
answer=$(curl -fsS -m 60 http://127.0.0.1:9911/completion -d '{"prompt":"Once upon a time","n_predict":16}') || { say "PROBLEM: the engine does not answer"; tail -20 "$pictures/engine.log"; exit 1; }
say "the engine answers: $(printf '%s' "$answer" | head -c 160)"
kill %1

~/.taude/studio/unsloth_studio/bin/python "$(dirname "$0")/try_direct.py" || { say "PROBLEM: the direct line"; exit 1; }

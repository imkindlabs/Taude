#!/bin/bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
#
# Puts the newest Taude into Applications and opens it. Asks for no password.
#
#   curl -fsSL https://raw.githubusercontent.com/imkindlabs/Taude/main/scripts/install_mac.sh | bash
set -euo pipefail

main() {
  [ "$(uname -s)" = Darwin ] || { echo "This is for a Mac. Other systems: https://github.com/imkindlabs/Taude#install" >&2; exit 1; }
  if pgrep -xq taude; then echo "Taude is open. Quit it and run this again." >&2; exit 1; fi
  work=$(mktemp -d)
  trap 'hdiutil detach "$work/disk" > /dev/null 2>&1 || true; rm -rf "$work"' EXIT
  echo "Downloading Taude"
  curl -fL --progress-bar -o "$work/Taude.dmg" https://github.com/imkindlabs/Taude/releases/latest/download/Taude-Mac.dmg
  hdiutil attach "$work/Taude.dmg" -nobrowse -readonly -mountpoint "$work/disk" > /dev/null
  apps=/Applications
  [ -w "$apps" ] || { apps="$HOME/Applications"; mkdir -p "$apps"; }
  ditto "$work/disk/Taude.app" "$apps/Taude.app.new"
  codesign --verify --deep --strict "$apps/Taude.app.new"
  rm -rf "$apps/Taude.app"
  mv "$apps/Taude.app.new" "$apps/Taude.app"
  open "$apps/Taude.app"
  echo "Taude is in $apps and opens now."
}

# Only once all of it has arrived.
main

# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0
#
# What kind of machine this is and whether Bleep is on it. Changes nothing.
say() { printf '%s%s=%s\n' '@bleep-' "$1" "$2"; }
say system "$(uname -s)"
say machine "$(uname -m)"
[ -r /etc/os-release ] && say label "$(. /etc/os-release; printf '%s' "$PRETTY_NAME")"
say libc "$(getconf GNU_LIBC_VERSION 2>/dev/null)"
home=
[ -r "$HOME/.bleep/desktop_studio_home" ] && home=$(head -n 1 "$HOME/.bleep/desktop_studio_home")
[ -n "$home" ] && [ -d "$home" ] || home="$HOME/.bleep/studio"
say home "$home"
python="$home/unsloth_studio/bin/python"
if [ ! -e "$home/setup-unfinished" ] && [ -x "$python" ]; then
  # Read from the files: starting Python takes seconds on a small machine.
  for studio in "$home"/unsloth_studio/lib/python3*/site-packages/studio; do
    [ -r "$studio/door.py" ] || continue
    say python "$python"
    say version "$(sed -n 's/^BLEEP_VERSION = "\(.*\)"/\1/p' "$studio/backend/utils/bleep_version.py" 2>/dev/null)"
    grep -q '"--level"' "$studio/backend/core/computers/door.py" 2>/dev/null && say phones yes
    break
  done
fi
say free "$(df -Pk "$HOME" 2>/dev/null | awk 'NR==2 {print $4}')"
say memory "$(awk '/^MemTotal:/ {print $2}' /proc/meminfo 2>/dev/null)"
command -v nvidia-smi >/dev/null 2>&1 && say gpu "$(nvidia-smi --query-gpu=name --format=csv,noheader 2>/dev/null | head -n 1)"
command -v git >/dev/null 2>&1 && say git yes
command -v bwrap >/dev/null 2>&1 && say lock yes
if [ "$(id -u)" = 0 ] || sudo -n true >/dev/null 2>&1; then say admin yes; fi
[ -r "$home/set-up.pid" ] && grep -q set-up.sh "/proc/$(cat "$home/set-up.pid")/cmdline" 2>/dev/null && say busy yes
exit 0

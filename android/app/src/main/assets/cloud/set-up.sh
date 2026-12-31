#!/bin/sh
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
#
# Puts Taude on this machine, for the person who runs it:
#
#   sh set-up.sh HOME PACK SHA256 [gpu]
#
# The phone sent this file and PACK, which is Taude's server (android/server/pack.py), and starts it on its own, so the
# phone may lose its connection or be put away. Everything goes into the folder HOME, and deleting that undoes it. Only
# Git and bubblewrap, which keeps a model inside its folder, come from the system's own shop, and only where this may
# install something. And ~/.config/systemd/user/taude.service starts Taude with the machine, as long as HOME is there.
# Safe to run again after it broke off: what is there is kept.
set -eu

home=$1 pack=$2 sum=$3 gpu=${4:-}
# The same files and checksums as in install.sh.
uv_version=0.13.5
case "$(uname -m)" in
  x86_64 | amd64) uv_file=uv-x86_64-unknown-linux-gnu.tar.gz uv_sum=f68d291c75783122dad58ab77def0e13f3233f358731db5d6d7e8715603b928f ;;
  aarch64 | arm64) uv_file=uv-aarch64-unknown-linux-gnu.tar.gz uv_sum=4bb69cf95ed13f23713bb7bc09f241896ea0c75b7c557e615a20604b82f9c403 ;;
  *) echo "@fail other_system"; exit 1 ;;
esac

step() { echo "@step $1"; }
fail() { trap - EXIT; echo "@fail $1"; exit 1; }
has() { command -v "$1" >/dev/null 2>&1; }
trap 'echo "@fail failed"' EXIT

mkdir -p "$home/bin" "$home/cache"
# Nobody else on this machine has any business in here.
chmod 700 "$home"
cd "$home"
# As long as this file is there, whoever looks sees a set-up that broke off, not a Taude to use.
: > setup-unfinished
export UV_CACHE_DIR="$home/cache/uv" UV_PYTHON_INSTALL_DIR="$home/python" UV_NO_PROGRESS=1 UNSLOTH_STUDIO_HOME="$home" PYTHONUTF8=1
python="$home/unsloth_studio/bin/python"
uv="$home/bin/uv"

step tools
admin=
if [ "$(id -u)" = 0 ]; then admin=env; elif has sudo && sudo -n true 2>/dev/null; then admin="sudo -n env"; fi
apt="$admin DEBIAN_FRONTEND=noninteractive NEEDRESTART_SUSPEND=1 apt-get -q -o DPkg::Lock::Timeout=600"
want=
has git || want="$want git"
has bwrap || want="$want bubblewrap"
has curl || has wget || has python3 || want="$want curl"
if [ -n "$want" ] && [ -n "$admin" ]; then
  # A machine that was made a minute ago is still installing its own updates; apt waits for that.
  if has apt-get; then
    for again in 1 2 3 4 5 6; do $apt update && break; sleep 10; done
    $apt install -y --no-install-recommends ca-certificates $want || echo "apt-get could not install$want"
  elif has dnf; then $admin dnf install -y -q $want || echo "dnf could not install$want"
  elif has yum; then $admin yum install -y -q $want || echo "yum could not install$want"
  elif has zypper; then $admin zypper --non-interactive install $want || echo "zypper could not install$want"
  elif has pacman; then $admin pacman -Sy --needed --noconfirm $want || echo "pacman could not install$want"
  fi
fi
# Ubuntu lets bubblewrap work only with a profile, which it ships and does not switch on.
if [ "$(id -u)" != 0 ] && [ -n "$admin" ] && has bwrap && has apt-get &&
  [ "$(cat /proc/sys/kernel/apparmor_restrict_unprivileged_userns 2>/dev/null)" = 1 ] &&
  ! bwrap --ro-bind / / true 2>/dev/null; then
  profile=/usr/share/apparmor/extra-profiles/bwrap-userns-restrict
  {
    [ -r "$profile" ] || $apt install -y --no-install-recommends apparmor-profiles
    $admin install -m 644 "$profile" /etc/apparmor.d/ && $admin apparmor_parser -r /etc/apparmor.d/bwrap-userns-restrict
  } || echo "The profile for bubblewrap could not be switched on."
fi
has git || echo "@note no_git"
bwrap --ro-bind / / true 2>/dev/null || echo "@note no_lock"

step python
if ! "$uv" --version 2>/dev/null | grep -q "^uv $uv_version"; then
  from="https://github.com/astral-sh/uv/releases/download/$uv_version/$uv_file"
  if has curl; then curl -fsSL --retry 3 -o bin/uv.tar.gz "$from" || fail no_internet
  elif has wget; then wget -q -O bin/uv.tar.gz "$from" || fail no_internet
  elif has python3; then
    python3 -c 'import sys, urllib.request as web; web.urlretrieve(sys.argv[1], sys.argv[2])' "$from" bin/uv.tar.gz || fail no_internet
  else fail no_curl
  fi
  echo "$uv_sum  bin/uv.tar.gz" | sha256sum -c - >/dev/null || fail damaged
  tar -xzf bin/uv.tar.gz -C bin --strip-components=1
  rm -f bin/uv.tar.gz bin/uvx bin/uvw
fi
[ -x "$python" ] || "$uv" venv --quiet --python 3.12 "$home/unsloth_studio"

step taude
echo "$sum  $pack" | sha256sum -c - >/dev/null || { rm -f "$pack"; fail damaged; }
wheel="$home/cache/$(basename "$pack" .xz)"
"$python" -c 'import lzma, shutil, sys
with lzma.open(sys.argv[1]) as packed, open(sys.argv[2], "wb") as whole: shutil.copyfileobj(packed, whole)' "$pack" "$wheel"
# An older one that is running would keep half of its old files in use.
"$python" -m studio.door stop >/dev/null 2>&1 || true

step parts
"$uv" pip install --python "$python" --reinstall-package unsloth "unsloth[studio] @ file://$wheel"
site=$("$python" -c 'import studio, os; print(os.path.dirname(studio.__file__))')
"$uv" pip install --python "$python" --no-deps -r "$site/backend/requirements/no-torch-runtime.txt"
"$python" -c 'import sys; from studio import install_manifest as record; sys.exit(not record.write_manifest(steps_total=1, no_torch=True))'
rm -f "$wheel" "$pack"

if [ -n "$gpu" ]; then
  # Models from elsewhere work without it, and Taude offers to fetch it again.
  step engine
  UNSLOTH_PROGRESS_PERCENT_STEP=5 "$python" "$site/install_llama_prebuilt.py" \
    --install-dir "$home/llama.cpp" --llama-tag latest --published-repo unslothai/llama.cpp || echo "@note no_engine"
fi

# A rented machine starts again now and then, and what is planned on it should not wait until its owner looks in. Not
# every machine has systemd, and not every one lets a plain user do this: there Taude starts when the phone connects.
if has loginctl && { $admin loginctl enable-linger "$(id -un)" || loginctl enable-linger; } 2>/dev/null; then
  units="$HOME/.config/systemd/user"
  mkdir -p "$units/default.target.wants"
  cat > "$units/taude.service" << UNIT
[Unit]
Description=Taude
ConditionPathExists=$python
ConditionPathExists=!$home/setup-unfinished

[Service]
Type=oneshot
RemainAfterExit=yes
Environment="UNSLOTH_STUDIO_HOME=$home" PYTHONUTF8=1
ExecStart="$python" -m studio.door wake

[Install]
WantedBy=default.target
UNIT
  ln -sf ../taude.service "$units/default.target.wants/taude.service"
else echo "Taude starts when the phone connects, not with this machine."
fi

rm -f setup-unfinished
trap - EXIT
echo "@done"

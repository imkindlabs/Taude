# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Computers that are reached over SSH: a server in a rack, a rented one with a big graphics card.

What a person already set up for ``ssh`` is used as it is: the names in ``~/.ssh/config``, jump hosts,
keys, the agent and the known hosts. Nothing in that folder is ever written. Whatever has to be asked
(is this the right computer, a password, a code) goes through one *ask* function, so a connection that
comes back by itself, with nobody there to answer, says so instead of guessing.

Over the connection runs ``studio.door``, which names a port on the loopback over there. That port is
brought here, and from then on it is a computer like any other (``core.computers.line``)."""

from __future__ import annotations

import asyncio
import base64
import getpass
import json
import re
import shlex
import socket
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Awaitable, Callable, Optional

from core.computers import line
from core.computers.door import MARK
from loggers import get_logger
from storage import credential_secrets

logger = get_logger(__name__)

KEY_KIND = "computer_ssh"
_CONNECT_SECONDS = 15
# People look for their phone and its code. The other end gives up long before.
_LOGIN_SECONDS = 600
_DOOR_SECONDS = 300
_ASK_AGAIN = 3
# After wrong passwords many servers turn an address away for a while, and say nothing about it.
_TURNED_AWAY_SECONDS = 70
_KNOCK_AGAIN_SECONDS = 4
_HOPS = 4
_NOT_A_COMPUTER = ("github.com", "gitlab.com", "bitbucket.org", "ssh.dev.azure.com", "codeberg.org")

Ask = Callable[[dict], Awaitable[Optional[dict]]]


class Failed(Exception):
    """It did not work. The first argument is a short word the window has a sentence for."""

    def __init__(self, code: str, text: str = "") -> None:
        super().__init__(code)
        self.code = code
        self.text = text


class NeedsYou(Failed):
    """Something has to be answered, and nobody is there."""

    def __init__(self) -> None:
        super().__init__("sign_in")


def available() -> bool:
    from importlib.util import find_spec

    return find_spec("asyncssh") is not None


def folder() -> Path:
    return Path.home() / ".ssh"


def _agent() -> Any:
    """Where the agent listens. ``()`` leaves that to the settings of the system."""
    return ()


def _config() -> list[str]:
    return [str(path) for path in (folder() / "config", Path("/etc/ssh/ssh_config")) if path.is_file()]


# --- The computers ``ssh`` knows already ---------------------------------------------------------


def _read(path: Path, depth: int, found: "dict[str, dict]") -> None:
    if depth > 5 or len(found) >= 200:
        return
    try:
        text = path.read_text(encoding = "utf-8", errors = "replace")
    except OSError:
        return
    names: list[str] = []
    for row in text.splitlines():
        match = re.match(r"\s*([A-Za-z]+)(?:\s+|\s*=\s*)(.+?)\s*$", row)
        if match is None:
            continue
        word, value = match[1].lower(), match[2]
        if word == "include":
            for pattern in value.replace('"', "").split():
                wanted = Path(pattern).expanduser()
                base, tail = (Path(wanted.anchor), str(wanted.relative_to(wanted.anchor))) if wanted.is_absolute() \
                    else (folder(), pattern)
                try:
                    for one in sorted(base.glob(tail))[:50]:
                        _read(one, depth + 1, found)
                except (OSError, ValueError, NotImplementedError):
                    continue
        elif word == "host":
            names = [name for name in value.replace('"', "").split() if not re.search(r"[*?!]", name)]
            for name in names:
                found.setdefault(name, {"host": name})
        elif word == "match":
            names = []
        elif word in ("hostname", "user", "port"):
            for name in names:
                found[name].setdefault(word, value.strip('"'))


def hosts() -> list[dict]:
    """The names in the person's own SSH settings, with where they lead."""
    found: dict[str, dict] = {}
    _read(folder() / "config", 0, found)
    listed = []
    for one in found.values():
        where = one.get("hostname", one["host"]).replace("%h", one["host"])
        if where.lower() in _NOT_A_COMPUTER:
            continue
        shown = (f"{one['user']}@" if one.get("user") else "") + where
        if one.get("port") not in (None, "22"):
            shown += f":{one['port']}"
        listed.append({"host": one["host"], "where": shown})
    return listed


def place_of(typed: str) -> dict:
    """``ada@box:2222``, ``ssh ada@box -p 2222`` or a name from the settings."""
    text = typed.strip()
    port = None
    if text.startswith("ssh://"):
        text = text[6:].rstrip("/")
    elif text.startswith("ssh "):
        words = text.split()[1:]
        if "-p" in words[:-1]:
            at = words.index("-p")
            port = words[at + 1]
            del words[at : at + 2]
        if len(words) != 1:
            raise Failed("bad_address")
        text = words[0]
    user, _, host = text.rpartition("@")
    match = re.fullmatch(r"\[?([^\[\]\s/]+?)\]?(?::(\d+))?", host) if host.count(":") < 2 or "]" in host \
        else re.fullmatch(r"([0-9A-Fa-f:.%]+)()", host)
    if match is None or not match[1] or match[1].startswith("-") or re.search(r"[\s'\"\\]", text):
        raise Failed("bad_address")
    port = port or match[2] or None
    if port is not None and not (str(port).isdigit() and 0 < int(port) < 65536):
        raise Failed("bad_address")
    return {"host": match[1], "user": user or None, "port": int(port) if port else None, "keys": {}}


# --- Signing in ----------------------------------------------------------------------------------


@dataclass
class Known:
    """What was answered on the way. Passwords live here and nowhere else, and end with the app."""

    passwords: dict[str, str] = field(default_factory = dict, repr = False)
    phrases: dict[str, str] = field(default_factory = dict, repr = False)
    # Something was typed that this computer could spare the person next time.
    typed: bool = False
    keep_key: bool = False


def _client_for(way: "Way", where: str) -> Any:
    import asyncssh

    class Client(asyncssh.SSHClient):
        shown: Optional[tuple[str, Any]] = None
        knew = False
        met = False

        def __init__(self) -> None:
            self.tries = 0
            self.locked = list(way.locked)

        def validate_host_public_key(self, host: str, addr: str, port: int, key: Any) -> bool:
            # Asked in the middle of the first words. The person is asked when the line is down again.
            Client.shown = (_spot(host, port), key)
            return False

        async def public_key_auth_requested(self) -> Any:
            while self.locked:
                path = self.locked[0]
                wrong = False
                while True:
                    phrase = None if wrong else way.known.phrases.get(path)
                    if phrase is None:
                        said = await way.during({"kind": "phrase", "file": Path(path).name, "wrong": wrong})
                        phrase = (said or {}).get("value")
                    if not phrase:
                        self.locked.pop(0)
                        break
                    try:
                        keys = await asyncio.to_thread(asyncssh.load_keypairs, [path], phrase)
                    except (asyncssh.KeyImportError, asyncssh.KeyEncryptionError, OSError):
                        way.known.phrases.pop(path, None)
                        wrong = True
                        continue
                    way.known.phrases[path] = phrase
                    self.locked.pop(0)
                    return list(keys)
            return None

        async def password_auth_requested(self) -> Optional[str]:
            self.tries += 1
            if self.tries > _ASK_AGAIN:
                return None
            kept = way.known.passwords.get(where) if self.tries == 1 else None
            if kept is not None:
                return kept
            # Asked again, so what is known was wrong. It must not come back after the line was cut.
            way.known.passwords.pop(where, None)
            said = await way.during({"kind": "password", "where": where, "wrong": self.tries > 1, "key": way.may_keep_key})
            value = (said or {}).get("value")
            if not value:
                return None
            way.known.passwords[where] = value
            way.known.typed = True
            way.known.keep_key = bool((said or {}).get("key"))
            return value

        def kbdint_auth_requested(self) -> str:
            return ""

        async def kbdint_challenge_received(self, name: str, instructions: str, lang: str, prompts: Any) -> Any:
            if not prompts:
                return []
            if len(prompts) == 1 and not prompts[0][1] and "password" in prompts[0][0].lower():
                value = await self.password_auth_requested()
                return None if value is None else [value]
            said = await way.during({
                "kind": "code", "where": where, "text": "\n".join(t for t in (name, instructions) if t)[:600],
                "prompts": [{"text": text[:200], "hidden": not echo} for text, echo in prompts[:6]],
            })
            values = (said or {}).get("values")
            if not values or len(values) != len(prompts):
                return None
            way.known.typed = True
            return [str(value) for value in values]

    return Client


def _spot(host: str, port: Optional[int]) -> str:
    return f"[{host}]:{port or 22}"


class Way:
    """One way to a computer: the hosts on it, the keys that are tried, and who answers questions."""

    def __init__(self, place: dict, ask: Ask, known: Optional[Known] = None, own_key: Any = None) -> None:
        self.place = place
        self.ask = ask
        self.known = known or Known()
        self.own_key = own_key
        self.locked: list[str] = []
        self.may_keep_key = False
        self._open_question: Optional[tuple[dict, asyncio.Future]] = None
        self._late: Optional[tuple[dict, Optional[dict]]] = None
        self.opened: list[Any] = []

    async def during(self, question: dict) -> Optional[dict]:
        """Ask while the other end waits. It hangs up after a minute or two, and people take longer than
        that, so the question stays open and its answer is used when the line is there again."""
        late, self._late = self._late, None
        if late is not None and late[0]["kind"] == question["kind"] and not question.get("wrong"):
            return late[1]
        asked = asyncio.ensure_future(self.ask(question))
        self._open_question = (question, asked)
        said = await asyncio.shield(asked)
        self._open_question = None
        return said

    async def _answered_late(self) -> bool:
        if self._open_question is None:
            return False
        question, asked = self._open_question
        self._open_question = None
        self._late = (question, await asked)
        return True

    def close(self) -> None:
        if self._open_question is not None:
            self._open_question[1].cancel()
            self._open_question = None
        for connection in reversed(self.opened):
            connection.close()
        self.opened.clear()

    async def open(self) -> Any:
        try:
            place = self.place
            return await self._open(place["host"], place.get("port"), place.get("user"), None, 0)
        except BaseException:
            self.close()
            raise

    @staticmethod
    def _in_settings(host: str) -> bool:
        return any(one["host"] == host for one in hosts())

    def _plan(self, host: str, port: Optional[int], user: Optional[str]) -> Any:
        import asyncssh

        try:
            return asyncssh.SSHClientConnectionOptions(
                host = host, port = port or (), username = user or (), config = _config() or None,
                client_keys = None, known_hosts = None, agent_path = "",
            )
        except (asyncssh.ConfigParseError, ValueError, OSError) as problem:
            raise Failed("bad_settings", str(problem)) from None

    async def _open(self, host: str, port: Optional[int], user: Optional[str], through: Any, depth: int) -> Any:
        import asyncssh

        if depth > _HOPS:
            raise Failed("bad_settings", "Too many jump hosts")
        plan = await asyncio.to_thread(self._plan, host, port, user)
        if through is None and isinstance(plan.tunnel, str) and plan.tunnel.lower() != "none":
            for hop in plan.tunnel.split(","):
                there = place_of(hop)
                through = await self._open(there["host"], there["port"], there["user"], through, depth + 1)
        # A name from the settings goes the way ``ssh`` itself would go. A typed address says who, or is asked.
        if user is None and depth == 0 and plan.config.get("User") is None and not self._in_settings(host):
            said = await self.ask({"kind": "user", "where": host, "value": getpass.getuser()})
            user = ((said or {}).get("value") or "").strip()
            if not user:
                raise Failed("cancelled")
            self.place["user"] = user
        name = user or plan.username
        where = f"{name}@{host}"
        keys = await asyncio.to_thread(self._keys, plan)
        trusted: dict[str, list[str]] = self.place.setdefault("keys", {})
        client = _client_for(self, where)
        rounds, until = 0, None
        while rounds < 6:
            rounds += 1
            client.shown = None
            try:
                connection = await asyncssh.connect(
                    host, port or (), username = name, config = _config() or None, tunnel = through,
                    client_factory = client, known_hosts = self._known_hosts(plan, client, trusted),
                    client_keys = keys, agent_path = _agent(), connect_timeout = _CONNECT_SECONDS,
                    login_timeout = _LOGIN_SECONDS, keepalive_interval = 15, keepalive_count_max = 4,
                    x11_forwarding = False, agent_forwarding = False, request_pty = False, command = None,
                    server_host_keys_handler = None, gss_auth = False, gss_kex = False,
                )
            except asyncssh.HostKeyNotVerifiable as problem:
                if client.shown is None or client.knew:
                    raise Failed("changed", str(problem)) from None
                spot, key = client.shown
                said = await self.ask({
                    "kind": "host", "where": host, "fingerprint": key.get_fingerprint(),
                    "type": key.get_algorithm().removeprefix("ssh-").removeprefix("ecdsa-sha2-"),
                })
                if not (said or {}).get("yes"):
                    raise Failed("cancelled") from None
                trusted[spot] = [key.export_public_key().decode("ascii").strip()]
            except asyncssh.PermissionDenied as problem:
                raise Failed("denied", str(problem)) from None
            except asyncssh.KeyExchangeFailed as problem:
                raise Failed("changed" if client.knew else "failed", str(problem)) from None
            except socket.gaierror:
                raise Failed("no_such_host") from None
            except (asyncssh.ConnectionLost, OSError, asyncio.TimeoutError) as problem:
                if await self._answered_late():
                    continue
                now = asyncio.get_running_loop().time()
                until = until or now + _TURNED_AWAY_SECONDS
                if client.met and now < until:
                    # It answered a moment ago, so it is there.
                    rounds -= 1
                    await asyncio.sleep(_KNOCK_AGAIN_SECONDS)
                    continue
                raise Failed("cut" if isinstance(problem, asyncssh.Error) else "unreachable", str(problem)) from None
            except asyncssh.Error as problem:
                raise Failed("failed", str(problem)) from None
            else:
                self.opened.append(connection)
                return connection
        raise Failed("cut")

    def _known_hosts(self, plan: Any, client: Any, trusted: dict[str, list[str]]) -> Any:
        import asyncssh

        told = plan.config.get("UserKnownHostsFile")
        files = told if told else [str(folder() / "known_hosts"), str(folder() / "known_hosts2")]
        files = [*files, *(plan.config.get("GlobalKnownHostsFile") or ["/etc/ssh/ssh_known_hosts"])]
        files = [str(Path(one).expanduser()) for one in files]

        def match(host: str, addr: str, port: Optional[int]) -> Any:
            client.met = True
            lists: list[list] = [[], [], [], [], [], [], []]
            for one in files:
                if not Path(one).is_file():
                    continue
                try:
                    found = asyncssh.match_known_hosts(one, host, addr, port)
                except (ValueError, OSError):
                    # One line somebody broke is no reason to trust everything, or nothing.
                    logger.warning("A known_hosts file could not be read")
                    continue
                for kept, more in zip(lists, found):
                    kept.extend(more)
            for text in trusted.get(_spot(host, port), []):
                lists[0].append(asyncssh.import_public_key(text))
            client.knew = bool(lists[0] or lists[1])
            return tuple(lists)

        return match

    def _keys(self, plan: Any) -> Any:
        """What can be offered without asking. Keys behind a passphrase wait their turn in ``locked``."""
        import asyncssh

        self.locked = []
        named = plan.config.get("IdentityFile")
        files = [Path(one).expanduser() for one in named] if named else [
            folder() / f"id_{kind}" for kind in ("ed25519", "ecdsa", "rsa")
        ]
        keys: list = [self.own_key] if self.own_key is not None else []
        for path in files:
            if not path.is_file():
                continue
            try:
                keys.extend(asyncssh.load_keypairs([str(path)]))
            except (asyncssh.KeyEncryptionError, asyncssh.KeyImportError) as problem:
                if "passphrase" in str(problem).lower() or isinstance(problem, asyncssh.KeyEncryptionError):
                    self.locked.append(str(path))
            except (OSError, ValueError):
                continue
        # An empty list would send it looking in the usual folder by itself, and None leaves out the agent.
        return keys or [_stranger()]


_nobodys_key: Any = None


def _stranger() -> Any:
    """A key nobody knows, for where the library wants at least one."""
    global _nobodys_key
    if _nobodys_key is None:
        import asyncssh

        _nobodys_key = asyncssh.generate_private_key("ssh-ed25519")
    return _nobodys_key


# --- Running something there ---------------------------------------------------------------------


@dataclass
class Far:
    """The computer behind a connection: how it wants to be spoken to, and what is there."""

    connection: Any
    windows: bool = False
    system: str = ""
    machine: str = ""
    label: str = ""
    libc: str = ""
    home: str = ""
    python: str = ""
    free_kb: int = 0
    gpu: str = ""

    async def script(self, text: str, *, timeout: float = 60, hear: Optional[Callable[[str], None]] = None) -> tuple[int, str]:
        """Run a few lines there. Sent as text to the shell itself, so its quoting rules do not matter."""
        if self.windows:
            told = "[Console]::OutputEncoding=[Text.Encoding]::UTF8;$ProgressPreference='SilentlyContinue';" + text
            command = "powershell -NoProfile -NonInteractive -EncodedCommand " + base64.b64encode(
                told.encode("utf-16-le")).decode("ascii")
            sent = ""
        else:
            command, sent = "exec sh -s", text + "\n"
        return await _run(self.connection, command, sent, timeout, hear)


async def _run(
    connection: Any, command: str, sent: str, timeout: float, hear: Optional[Callable[[str], None]] = None
) -> tuple[int, str]:
    import asyncssh

    async def go() -> tuple[int, str]:
        process = await connection.create_process(
            command, encoding = "utf-8", errors = "replace", stderr = asyncssh.STDOUT, request_pty = False,
        )
        process.stdin.write(sent)
        process.stdin.write_eof()
        said: list[str] = []
        async for row in process.stdout:
            said.append(row.rstrip("\r\n"))
            del said[:-400]
            if hear is not None:
                hear(said[-1])
        await process.wait_closed()
        return process.exit_status if process.exit_status is not None else -1, "\n".join(said)

    try:
        return await asyncio.wait_for(go(), timeout)
    except asyncio.TimeoutError:
        raise Failed("slow") from None
    except (asyncssh.Error, OSError) as problem:
        raise Failed("cut", str(problem)) from None


# There while Taude is being set up on that computer, and left behind when that breaks off.
UNFINISHED = "setup-unfinished"
_LOOK = r"""
say() { printf '%s%s=%s\n' '@taude-' "$1" "$2"; }
say system "$(uname -s)"
say machine "$(uname -m)"
[ -r /etc/os-release ] && say label "$(. /etc/os-release; printf '%s' "$PRETTY_NAME")"
command -v sw_vers >/dev/null 2>&1 && say label "macOS $(sw_vers -productVersion)"
say libc "$(getconf GNU_LIBC_VERSION 2>/dev/null)"
home=
[ -r "$HOME/.taude/desktop_studio_home" ] && home=$(head -n 1 "$HOME/.taude/desktop_studio_home")
[ -n "$home" ] && [ -d "$home" ] || home="$HOME/.taude/studio"
say home "$home"
python="$home/unsloth_studio/bin/python"
if [ ! -e "$home/@UNFINISHED@" ] && [ -x "$python" ] && "$python" -c 'import importlib.util as u, sys; sys.exit(u.find_spec("studio.door") is None)' >/dev/null 2>&1
then say python "$python"; fi
say free "$(df -Pk "$HOME" 2>/dev/null | awk 'NR==2 {print $4}')"
command -v nvidia-smi >/dev/null 2>&1 && say gpu "$(nvidia-smi --query-gpu=name --format=csv,noheader 2>/dev/null | head -n 1)"
exit 0
""".replace("@UNFINISHED@", UNFINISHED)
_LOOK_WINDOWS = r"""
function say($n, $v) { Write-Output ('@taude-' + $n + '=' + $v) }
say system 'Windows'; say machine $env:PROCESSOR_ARCHITECTURE
say label (Get-CimInstance Win32_OperatingSystem).Caption
$home2 = Join-Path $env:USERPROFILE '.taude\studio'
$pointer = Join-Path $env:USERPROFILE '.taude\desktop_studio_home'
if (Test-Path -LiteralPath $pointer) { $p = (Get-Content -LiteralPath $pointer -TotalCount 1); if ($p -and (Test-Path -LiteralPath $p)) { $home2 = $p } }
say home $home2
$python = Join-Path $home2 'unsloth_studio\Scripts\python.exe'
if (Test-Path -LiteralPath $python) { & $python -c 'import importlib.util as u, sys; sys.exit(u.find_spec(''studio.door'') is None)'; if ($LASTEXITCODE -eq 0) { say python $python } }
"""


async def look(connection: Any) -> Far:
    """What kind of computer it is and whether Taude is there."""
    _, said = await _run(connection, "echo taude-%OS%-", "", 40)
    far = Far(connection)
    if "taude-" not in said:
        raise Failed("no_shell", said[-600:])
    # Only the two shells of Windows leave this as it is or fill it in; a Unix shell says it back too.
    code, said = await far.script(_LOOK, timeout = 60)
    if "@taude-system=" not in said:
        far.windows = True
        code, said = await far.script(_LOOK_WINDOWS, timeout = 90)
    told = dict(re.findall(r"^@taude-([a-z]+)=(.*)$", said, re.MULTILINE))
    if not told.get("system"):
        raise Failed("no_shell", said[-600:])
    far.system, far.machine = told["system"], told.get("machine", "")
    far.label, far.libc = told.get("label", "").strip(), told.get("libc", "").strip()
    far.home, far.python, far.gpu = told.get("home", ""), told.get("python", ""), told.get("gpu", "").strip()
    far.free_kb = int(told["free"]) if told.get("free", "").isdigit() else 0
    return far


async def door(far: Far, *arguments: str, hear: Optional[Callable[[str], None]] = None) -> dict:
    """Run ``studio.door`` there and return the last thing it said."""
    if not far.python:
        raise Failed("no_taude")
    told: list[dict] = []

    def listen(row: str) -> None:
        if row.startswith(MARK):
            try:
                one = json.loads(row[len(MARK) :])
            except ValueError:
                return
            told.append(one)
            if hear is not None and one.get("step"):
                hear(one["step"])

    if far.windows:
        def quoted(text: str) -> str:
            return "'" + text.replace("'", "''") + "'"

        text = f"$env:UNSLOTH_STUDIO_HOME={quoted(far.home)};$env:PYTHONUTF8='1';& {quoted(far.python)} -m studio.door "
        text += " ".join(quoted(one) for one in arguments)
    else:
        text = f"export UNSLOTH_STUDIO_HOME={shlex.quote(far.home)} PYTHONUTF8=1\ncd \"$HOME\"\n"
        text += f"exec {shlex.quote(far.python)} -m studio.door {shlex.join(arguments)} < /dev/null"
    code, said = await far.script(text, timeout = _DOOR_SECONDS, hear = listen)
    last = told[-1] if told else {}
    if last.get("error") or code != 0 or not told:
        raise Failed("not_started", str(last.get("error") or said)[-1500:])
    return last


# --- Our own key, so that a password is typed once ------------------------------------------------

_OPTIONS = "no-agent-forwarding,no-X11-forwarding,no-pty"


def _own_line(key: Any) -> str:
    kind, data = key.export_public_key().decode("ascii").split()[:2]
    return f"{_OPTIONS} {kind} {data} taude"


async def leave_key(far: Far, key: Any) -> bool:
    """Put our key where the person's other keys are. True when it is there."""
    if far.windows:
        return False
    text = f"""
set -e
umask 077
mkdir -p "$HOME/.ssh"
file="$HOME/.ssh/authorized_keys"
touch "$file"
[ ! -s "$file" ] || [ -z "$(tail -c 1 "$file")" ] || echo >> "$file"
echo {shlex.quote(_own_line(key))} >> "$file"
echo taude-kept
"""
    _, said = await far.script(text)
    return "taude-kept" in said


async def take_key(far: Far, key: Any) -> None:
    """Remove exactly our line, and leave everything else in the file as it is."""
    if far.windows:
        return
    data = key.export_public_key().decode("ascii").split()[1]
    await far.script(f"""
file="$HOME/.ssh/authorized_keys"
[ -f "$file" ] || exit 0
umask 077
rest=$(mktemp "$HOME/.ssh/taude.XXXXXX") || exit 0
grep -vF {shlex.quote(data)} "$file" > "$rest"
[ $? -le 1 ] && cat "$rest" > "$file"
rm -f "$rest"
""")


def saved_key(computer_id: str) -> Any:
    import asyncssh

    sealed = credential_secrets.get_secret(KEY_KIND, computer_id)
    if not sealed:
        return None
    try:
        return asyncssh.import_private_key(sealed)
    except (asyncssh.KeyImportError, ValueError):
        return None


def save_key(computer_id: str, key: Any) -> None:
    credential_secrets.upsert_secret(KEY_KIND, computer_id, key.export_private_key().decode("ascii"))


# --- Staying connected ----------------------------------------------------------------------------


class Tunnel:
    """An open connection to one computer, with its server's port brought here."""

    def __init__(self, way: Way, far: Far) -> None:
        self.way = way
        self.far = far
        self._listener: Any = None
        self.address = ""

    @property
    def alive(self) -> bool:
        return bool(self.address) and not self.far.connection.is_closed()

    async def bring(self, port: int) -> str:
        import asyncssh

        if self._listener is not None:
            self._listener.close()
        try:
            self._listener = await self.far.connection.forward_local_port("127.0.0.1", 0, "127.0.0.1", port)
        except (asyncssh.Error, OSError) as problem:
            raise Failed("cut", str(problem)) from None
        self.address = f"http://127.0.0.1:{self._listener.get_port()}"
        return self.address

    def close(self) -> None:
        self.address = ""
        if self._listener is not None:
            self._listener.close()
        self.way.close()


_tunnels: dict[str, Tunnel] = {}
_answered: dict[str, Known] = {}
# Trying keys again and again gets an address locked out. So after a no, the person has to ask for it.
_waiting: set[str] = set()
_doors: dict[str, asyncio.Lock] = {}


def at_the_door(computer_id: str) -> asyncio.Lock:
    """One at a time: two who find no server there would each start one."""
    return _doors.setdefault(computer_id, asyncio.Lock())


def connected(computer_id: str) -> bool:
    tunnel = _tunnels.get(computer_id)
    return tunnel is not None and tunnel.alive


async def _nobody(_question: dict) -> Optional[dict]:
    raise NeedsYou


def hold(computer_id: str, tunnel: Tunnel) -> None:
    before = _tunnels.pop(computer_id, None)
    if before is not None and before is not tunnel:
        before.close()
    _tunnels[computer_id] = tunnel
    _answered[computer_id] = tunnel.way.known
    _waiting.discard(computer_id)


async def address_of(computer: "line.Computer", *, again: bool = False) -> str:
    """Where its server can be reached from here. *again*: that address was tried and is silent."""
    tunnel = _tunnels.get(computer.id)
    if tunnel is not None and tunnel.alive and not again:
        return tunnel.address
    if not available():
        raise line.Unreachable
    from core.linked_devices import link as own

    try:
        if tunnel is None or not tunnel.alive:
            if computer.id in _waiting:
                raise NeedsYou
            key = await asyncio.to_thread(saved_key, computer.id)
            way = Way(json.loads(json.dumps(computer.ssh)), _nobody, _answered.get(computer.id), key)
            connection = await way.open()
            try:
                far = Far(connection, **(computer.ssh or {}).get("there", {}))
                tunnel = Tunnel(way, far)
            except BaseException:
                way.close()
                raise
        name = await asyncio.to_thread(own.computer_name)
        before = _tunnels.get(computer.id)
        async with at_the_door(computer.id):
            # Somebody signed in to it or updated it while this waited.
            newer = _tunnels.get(computer.id)
            if newer is not None and newer is not before and newer.alive:
                if tunnel is not newer:
                    tunnel.close()
                return newer.address
            told = await door(tunnel.far, "open", "--name", name, "--platform", own.platform_name(), "--id", computer.id)
            if told.get("gone"):
                tunnel.close()
                raise line.NotLinked
            address = await tunnel.bring(int(told["port"]))
            hold(computer.id, tunnel)
        return address
    except Failed as problem:
        if tunnel is not None and tunnel is not _tunnels.get(computer.id):
            tunnel.close()
        if isinstance(problem, NeedsYou) or problem.code in ("denied", "changed", "no_taude", "bad_settings"):
            _waiting.add(computer.id)
            raise line.SignIn from None
        logger.info("computers.ssh.unreachable computer=%s reason=%s", computer.id, problem.code)
        raise line.Unreachable from None


async def leave(computer: "line.Computer") -> None:
    """The computer was removed from the list here. Clean up over there, if the way is open."""
    tunnel = _tunnels.pop(computer.id, None)
    key = await asyncio.to_thread(saved_key, computer.id)
    try:
        if tunnel is None or not tunnel.alive:
            way = Way(json.loads(json.dumps(computer.ssh)), _nobody, _answered.get(computer.id), key)
            tunnel = Tunnel(way, Far(await way.open(), **(computer.ssh or {}).get("there", {})))
        await door(tunnel.far, "close", "--id", computer.id)
        if key is not None:
            await take_key(tunnel.far, key)
    except Failed as problem:
        logger.info("computers.ssh.left_behind computer=%s reason=%s", computer.id, problem.code)
    finally:
        if tunnel is not None:
            tunnel.close()
        _answered.pop(computer.id, None)
        _waiting.discard(computer.id)
        await asyncio.to_thread(credential_secrets.delete_secret, KEY_KIND, computer.id)

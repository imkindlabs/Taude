# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Adding a computer over SSH, one question at a time. The window asks how far it is and answers.

There is one at a time. It goes on when the window closes in the middle of setting Bleep up, because that
takes minutes, and the window finds it again."""

from __future__ import annotations

import asyncio
import json
from typing import Any, Callable, Optional

from core.computers import line, ssh, ssh_setup
from core.linked_devices import link as own
from loggers import get_logger
from storage import computers_db

logger = get_logger(__name__)

Keep = Callable[..., dict]


class Session:
    def __init__(self, place: dict, keep: Keep, computer_id: Optional[str] = None, *, update: bool = False) -> None:
        self.place = place
        self.computer_id = computer_id
        self.update = update
        self.state = "connecting"
        self.question: Optional[dict] = None
        self.problem: Optional[dict] = None
        self.computer: Optional[str] = None
        self.steps: list[dict] = []
        self._keep = keep
        self._asked = 0
        self._answer: Optional[asyncio.Future] = None
        self._work = asyncio.ensure_future(self._run())

    @property
    def over(self) -> bool:
        return self.state in ("done", "failed")

    def view(self) -> dict:
        return {
            "host": self.place["host"], "state": self.state, "question": self.question, "problem": self.problem,
            "steps": self.steps, "computer": self.computer,
        }

    # --- Questions

    async def ask(self, question: dict) -> Optional[dict]:
        self._asked += 1
        before, self.state = self.state, "question"
        self.question = {**question, "id": self._asked}
        self._answer = asyncio.get_running_loop().create_future()
        try:
            return await self._answer
        finally:
            self.question, self._answer = None, None
            if self.state == "question":
                self.state = before

    def answer(self, number: int, said: Optional[dict]) -> bool:
        if self.question is None or self.question["id"] != number or self._answer is None or self._answer.done():
            return False
        self._answer.set_result(said)
        return True

    # --- Progress

    def _tell(self, step: str, detail: str) -> None:
        for one in self.steps:
            if one["id"] == step:
                one["state"], one["detail"] = "now", detail or one["detail"]
                return
            one["state"], one["detail"] = "done", ""

    async def _run(self) -> None:
        way: Optional[ssh.Way] = None
        held = False
        try:
            import asyncssh

            fresh = await asyncio.to_thread(asyncssh.generate_private_key, "ssh-ed25519")
            saved = await asyncio.to_thread(ssh.saved_key, self.computer_id) if self.computer_id else None
            way = ssh.Way(self.place, self.ask, own_key = saved)
            way.may_keep_key = True
            connection = await way.open()
            self.state = "looking"
            far = await ssh.look(connection)
            fresh_there = not far.python
            if fresh_there or self.update:
                reason = ssh_setup.why_not(far)
                if reason:
                    raise ssh.Failed(reason)
                if fresh_there:
                    said = await self.ask({
                        "kind": "setup", "system": far.label or far.system, "gpu": far.gpu, "freeGb": far.free_kb >> 20,
                    })
                    if not (said or {}).get("yes"):
                        raise ssh.Failed("cancelled")
                self.state = "setup"
                self.steps = [{"id": step, "state": "next", "detail": ""} for step in ssh_setup.STEPS]
                await ssh_setup.set_up(far, self._tell)
                self._tell("start", "")
            else:
                self.state = "opening"
            tunnel = ssh.Tunnel(way, far)
            async with ssh.at_the_door(self.computer_id or ""):
                if self.steps:
                    # The one that runs is still the old one. It went on working until here.
                    stopped = (await ssh.door(far, "stop")).get("stopped")
                    if self.update and not stopped:
                        raise ssh.Failed("restart_there")
                told = await self._door(far)
                await tunnel.bring(int(told["port"]))
                if way.known.keep_key and await ssh.leave_key(far, fresh):
                    await asyncio.to_thread(ssh.save_key, told["id"], fresh)
                row = await asyncio.to_thread(self._save, told, far)
                ssh.hold(row["id"], tunnel)
                held = True
            line.forget(row["id"])
            for one in self.steps:
                one["state"], one["detail"] = "done", ""
            self.computer = row["id"]
            self.state = "done"
        except ssh.Failed as problem:
            self._fail(problem.code, problem.text)
        except asyncio.CancelledError:
            self._fail("cancelled")
        except Exception as problem:  # noqa: BLE001 - shown to the person, who is waiting for it
            logger.exception("computers.ssh.failed")
            self._fail("failed", f"{type(problem).__name__}: {problem}")
        finally:
            if way is not None and not held:
                way.close()

    async def _door(self, far: ssh.Far) -> dict:
        name = await asyncio.to_thread(own.computer_name)
        whose = ("--name", name, "--platform", own.platform_name())
        if self.computer_id:
            told = await ssh.door(far, "open", *whose, "--id", self.computer_id)
            if not told.get("gone"):
                return told
        # New here, or removed over there. Whoever just signed in by hand wants it back.
        return await ssh.door(far, "open", *whose)

    def _save(self, told: dict, far: ssh.Far) -> dict:
        place = {
            **json.loads(json.dumps(self.place)),
            "there": {name: getattr(far, name) for name in ("windows", "system", "machine", "label", "libc", "home", "python", "gpu")},
        }
        if self.computer_id == told["id"]:
            computers_db.update(told["id"], ssh = place, seen = True)
            row = computers_db.get(told["id"])
            assert row is not None
            return row
        row = self._keep(told, [], place)
        if self.computer_id:
            line.forget(self.computer_id)
            computers_db.remove(self.computer_id)
        return row

    def _fail(self, code: str, text: str = "") -> None:
        self.state = "failed"
        self.problem = {"code": code, "text": text[-1500:]}
        if code != "cancelled":
            logger.info("computers.ssh.failed reason=%s", code)

    async def cancel(self) -> None:
        self._work.cancel()
        await asyncio.wait((self._work,), timeout = 5)


current: Optional[Session] = None


async def start(place: dict, keep: Keep, computer_id: Optional[str] = None, *, update: bool = False) -> Session:
    global current
    if current is not None and not current.over:
        if update and current.update and current.computer_id == computer_id:
            # Its window was closed in between, and it went on.
            return current
        await current.cancel()
    current = Session(place, keep, computer_id, update = update)
    return current


async def stop() -> None:
    global current
    if current is not None and not current.over:
        await current.cancel()
    current = None

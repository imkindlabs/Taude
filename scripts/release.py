# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Signs the files of a draft release and publishes it.

    gh workflow run release.yml            builds the files and puts them into a draft, about an hour
    python scripts/release.py KEYS         signs them and shows what would be published
    python scripts/release.py KEYS --publish
    python scripts/release.py KEYS --test  signs a copy of the published phone app and a small file, puts nothing out

The same runs on GitHub, with the keys from its encrypted secrets: .github/workflows/sign.yml

KEYS is a folder with taude-updates.key, taude-phone.jks and taude-phone.properties. Installed copies take an update
only when it is signed with the same keys, so a lost key means that everybody has to install Taude by hand again.
Needs gh (signed in), node, ANDROID_HOME with its build-tools, JAVA_HOME and the Python package cryptography."""

import base64
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REPOSITORY = "imkindlabs/Taude"
WINDOWS, MAC, PHONE = "Taude-Windows.exe", "Taude-Mac.app.tar.gz", "Taude-Android.apk"
UNSIGNED = "Taude-Android-unsigned.apk"


def run(*command: str, env: "dict[str, str] | None" = None) -> str:
    program = shutil.which(command[0]) or command[0]
    done = subprocess.run([program, *command[1:]], capture_output=True, text=True, encoding="utf-8", env={**os.environ, **(env or {})})
    if done.returncode:
        # Never the command itself: it may hold a password.
        raise SystemExit(f"{Path(command[0]).name} failed:\n{done.stdout[-1500:]}{done.stderr[-1500:]}")
    return done.stdout


def build_tools() -> Path:
    found = (Path(os.environ["ANDROID_HOME"]) / "build-tools").iterdir()
    return max(found, key=lambda one: [int(part) for part in re.findall(r"\d+", one.name)])


def sign_phone(folder: Path, keys: Path) -> None:
    told = dict(line.split("=", 1) for line in (keys / "taude-phone.properties").read_text().split())
    tools = build_tools()
    java = str(Path(os.environ["JAVA_HOME"]) / "bin" / "java")
    signer = str(tools / "lib" / "apksigner.jar")
    aligned = folder / "aligned.apk"
    run(str(tools / "zipalign"), "-f", "-P", "16", "4", str(folder / UNSIGNED), str(aligned))
    run(
        java, "-jar", signer, "sign", "--ks", str(keys / "taude-phone.jks"), "--ks-key-alias", told["keyAlias"],
        "--ks-pass", "env:TAUDE_STORE", "--key-pass", "env:TAUDE_KEY", "--v1-signing-enabled", "false", "--out", str(folder / PHONE), str(aligned),
        env={"TAUDE_STORE": told["storePassword"], "TAUDE_KEY": told["keyPassword"]},
    )
    print("phone:", phone_certificate(folder / PHONE))
    for extra in (aligned, folder / UNSIGNED, folder / f"{PHONE}.idsig"):
        extra.unlink(missing_ok=True)


def sign_update(file: Path, keys: Path) -> str:
    """The signature as the app wants it, checked with the key that is in the app."""
    run("npx", "-y", "@tauri-apps/cli@2.10.1", "signer", "sign", "-f", str(keys / "taude-updates.key"), "-p", "", str(file))
    made = file.with_name(file.name + ".sig")
    signature = made.read_text().strip()
    made.unlink()
    config = json.loads((ROOT / "studio/src-tauri/tauri.conf.json").read_text(encoding="utf-8"))
    from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

    public = base64.b64decode(base64.b64decode(config["plugins"]["updater"]["pubkey"]).decode().splitlines()[1])
    said = base64.b64decode(base64.b64decode(signature).decode().splitlines()[1])
    if said[:2] != b"ED" or said[2:10] != public[2:10]:
        raise SystemExit("This is not the key that is in the app.")
    Ed25519PublicKey.from_public_bytes(public[10:]).verify(said[10:], hashlib.blake2b(file.read_bytes()).digest())
    return signature


def phone_certificate(file: Path) -> str:
    """Who signed the phone app. Android takes an update only when this stays the same."""
    signer = str(build_tools() / "lib" / "apksigner.jar")
    seen = run(str(Path(os.environ["JAVA_HOME"]) / "bin" / "java"), "-jar", signer, "verify", "--print-certs", str(file))
    return next(line for line in seen.splitlines() if "SHA-256" in line)


def test(keys: Path) -> None:
    with tempfile.TemporaryDirectory() as made:
        folder = Path(made)
        run("gh", "release", "download", "--repo", REPOSITORY, "--pattern", PHONE, "--dir", made)
        published = phone_certificate(folder / PHONE)
        (folder / PHONE).rename(folder / UNSIGNED)
        sign_phone(folder, keys)
        if phone_certificate(folder / PHONE) != published:
            raise SystemExit("This is not the key of the published phone app.")
        small = folder / "test.bin"
        small.write_bytes(os.urandom(4096))
        sign_update(small, keys)
    print("Both keys work: the phone app and the updates are signed as in the published version. Nothing was put out.")


def main() -> None:
    keys = Path(sys.argv[1]).resolve()
    if "--test" in sys.argv:
        return test(keys)
    version = re.search(r'TAUDE_VERSION = "(.+?)"', (ROOT / "studio/backend/utils/taude_version.py").read_text())[1]
    tag = f"v{version}"
    draft = json.loads(run("gh", "release", "view", tag, "--repo", REPOSITORY, "--json", "isDraft,body,assets"))
    if not draft["isDraft"]:
        raise SystemExit(f"{tag} is out already.")
    with tempfile.TemporaryDirectory() as made:
        folder = Path(made)
        run("gh", "release", "download", tag, "--repo", REPOSITORY, "--dir", made)
        if (folder / UNSIGNED).exists():
            sign_phone(folder, keys)
        address = f"https://github.com/{REPOSITORY}/releases/download/{tag}"
        mac = {"signature": sign_update(folder / MAC, keys), "url": f"{address}/{MAC}"}
        (folder / "latest.json").write_text(json.dumps({
            "version": version,
            "notes": draft["body"].strip().split("\n\n")[0],
            "pub_date": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "platforms": {
                "windows-x86_64": {"signature": sign_update(folder / WINDOWS, keys), "url": f"{address}/{WINDOWS}"},
                "darwin-aarch64": mac,
                "darwin-x86_64": mac,
            },
        }, indent=2), encoding="utf-8")
        run("gh", "release", "upload", tag, "--repo", REPOSITORY, "--clobber", str(folder / PHONE), str(folder / "latest.json"))
        if any(one["name"] == UNSIGNED for one in draft["assets"]):
            run("gh", "release", "delete-asset", tag, UNSIGNED, "--repo", REPOSITORY, "--yes")
        for file in sorted(folder.iterdir()):
            print(f"{file.name}  {file.stat().st_size / 1e6:.1f} MB")
    if "--publish" in sys.argv:
        run("gh", "release", "edit", tag, "--repo", REPOSITORY, "--draft=false", "--latest")
        print(f"Published: https://github.com/{REPOSITORY}/releases/tag/{tag}")
    else:
        print("Signed, still a draft. Run again with --publish to put it out.")


if __name__ == "__main__":
    main()

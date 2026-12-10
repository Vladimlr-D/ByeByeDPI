#!/usr/bin/env python3
"""Sign a verified CI APK using the existing distribution key, never a new key."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile


CHECKER = Path(__file__).with_name("check-r9-apk.py")


def run(*args):
    subprocess.run([str(arg) for arg in args], check=True)


def check_source(apk, commit):
    if not re.fullmatch(r"[a-f0-9]{40}", commit):
        raise ValueError("Expected a full lowercase Git commit SHA")
    # DEX encodes this 40-character ASCII BuildConfig value with a length
    # prefix and terminator. This is a consistency check, not an attestation.
    needle = b"\x28" + commit.encode("ascii") + b"\x00"
    with zipfile.ZipFile(apk) as archive:
        if not any(needle in archive.read(name) for name in archive.namelist()
                   if re.fullmatch(r"classes(?:[0-9]+)?\.dex", name)):
            raise ValueError("Expected source commit not found in APK DEX")


def deliver(apk, tools, keystore, alias, commit, output):
    if not apk.is_file() or not keystore.is_file():
        raise ValueError("Input APK and existing keystore must both exist")
    if os.path.lexists(output):
        raise ValueError("Refusing to overwrite an existing output")
    if not output.parent.is_dir():
        raise ValueError("Output directory does not exist")
    check_source(apk, commit)
    run(sys.executable, CHECKER, apk, tools)
    run(tools / "zipalign", "-c", "4", apk)
    # The temporary file is not published unless every check succeeds.
    with tempfile.TemporaryDirectory(prefix=".netevolve-sign-", dir=output.parent) as temp:
        signed = Path(temp) / "signed.apk"
        command = [tools / "apksigner", "sign", "--ks", keystore,
                   "--ks-key-alias", alias, "--out", signed]
        for flag, env in (("--ks-pass", "NETEVOLVE_KEYSTORE_PASSWORD"),
                          ("--key-pass", "NETEVOLVE_KEY_PASSWORD")):
            if env in os.environ:
                command.extend((flag, "env:" + env))
        # Otherwise apksigner prompts; no password is supplied as a literal argument.
        run(*command, apk)
        run(tools / "zipalign", "-c", "4", signed)
        run(sys.executable, CHECKER, signed, tools, "--delivery")
        check_source(signed, commit)
        digest = hashlib.sha256(signed.read_bytes()).hexdigest()
        # Same-filesystem, no-overwrite publication. Even a concurrent file
        # appearing at the destination must not be replaced.
        os.link(signed, output)
    return {"apk": str(output), "sourceCommit": commit, "sha256": digest,
            "distributionSignerChecked": True}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("build_tools", type=Path)
    parser.add_argument("--keystore", type=Path, required=True)
    parser.add_argument("--alias", required=True)
    parser.add_argument("--source-commit", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = deliver(args.apk, args.build_tools, args.keystore, args.alias,
                         args.source_commit, args.output)
    except (ValueError, OSError, subprocess.CalledProcessError, zipfile.BadZipFile) as error:
        parser.exit(1, f"Delivery rejected: {type(error).__name__}: {error}\n")
    print(json.dumps(result))


if __name__ == "__main__":
    main()

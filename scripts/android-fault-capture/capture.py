#!/usr/bin/env python3
"""Explicit local ADB arm/pull for an owned debug build; never uploads a trace."""
import argparse
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import tempfile
import time

APP = "io.github.romanvht.byedpi.lab"
CONFIG = Path(__file__).with_name("config.pbtxt")
TRACE_DIR = "/data/misc/perfetto-traces/"


def adb(device, *args, data=None, timeout=15):
    return subprocess.run(["adb", "-s", device, *args], input=data, text=True,
                          capture_output=True, timeout=timeout, check=True).stdout.strip()


def arm(device, seconds):
    if not 30 <= seconds <= 900:
        raise ValueError("Recording window must be 30–900 seconds")
    if adb(device, "get-state") != "device":
        raise RuntimeError("The chosen ADB device is not ready")
    adb(device, "shell", "test", "-x", "/system/bin/trigger_perfetto")
    adb(device, "shell", "run-as", APP, "id")
    issued = adb(device, "shell", "date", "+%s")
    if not re.fullmatch(r"[0-9]{10}", issued):
        raise RuntimeError("Unexpected device clock")
    nonce = secrets.token_hex(16)
    token = "netevolve_timer_" + nonce
    remote = TRACE_DIR + "netevolve-fault-" + nonce + ".pftrace"
    script = ("umask 077; mkdir -p files && rm -f files/timer-fault-trace.signal"
              " && cat > files/timer-fault-trace.arm.tmp"
              " && mv files/timer-fault-trace.arm.tmp files/timer-fault-trace.arm")
    config = (CONFIG.read_text().replace("__SESSION_TRIGGER__", token)
              .replace("trigger_timeout_ms: 60000", f"trigger_timeout_ms: {seconds * 1000}"))
    adb(device, "shell", "perfetto", "--background-wait", "--txt", "-c", "-", "-o", remote,
        data=config, timeout=35)
    adb(device, "shell", "run-as", APP, "sh", "-c", "'" + script + "'",
        data=issued + "000 " + token + "\n")
    return remote


def _nonce(remote):
    match = re.fullmatch(re.escape(TRACE_DIR) + r"netevolve-fault-([0-9a-f]{32})\.pftrace", remote)
    if not match:
        raise ValueError("Unexpected trace path")
    return match.group(1)


def collect(device, remote, destination, wait):
    token = "netevolve_timer_" + _nonce(remote)
    until = time.monotonic() + wait
    while True:
        try:
            signal = adb(device, "shell", "run-as", APP, "cat",
                         "files/timer-fault-trace.signal", timeout=5)
        except subprocess.CalledProcessError:
            signal = None
        if signal == token:
            break
        if time.monotonic() >= until:
            raise RuntimeError("No matching app fault marker")
        time.sleep(0.35)

    adb(device, "shell", "/system/bin/trigger_perfetto", token, timeout=5)
    print("Matching app marker received; asked system Perfetto to stop", flush=True)
    time.sleep(2)  # 1.5 s tail plus dispatch/flush headroom.
    # ADB pull is supported on Android even when shell stat is unreliable.
    # Keep temporary/incomplete pulls private and publish no partial file.
    until = time.monotonic() + 10
    with tempfile.TemporaryDirectory(prefix="netevolve-trace-", dir=destination.parent) as tmp:
        pending = Path(tmp) / "trace"
        previous = None
        while True:
            pending.unlink(missing_ok=True)
            try:
                adb(device, "pull", remote, str(pending), timeout=5)
                size = pending.stat().st_size
                if size > 0 and size == previous:
                    break
                previous = size
            except subprocess.CalledProcessError:
                previous = None
            if time.monotonic() >= until:
                raise RuntimeError("System Perfetto did not return a trace for the matching trigger")
            time.sleep(0.35)
        pending.chmod(0o600)
        # Hard linking fails on an existing destination, never overwrites it.
        os.link(pending, destination)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="exact serial of the authorized ADB device")
    cmd = parser.add_subparsers(dest="command", required=True)
    a = cmd.add_parser("arm")
    a.add_argument("--seconds", type=int, default=600)
    c = cmd.add_parser("collect")
    c.add_argument("remote")
    c.add_argument("destination", type=Path)
    c.add_argument("--wait", type=int, default=600, choices=range(1, 901), metavar="1..900")
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9._:-]{1,128}", args.serial):
        parser.error("invalid serial")
    try:
        if args.command == "arm":
            print(arm(args.serial, args.seconds))
        else:
            collect(args.serial, args.remote, args.destination, args.wait)
    except (OSError, RuntimeError, subprocess.SubprocessError, ValueError) as error:
        if isinstance(error, (RuntimeError, ValueError)):
            print("Capture unavailable: " + str(error), file=sys.stderr)
        else:
            print("Capture unavailable: " + type(error).__name__, file=sys.stderr)
        raise SystemExit(1)


if __name__ == "__main__":
    main()

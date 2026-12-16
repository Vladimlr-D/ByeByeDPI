#!/usr/bin/env python3
"""Explicit local ADB arm/pull for an owned debug build; never uploads a trace."""
import argparse
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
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
    token = "netevolve_timer_" + secrets.token_hex(16)
    remote = TRACE_DIR + "netevolve-fault-" + secrets.token_hex(12) + ".pftrace"
    script = ("umask 077; mkdir -p files && cat > files/timer-fault-trace.arm.tmp"
              " && mv files/timer-fault-trace.arm.tmp files/timer-fault-trace.arm")
    config = (CONFIG.read_text().replace("__SESSION_TRIGGER__", token)
              .replace("trigger_timeout_ms: 60000", f"trigger_timeout_ms: {seconds * 1000}"))
    adb(device, "shell", "perfetto", "--background-wait", "--txt", "-c", "-", "-o", remote,
        data=config, timeout=35)
    adb(device, "shell", "run-as", APP, "sh", "-c", "'" + script + "'",
        data=issued + "000 " + token + "\n")
    return remote


def collect(device, remote, destination, wait):
    if not re.fullmatch(re.escape(TRACE_DIR) + r"netevolve-fault-[0-9a-f]{24}\.pftrace", remote):
        raise ValueError("Unexpected trace path")
    until = time.monotonic() + wait
    previous = None
    while True:
        try:
            raw = adb(device, "shell", "stat", "-c", "%s", remote, timeout=5)
            size = int(raw)
            if size > 0 and size == previous:
                break
            previous = size
        except subprocess.CalledProcessError:
            previous = None
        if time.monotonic() >= until:
            raise RuntimeError("No complete trace yet: trigger not seen, unsupported, or expired")
        time.sleep(0.35)
    # Reserve the local destination, do not overwrite or expose an existing file.
    fd = os.open(destination, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    os.close(fd)
    try:
        adb(device, "pull", remote, str(destination), timeout=45)
        destination.chmod(0o600)
        if destination.stat().st_size == 0:
            raise RuntimeError("Trace file was empty")
    except Exception:
        destination.unlink(missing_ok=True)
        raise


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="exact serial of the authorized ADB device")
    cmd = parser.add_subparsers(dest="command", required=True)
    a = cmd.add_parser("arm")
    a.add_argument("--seconds", type=int, default=600)
    c = cmd.add_parser("collect")
    c.add_argument("remote")
    c.add_argument("destination", type=Path)
    c.add_argument("--wait", type=int, default=5, choices=range(1, 61), metavar="1..60")
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9._:-]{1,128}", args.serial):
        parser.error("invalid serial")
    try:
        if args.command == "arm":
            print(arm(args.serial, args.seconds))
        else:
            collect(args.serial, args.remote, args.destination, args.wait)
    except (OSError, RuntimeError, subprocess.SubprocessError, ValueError) as error:
        print("Capture unavailable: " + type(error).__name__, file=sys.stderr)
        raise SystemExit(1)


if __name__ == "__main__":
    main()

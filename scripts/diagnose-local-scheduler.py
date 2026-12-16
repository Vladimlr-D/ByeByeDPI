#!/usr/bin/env python3
"""Compare timer and caller delays on one owned local JVM; no sockets."""
from pathlib import Path
import selectors
import signal
import subprocess
import time


def sample(case):
    source = Path(__file__).with_name("LocalTimerStand.java")
    with subprocess.Popen(["java", str(source), case], stdout=subprocess.PIPE, text=True) as proc:
        try:
            with selectors.DefaultSelector() as selector:
                selector.register(proc.stdout, selectors.EVENT_READ)
                if not selector.select(15) or proc.stdout.readline().strip() != "ready":
                    raise RuntimeError("The test JVM did not become ready")
            if case == "process":
                time.sleep(0.10)
                proc.send_signal(signal.SIGSTOP)
                try:
                    time.sleep(1.0)
                finally:
                    proc.send_signal(signal.SIGCONT)
            output, _ = proc.communicate(timeout=10)
            if proc.returncode:
                raise RuntimeError(f"Test JVM exited with {proc.returncode}")
            return tuple(map(int, output.split()))
        finally:
            if proc.poll() is None:
                proc.kill()


def main():
    for case in ("normal", "caller", "process"):
        for trial in range(1, 4):
            main_delay, backup_delay, caller = sample(case)
            print(f"{case:7} {trial}: main {main_delay:+} ms, "
                  f"backstop {backup_delay:+} ms, caller after publish {caller} ms")
            if case == "normal":
                expected = max(main_delay, backup_delay, caller) < 150
            elif case == "caller":
                expected = max(main_delay, backup_delay) < 150 and caller >= 800
            else:
                expected = main_delay > 550 and backup_delay > 450 and caller < 150
            if not expected:
                raise SystemExit("Local timing bands did not separate; rerun outside host contention")


if __name__ == "__main__":
    main()

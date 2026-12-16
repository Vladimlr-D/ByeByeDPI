#!/usr/bin/env python3
"""Verify timing bands on the synthetic emulator only; not a Huawei diagnosis."""
from pathlib import Path
import sys


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def verify(lines):
    marks = {}
    for line in lines:
        if not line.startswith("MARK "):
            continue
        _, mode, role, *numbers = line.split()
        require((mode, role) not in marks, "duplicate mark")
        tid, mono, boot, cpu, due = map(int, numbers)
        require(tid > 0 and mono > 0 and boot > 0 and due > 0 and cpu >= -1, "invalid clock mark")
        marks[mode, role] = (tid, mono, boot, cpu, due)
    require(lines.count("COMPLETE LOCAL_SYNTHETIC") == 1, "fixture did not complete")
    require(len(marks) == 14, "missing or extra markers")
    start, end = marks["run", "start"][1], marks["run", "end"][1]
    require(end > start and all(start <= m[1] <= end for m in marks.values()), "invalid run bounds")
    result = {}
    for mode in ("normal", "caller", "queued"):
        main, backup, published, caller = (marks[mode, role] for role in
                                            ("primary", "backup", "published", "caller"))
        require(main[0] == published[0] and len({main[0], backup[0], caller[0]}) == 3,
                "roles must use distinct threads")
        require(main[1] <= published[1] <= caller[1] and main[4] < backup[4], "invalid ordering")
        require(published[4] == main[1] and caller[4] == published[1], "publication marks not linked")
        delays = [(m[1] - m[4]) / 1e6 for m in (main, backup, caller)]
        p, b, d = delays
        if mode == "normal":
            ok = -2 <= min(delays) and max(delays) < 250
        elif mode == "caller":
            ok = -2 <= min(p, b) and max(p, b) < 250 and 790 <= d < 1700
        else:
            ok = 650 <= p < 1800 and 450 <= b < 1800 and 0 <= d < 250
        require(ok, f"{mode}: timing bands did not separate: {delays}")
        result[mode] = delays
    return result


if __name__ == "__main__":
    for mode, ms in verify(Path(sys.argv[1]).read_text().splitlines()).items():
        print(f"{mode}: primary {ms[0]:.1f} ms, backup {ms[1]:.1f} ms, caller after publish {ms[2]:.1f} ms")

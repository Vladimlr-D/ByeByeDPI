#!/usr/bin/env python3
"""Emit a local PerfettoSQL query for observed fixture TIDs and time windows."""
from pathlib import Path
import sys
from verify_marks import verify


def query(lines):
    verify(lines)
    entries = []
    for line in lines:
        if not line.startswith("MARK "):
            continue
        _, mode, role, tid, mono, boot, _thread_cpu, due = line.split()
        if role not in ("primary", "backup", "caller"):
            continue
        # Translate the relative monotonic window using the adjacent BOOTTIME mark.
        # This is valid for this no-suspend emulator fixture, not device sleep.
        end = int(boot)
        begin = min(end, end - (int(mono) - int(due)))
        entries.append(f"('{mode}', '{role}', {int(tid)}, {begin}, {end})")
    values = ",\n".join(entries)
    return f"""
WITH window(mode, role, tid, begin_ns, end_ns) AS (VALUES {values}),
overlaps AS (
  SELECT w.mode, w.role, w.tid, st.state,
         min(st.ts + st.dur, w.end_ns) - max(st.ts, w.begin_ns) AS overlap_ns
  FROM window w
  JOIN thread t ON t.tid = w.tid
  JOIN thread_state st ON st.utid = t.utid AND st.dur > 0
    AND st.ts < w.end_ns AND st.ts + st.dur > w.begin_ns
)
SELECT mode, role, tid, state, sum(overlap_ns)/1000000.0 AS observed_ms
FROM overlaps
WHERE overlap_ns > 0
GROUP BY mode, role, tid, state
ORDER BY mode, role, tid, state;
"""


if __name__ == "__main__":
    print(query(Path(sys.argv[1]).read_text().splitlines()))

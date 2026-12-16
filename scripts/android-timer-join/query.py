#!/usr/bin/env python3
"""Read the scoped emulator ZIP and emit one trace query; no live collection."""
import hashlib
import json
from pathlib import Path
import sys
import zipfile


def marks(archive, sha):
    with zipfile.ZipFile(archive) as z:
        names = set(z.namelist())
        if len(names) != len(z.infolist()) or sum(v.file_size for v in z.infolist()) > 16 * 1024**2:
            raise ValueError("Invalid archive shape")
        if z.testzip() is not None:
            raise ValueError("Unexpected archive CRC")
        checksums = {}
        for line in z.read("SHA256SUMS.txt").decode().splitlines():
            digest, name = line.split(maxsplit=1)
            if name in checksums or hashlib.sha256(z.read(name)).hexdigest() != digest:
                raise ValueError("Unexpected archive entry")
            checksums[name] = digest
        if checksums.keys() != names - {"SHA256SUMS.txt"}:
            raise ValueError("Incomplete checksum coverage")
        if json.loads(z.read("build.json")).get("commit") != sha:
            raise ValueError("Wrong source commit")
        events = [json.loads(row)["event"] for row in z.read("timeline.jsonl").splitlines()]
    result, pid = {}, None
    for event in events:
        if event["kind"] != "TERMINAL":
            continue
        d = event["details"]
        mode = {"FIXTURE_NORMAL": "normal", "FIXTURE_LATE": "late",
                "FIXTURE_CALLER": "caller"}.get(d.get("reason"))
        if mode is None or mode in result:
            raise ValueError("Unexpected fixture row")
        p, = d["probes"]
        t = p["executionTiming"]
        a = t["schedulerAnchor"]
        if pid is None:
            pid = a["processId"]
        if a["processId"] != pid or d["pid"] != pid or type(pid) is not int or pid <= 0:
            raise ValueError("Invalid process anchor")
        start = a["probeStartElapsedRealtimeMs"]
        if type(start) is not int or start < 0:
            raise ValueError("Invalid start time")
        result[mode] = []
        for field, role in (("primaryDeadline", "NEJoinMain"), ("backupDeadline", "NEJoinBackup")):
            callback = t[field]
            at, tid = callback["callbackAtMs"], callback["callbackThreadId"]
            if type(at) is not int or at < 0 or type(tid) is not int or tid <= 0:
                raise ValueError("Callback not observed")
            result[mode].append((f"NEJoin_{mode}_{role}", tid, 1_000_000 * (start + at)))
        if result[mode][0][1] == result[mode][1][1]:
            raise ValueError("Expected distinct timer threads")
    if set(result) != {"normal", "caller", "late"}:
        raise ValueError("Fixture scopes incomplete")
    return pid, [row for mode in sorted(result) for row in result[mode]]


def query(pid, rows):
    values = ",\n".join(f"('{name}', {tid}, {ts})" for name, tid, ts in rows)
    return f"""
WITH expected(name, tid, at_ns) AS (VALUES {values}),
seen AS (
    SELECT s.name, s.ts, s.dur, t.tid, p.upid
    FROM slice s JOIN thread_track tr ON tr.id = s.track_id
    JOIN thread t ON t.utid = tr.utid JOIN process p ON p.upid = t.upid
    WHERE p.pid = {pid} AND s.name GLOB 'NEJoin_*'
),
brackets AS (
    SELECT upid, min(CASE WHEN name='NEJoin_start' THEN ts END) AS started,
                 max(CASE WHEN name='NEJoin_end' THEN ts END) AS ended
    FROM seen GROUP BY upid
),
problems AS (
    SELECT count(*) AS n FROM stats WHERE value > 0
    AND (name LIKE '%overrun%' OR name LIKE '%lost%' OR name LIKE '%discard%' OR name LIKE '%dropped%')
)
SELECT e.name, count(s.ts) AS matched, count(DISTINCT s.upid) AS lifetimes,
       min(s.upid) AS upid, max(abs(s.ts - e.at_ns))/1000000.0 AS max_clock_difference_ms,
       (SELECT n FROM problems) AS trace_loss_indicators
FROM expected e
LEFT JOIN seen s ON s.name=e.name AND s.tid=e.tid AND abs(s.ts-e.at_ns)<=20000000
AND EXISTS (
    SELECT 1 FROM brackets b WHERE b.upid=s.upid AND b.started <= s.ts AND s.ts <= b.ended
)
GROUP BY e.name ORDER BY e.name;
"""


if __name__ == "__main__":
    print(query(*marks(Path(sys.argv[1]), sys.argv[2])))

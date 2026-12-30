"""Offline, read-only verifier for the FULL 1914 local timing export (Python 3.10+)."""
import argparse
from datetime import datetime
import hashlib
import json
import re
import struct
import sys
import zlib

LIMIT = 16 * 1024**2
ENTRY = 8 * 1024**2
T = "device/local-timing.json"
M = "manifest.json"
S = "SHA256SUMS.txt"
A = "ANALYSIS.md"
SOURCE = "ff909b6b566ad153ab8ad2976f7d7cf12d94e500"
REQUIRED = {T, M, S, A, "build.json", "language/registry.json", "device.json",
            "timeline.jsonl", "reliability/sessions.json", "reliability/journal-coverage.json",
            "reliability/crash-capsules.json", "reliability/recovery.json", "nae/snapshot.json",
            "nae/stop-evidence.json", "benchmark/registry.json", "device/resources.json"}
ALLOWED = REQUIRED | {"reliability/process-exits.json", "reliability/legacy-journal.txt",
                      "benchmark/experimental-local-quality.json",
                      "benchmark/experimental-local-functional-scale.json", "device/readiness.json",
                      "memory/summary.json", "dns/summary.json", "allowlist/summary.json",
                      "ui/navigation.json"}
UNKNOWN = dict(authorship="UNKNOWN", physical_independence="UNKNOWN", absolute_accuracy="UNKNOWN",
               external_reference="NOT_MEASURED", current_freshness="UNKNOWN",
               per_event_capture_binding="NOT_EXPORTED", independent_sample_count=None)


class Invalid(Exception):
    pass


def require(ok, code):
    if not ok:
        raise Invalid(code)


def sha(data):
    return hashlib.sha256(data).hexdigest()


# Strict subset produced by ZipOutputStream. No extraction, multipart, encryption,
# ZIP64, comments, unindexed bytes, alternate paths or unbounded inflate.
def members(data):
    require(22 <= len(data) <= LIMIT, "SIZE")
    sig, disk, start, here, n, size, index, comment = struct.unpack("<4s4H2IH", data[-22:])
    require(sig == b"PK\x05\x06" and disk == start == comment == 0 and 0 < n == here <= 32
            and index + size == len(data)-22, "DIRECTORY")
    pos = index
    offset = total = 0
    files = {}
    for _ in range(n):
        (mark, _, _, flags, method, _, _, crc, compressed, length, names, extras, notes,
         volume, _, attrs, local) = struct.unpack_from("<4s6H3I5H2I", data, pos)
        require(mark == b"PK\x01\x02" and volume == notes == 0 and local == offset
                and 1 <= names <= 120 and extras == 0 and method in (0, 8)
                and flags & ~0x808 == 0 and (attrs >> 28) in (0, 8), "ENTRY")
        name = data[pos+46:pos+46+names]
        path = name.decode("ascii")
        require(path in ALLOWED and path not in files, "NAME")
        pos += 46 + names + extras
        total += length
        require(total <= LIMIT and length <= ENTRY and
                (path not in (T, M, S, A, "build.json") or length <= 262144), "BUDGET")
        mark, _, lf, lm, _, _, lc, ls, ll, ln, le = struct.unpack_from("<4s5H3I2H", data, local)
        require(mark == b"PK\x03\x04" and (lf, lm, ln) == (flags, method, names)
                and le == 0 and data[local+30:local+30+ln] == name, "LOCAL_HEADER")
        begin = local + 30 + ln + le
        offset = begin + compressed
        require(offset <= index, "OVERLAP")
        if flags & 8:
            require((lc, ls, ll) == (0, 0, 0)
                    and struct.unpack_from("<4s3I", data, offset) ==
                    (b"PK\x07\x08", crc, compressed, length), "DESCRIPTOR")
            offset += 16
        else:
            require((lc, ls, ll) == (crc, compressed, length), "HEADER_SIZE")
        block = data[begin:begin+compressed]
        if method == 8:
            stream = zlib.decompressobj(-15)
            block = stream.decompress(block, length + 1)
            require(stream.eof and not stream.unused_data and not stream.unconsumed_tail, "DEFLATE")
        require(len(block) == length and zlib.crc32(block) == crc, "CRC")
        files[path] = block
    require(pos == len(data)-22 and offset == index and REQUIRED <= files.keys(), "LAYOUT")
    return files


def unique(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, "DUPLICATE_KEY")
        result[key] = value
    return result


def reject_number(_):
    raise Invalid("NUMBER")


def parse(data):
    obj = json.loads(data.decode("utf-8"), object_pairs_hook=unique,
                     parse_constant=reject_number, parse_float=reject_number)
    require(type(obj) is dict, "OBJECT")
    return obj


def integer(x, low=0, high=2**63-1):
    require(type(x) is int and low <= x <= high, "INTEGER")
    return x


def identifier(x):
    require(type(x) is str and re.fullmatch(
        r"[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}", x), "UUID")
    return x


def inventory(files):
    sums = {}
    for line in files[S].decode("ascii").splitlines():
        match = re.fullmatch(r"([a-f0-9]{64})  ([a-zA-Z0-9._/-]+)", line)
        require(match and match[2] not in sums, "SUMS")
        sums[match[2]] = match[1]
    require(sums == {k: sha(v) for k, v in files.items() if k != S}, "CHECKSUM")
    manifest = parse(files[M])
    seen = set()
    require(type(manifest["files"]) is list, "FILES")
    for row in manifest["files"]:
        path = row["path"]
        require(path in files and path not in seen and path not in (M, S)
                and integer(row["sizeBytes"]) == len(files[path])
                and row["sha256"] == sums[path], "FILE_BINDING")
        seen.add(path)
    require(seen == files.keys()-{M, S}, "COVERAGE")
    return manifest


def provenance(files, manifest, row):
    require(manifest["mode"] == "FULL" and integer(manifest["schemaVersion"]) == 3
            and manifest["capture"] == "READ_ONLY_BOUNDED_WINDOW"
            and manifest.get("scopedRunId") is None and manifest.get("baseReportId") is None
            and manifest.get("baseMatch") is None and integer(manifest.get("matchingEventsOmitted", 0)) == 0
            and integer(manifest.get("matchingCrashesOmitted", 0)) == 0, "MODE")
    build = parse(files["build.json"])
    require(build == manifest["build"] and integer(build["versionCode"]) == 1914
            and build["versionName"] == "R11.1914 • N.A.E. 11" and build["commit"] == SOURCE, "BUILD")
    stamp = manifest["capturedAtUtc"]
    require(re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:]{8}\.[0-9]{3}Z", stamp), "STAMP")
    datetime.strptime(stamp, "%Y-%m-%dT%H:%M:%S.%fZ")
    report = identifier(manifest["reportId"])
    source = manifest["sources"]["localTiming"]
    require(source["path"] == T and source["capturedAtUtc"] == stamp
            and source["reason"] == "LOCAL_CALLBACK_TIMING_ONLY"
            and source["status"] == ("PARTIAL" if row["status"] == "MEASURED" else "UNAVAILABLE"),
            "SOURCE")
    meta = manifest["localTiming"]
    require(set(meta) <= {"path", "summary", "captureId", "freshness", "status"}
            and meta["path"] == T and all(meta.get(k) == row.get(k)
            for k in ("status", "summary", "captureId", "freshness")), "METADATA")
    require(integer(row["schema"]) == 1 and row["source"] == "MAIN_LOOPER_CALLBACK"
            and row["clocks"] == ["elapsedRealtimeNanos", "nanoTime"]
            and row["absoluteAccuracyEstablished"] is False and row["independenceEstablished"] is False
            and integer(row["expectedEvents"]) == 9 and integer(row["ttlMs"]) == 300000, "PROFILE")
    require(set(row) <= {"schema", "source", "clocks", "status", "summary", "reason",
                         "captureId", "captureBuild", "freshness", "oldestAgeMs", "ttlMs",
                         "expectedEvents", "events", "absoluteAccuracyEstablished",
                         "independenceEstablished"}, "FIELDS")
    return f"# NetEvolve diagnostics\n\nReport {report} · {stamp} · Build 1914\n\n"


def measurements(row):
    events = row["events"]
    state = row["freshness"]
    require(type(events) is list and state in ("FRESH", "STALE", "UNKNOWN"), "STATE")
    if row["status"] != "MEASURED":
        allowed = {"ABSENT": ("NOT_RECORDED",), "INCOMPLETE": ("TIME_BUDGET", "MISSING_CALLBACK",
                   "SAVE_FAILED"), "INCONSISTENT": ("HEADER", "BINDING", "BRACKET", "CLOCK_REVERSED",
                   "ORDER", "DIVERGENCE", "UNREADABLE", "FOREIGN_CAPTURE")}
        require(row["reason"] in allowed.get(row["status"], ()) and not events and state == "UNKNOWN"
                and all(row.get(k) is None for k in ("oldestAgeMs", "captureId", "captureBuild")),
                "NO_MEASUREMENT")
        return None, (), dict(events=0, intervals=0)
    capture = identifier(row["captureId"])
    require(len(events) == 9 and integer(row["captureBuild"]) == 1914, "CAPTURE")
    ages, widths, samples = [], [], []
    for i, event in enumerate(events):
        require(integer(event["index"]) == i and set(event) <= {"index", "bracketNs", "ageNs",
                "elapsedDeltaNs", "nanoDeltaNs", "differenceNs"}, "SEQUENCE")
        width = integer(event["bracketNs"], 0, 5_000_000)
        widths.append(width)
        if state == "UNKNOWN":
            require(event.get("ageNs") is None, "UNKNOWN_AGE")
        else:
            ages.append(integer(event["ageNs"], (width+1)//2))
        if i == 0:
            require(all(event.get(k) is None for k in ("elapsedDeltaNs", "nanoDeltaNs",
                                                       "differenceNs")), "FIRST")
            continue
        e = integer(event["elapsedDeltaNs"], 1, 2_000_000_000)
        n = integer(event["nanoDeltaNs"], 1, 2_000_000_000)
        d = integer(event["differenceNs"], -10_000_000, 10_000_000)
        require(e >= (widths[i-1]+1)//2 + width//2, "BRACKET_OVERLAP")
        require(e-n == d and abs(d) <= 5_000_000+(widths[i-1]+width)//2, "DIFFERENCE")
        require(not ages or ages[i-1]-ages[i] == e, "AGE_CHAIN")
        samples.append((e, n, d))
    elapsed = [s[0] for s in samples]
    require(sum(elapsed)+widths[0]//2+(widths[-1]+1)//2 <= 2_000_000_000, "DURATION")
    if ages:
        require(row["reason"] == "COMPLETE" and integer(row["oldestAgeMs"]) == ages[0]//10**6
                and state == ("FRESH" if ages[0] <= 300_000_000_000 else "STALE"), "FRESHNESS")
    else:
        require(row["reason"] == "PROCESS_CHANGED" and row.get("oldestAgeMs") is None, "PROCESS")
    stats = dict(events=9, intervals=8, min_ns=min(elapsed), max_ns=max(elapsed),
                 total_ns=sum(elapsed), max_abs_difference_ns=max(abs(x[2]) for x in samples),
                 max_bracket_ns=max(widths), oldest_age_ms=row.get("oldestAgeMs"))
    return capture, (tuple(widths), tuple(samples)), stats


def summaries(row, stats):
    if row["status"] == "MEASURED":
        longest, diff, width = stats["max_ns"]//1000, stats["max_abs_difference_ns"], stats["max_bracket_ns"]
        age = stats["oldest_age_ms"]
        ages = {
            "FRESH": (f"Возраст первого события на момент проверки: {age} мс.",
                      f"First event age at review: {age} ms."),
            "STALE": (f"Запись устарела. Возраст первого события: {age} мс.",
                      f"Stale recording. First event age: {age} ms."),
            "UNKNOWN": ("После перезапуска возраст неизвестен.", "Age unknown after restart."),
        }[row["freshness"]]
        ru = (f"Измерено событий: 9. Самый длинный интервал: {longest} мкс. "
              f"Наибольшее расхождение: {diff} нс. Окно чтения до {width} нс.\n{ages[0]}")
        en = (f"Events measured: 9. Longest interval: {longest} µs. "
              f"Maximum difference: {diff} ns. Read window up to {width} ns.\n{ages[1]}")
    else:
        ru, en = {
            "ABSENT": ("Записей пока нет. Нажмите «Измерить» для проверки без сети.",
                       "No recording yet. Tap Measure to check offline."),
            "INCOMPLETE": ("Запись неполная или не сохранена. Повторите измерение.",
                           "Incomplete or unsaved recording. Please try again."),
            "INCONSISTENT": ("Данные не согласуются. Повторите измерение.",
                             "Inconsistent data. Please try again."),
        }[row["status"]]
    return (f"Локальные события · {ru}\nЧасы могут иметь общий источник. Абсолютная точность не проверена.",
            f"Local events · {en}\nClocks may share a source. Absolute accuracy is unverified.")


def audit(data, pin=None):
    require(pin is None or sha(data) == pin, "EXTERNAL_DIGEST")
    files = members(data)
    manifest = inventory(files)
    row = parse(files[T])
    header = provenance(files, manifest, row)
    capture, identity, stats = measurements(row)
    require(row["summary"] in summaries(row, stats), "SUMMARY")
    analysis = files[A].decode("utf-8")
    require(analysis.startswith(header+row["summary"]+"\n") and
            analysis.count("Локальные события · ")+analysis.count("Local events · ") == 1, "ANALYSIS")
    return capture, identity, manifest["reportId"], sha(files[M]), dict(integrity="CONSISTENT", external_digest="MATCH" if pin else "NOT_PROVIDED",
        declared_source="MATCHES_1914", status=row["status"], reason=row["reason"],
        freshness_at_capture=row["freshness"], checksum_entries=len(files)-1,
        manifest_entries=len(files)-2, **stats)


def review(inputs, pin=None):
    seen, frozen, reports = {}, {}, []
    for data in inputs:
        capture, identity, report_id, payload, report = audit(data, pin)
        require(report_id not in frozen or frozen[report_id] == payload, "REPORT_CONFLICT")
        frozen[report_id] = payload
        if capture is not None:
            require(capture not in seen or seen[capture] == identity, "CAPTURE_CONFLICT")
            report["repeat"] = capture in seen
            report["matching_previous_series"] = identity in seen.values()
            seen[capture] = identity
        reports.append(report)
    return dict(**UNKNOWN, reports=reports, distinct_capture_ids=len(seen))


def read(path):
    if path == "-":
        return sys.stdin.buffer.read(LIMIT+1)
    with open(path, "rb") as stream:
        return stream.read(LIMIT+1)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", nargs="+", help="one to eight local ZIPs, or - for stdin")
    parser.add_argument("--expect-sha256", help="separately supplied digest for one ZIP")
    args = parser.parse_args()
    try:
        require(len(args.archives) <= 8 and args.archives.count("-") <= 1
                and (args.expect_sha256 is None or len(args.archives) == 1), "INPUT_COUNT")
        result = review((read(path) for path in args.archives), args.expect_sha256)
        code = 0 if all(x["freshness_at_capture"] == "FRESH" for x in result["reports"]) else 1
    except (Invalid, OSError, ValueError, KeyError, TypeError, AttributeError, IndexError,
            RecursionError, OverflowError, struct.error, zlib.error) as exc:
        # Never print supplied paths, archive content or identifiers, even on a parse error.
        result = dict(**UNKNOWN, error=str(exc) if isinstance(exc, Invalid) else "INVALID_INPUT")
        code = 2
    print(json.dumps(result, sort_keys=True))
    return code


if __name__ == "__main__":
    sys.exit(main())

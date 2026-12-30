"""Anonymous, self-contained format fixtures. No device data."""
import audit_local_timing as audit
import hashlib
import io
import json
from pathlib import Path
import subprocess
import sys
import unittest
import warnings
import zipfile

SCRIPT = Path(__file__).with_name("audit_local_timing.py")
LOCAL = "device/local-timing.json"
CAPTURE = "00000000-0000-4000-8000-000000000001"
REPORT = "00000000-0000-4000-8000-000000000002"
STAMP = "2026-01-01T00:00:00.000Z"
BUILD = dict(versionCode=1914, versionName="R11.1914 • N.A.E. 11",
             commit="ff909b6b566ad153ab8ad2976f7d7cf12d94e500")


def dump(obj):
    return json.dumps(obj, ensure_ascii=False).encode()


def digest(data):
    return hashlib.sha256(data).hexdigest()


def timing(age=1_000_000_000, step=40_000_000):
    rows = []
    for i in range(9):
        row = dict(index=i, bracketNs=20)
        if age is not None:
            row["ageNs"] = age - step*i
        if i:
            row.update(elapsedDeltaNs=step, nanoDeltaNs=step-3, differenceNs=3)
        rows.append(row)
    if age is None:
        state, text = "UNKNOWN", "Age unknown after restart."
    elif age > 300_000_000_000:
        state, text = "STALE", f"Stale recording. First event age: {age//10**6} ms."
    else:
        state, text = "FRESH", f"First event age at review: {age//10**6} ms."
    summary = (f"Local events · Events measured: 9. Longest interval: {step//1000} µs. "
               f"Maximum difference: 3 ns. Read window up to 20 ns.\n{text}\n"
               "Clocks may share a source. Absolute accuracy is unverified.")
    return dict(schema=1, source="MAIN_LOOPER_CALLBACK", clocks=["elapsedRealtimeNanos", "nanoTime"],
                status="MEASURED", reason="PROCESS_CHANGED" if age is None else "COMPLETE",
                freshness=state, captureId=CAPTURE, captureBuild=1914, events=rows,
                independenceEstablished=False, absoluteAccuracyEstablished=False,
                ttlMs=300000, expectedEvents=9, oldestAgeMs=None if age is None else age//10**6,
                summary=summary)


def pack(files, duplicate=False, method=zipfile.ZIP_DEFLATED):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", method) as archive:
        for path, data in files.items():
            archive.writestr(path, data)
        if duplicate:
            with warnings.catch_warnings():
                warnings.simplefilter("ignore", UserWarning)
                archive.writestr(LOCAL, files[LOCAL])
    return buf.getvalue()


def fixture(row=None, extra=None, edit=None, raw=None, report=REPORT):
    row = timing() if row is None else row
    paths = ("language/registry.json device.json timeline.jsonl reliability/sessions.json "
             "reliability/journal-coverage.json reliability/crash-capsules.json "
             "reliability/recovery.json nae/snapshot.json nae/stop-evidence.json "
             "benchmark/registry.json device/resources.json").split()
    files = dict.fromkeys(paths, b"{}")
    files["build.json"] = dump(BUILD)
    files[LOCAL] = raw or dump(row)
    files["ANALYSIS.md"] = (f"# NetEvolve diagnostics\n\nReport {report} · {STAMP} · Build 1914\n\n"
                            + row["summary"] + "\n\nAudit fixture.\n").encode()
    files.update(extra or {})
    meta = {k: row.get(k) for k in ("summary", "captureId", "freshness", "status")}
    source = dict(reason="LOCAL_CALLBACK_TIMING_ONLY", path=LOCAL, capturedAtUtc=STAMP,
                  status="PARTIAL" if row["status"] == "MEASURED" else "UNAVAILABLE")
    manifest = dict(schemaVersion=3, mode="FULL", reportId=report, capturedAtUtc=STAMP,
                    build=BUILD.copy(), capture="READ_ONLY_BOUNDED_WINDOW",
                    sources={"localTiming": source}, localTiming=dict(meta, path=LOCAL),
                    files=[dict(path=k, sha256=digest(v), sizeBytes=len(v)) for k, v in files.items()])
    if edit:
        edit(manifest)
    files["manifest.json"] = dump(manifest)
    files["SHA256SUMS.txt"] = "".join(f"{digest(v)}  {k}\n" for k, v in files.items()).encode()
    return files


def cli(data, *args):
    p = subprocess.run([sys.executable, "-B", str(SCRIPT), *args, "-"],
                       input=data, capture_output=True, timeout=8)
    if p.stderr:
        raise AssertionError(p.stderr[:300])
    return p.returncode, json.loads(p.stdout)


class TimingAudit(unittest.TestCase):
    def test_cli_valid(self):
        data = pack(fixture())
        rc, out = cli(data, "--expect-sha256", digest(data))
        self.assertEqual(rc, 0)
        self.assertEqual(out["reports"][0]["intervals"], 8)
        self.assertEqual(out["absolute_accuracy"], "UNKNOWN")
        self.assertNotIn(CAPTURE, json.dumps(out))

    def test_coherent_rehash_does_not_hide_bad_age(self):
        row = timing()
        row["events"][4]["ageNs"] += 1
        rc, out = cli(pack(fixture(row)))
        self.assertEqual((rc, out["error"]), (2, "AGE_CHAIN"))

    def rejected(self, files, code=None):
        with self.assertRaises(audit.Invalid) as failed:
            audit.review([pack(files)])
        if code:
            self.assertEqual(str(failed.exception), code)

    def test_digest_corruption_and_duplicate_lines(self):
        files = fixture()
        files["device.json"] = b"changed"
        self.rejected(files, "CHECKSUM")
        files = fixture()
        files[audit.S] += files[audit.S].splitlines(keepends=True)[0]
        self.rejected(files, "SUMS")
        files = fixture()
        files[audit.S] = files[audit.S].split(b"\n", 1)[1]
        self.rejected(files, "CHECKSUM")

    def test_manifest_without_full_coverage_or_with_duplicate(self):
        for mutate in (lambda m: m["files"].pop(),
                       lambda m: m["files"].append(m["files"][0]),
                       lambda m: m["files"][0].update(sizeBytes=1),
                       lambda m: m["files"][0].update(sha256="0"*64)):
            self.rejected(fixture(edit=mutate))

    def test_layout_and_extras(self):
        for name in ("unlisted.json", "DEVICE/local-timing.json", "../extra", "/abs"):
            self.rejected(fixture(extra={name: b"x"}), "NAME")
        data = pack(fixture())
        for bad in (pack(fixture(), duplicate=True), data+b"tail", data[:-1],
                    b"prefix"+data, data.replace(b"device.json", b"dEvice.json", 1)):
            with self.assertRaises(audit.Invalid):
                audit.review([bad])

    def test_stored_crc_and_inflate_budget(self):
        raw = pack(fixture(), method=zipfile.ZIP_STORED)
        self.assertEqual(audit.review([raw])["distinct_capture_ids"], 1)
        with self.assertRaisesRegex(audit.Invalid, "CRC"):
            audit.review([raw.replace(b"Audit fixture", b"other fixture", 1)])
        self.rejected(fixture(extra={"memory/summary.json": b"x"*(audit.ENTRY+1)}), "BUDGET")
        with self.assertRaisesRegex(audit.Invalid, "SIZE"):
            audit.review([b"x"*(audit.LIMIT+1)])

    def test_json_duplicate_keys_and_boolean(self):
        self.rejected(fixture(raw=b'{"schema":1,'+dump(timing())[1:]), "DUPLICATE_KEY")
        row = timing()
        row["events"][1]["index"] = True
        self.rejected(fixture(row), "INTEGER")
        self.rejected(fixture(raw=dump(timing()).replace(b'"schema": 1', b'"schema": NaN')), "NUMBER")

    def test_reject_wrong_build_source_scope_or_id(self):
        for mutate in (lambda m: m.update(mode="RUN"), lambda m: m.update(mode="DIFFERENTIAL"),
                       lambda m: m.update(schemaVersion=4),
                       lambda m: m["build"].update(commit="0"*40),
                       lambda m: m["localTiming"].update(captureId=REPORT),
                       lambda m: m["sources"]["localTiming"].update(reason="OTHER"),
                       lambda m: m["sources"]["localTiming"].update(path="device.json"),
                       lambda m: m["sources"]["localTiming"].update(capturedAtUtc="other")):
            self.rejected(fixture(edit=mutate))
        for bad in (dict(source="WALL_CLOCK"), dict(clocks=["nanoTime"]*2),
                    dict(captureBuild=1913), dict(independenceEstablished=True),
                    dict(absoluteAccuracyEstablished=True), dict(captureId="bad-id"),
                    dict(schema=2), dict(ttlMs=1), dict(extra=True)):
            self.rejected(fixture({**timing(), **bad}))

    def test_brackets_differences_first_and_order(self):
        for index, changes in ((0, dict(nanoDeltaNs=0)), (1, dict(index=2)),
                               (2, dict(bracketNs=5000001)), (3, dict(differenceNs=4)),
                               (4, dict(nanoDeltaNs=30000000, differenceNs=10000000)),
                               (6, dict(elapsedDeltaNs=0)), (7, dict(ageNs=-1))):
            row = timing()
            row["events"][index].update(changes)
            self.rejected(fixture(row))
        self.rejected(fixture(timing(step=10)), "BRACKET_OVERLAP")
        self.rejected(fixture(timing(age=4_000_000_000, step=250_000_000)), "DURATION")
        row = timing()
        row["events"].pop()
        self.rejected(fixture(row), "CAPTURE")

    def test_recomputed_text_not_just_matching_copies(self):
        row = timing()
        row["summary"] = row["summary"].replace("3 ns", "1 ns")
        self.rejected(fixture(row), "SUMMARY")
        self.rejected(fixture(edit=lambda m: m["localTiming"].update(summary="other")), "METADATA")
        self.rejected(fixture(extra={"ANALYSIS.md": b"other"}), "ANALYSIS")

    def test_expiry_at_nanosecond_resolution_and_unknown(self):
        for age, code, state in ((300_000_000_000, 0, "FRESH"), (300_000_000_001, 1, "STALE"),
                                 (None, 1, "UNKNOWN")):
            rc, out = cli(pack(fixture(timing(age))))
            self.assertEqual(rc, code)
            self.assertEqual(out["reports"][0]["freshness_at_capture"], state)
            self.assertEqual(out["current_freshness"], "UNKNOWN")
        self.rejected(fixture({**timing(), "freshness": "STALE"}), "FRESHNESS")
        row = timing(None)
        row["events"][3]["ageNs"] = 1
        self.rejected(fixture(row), "UNKNOWN_AGE")

    def test_explicit_absence_does_not_score(self):
        row = timing(None)
        row.update(status="ABSENT", reason="NOT_RECORDED", events=[], captureId=None, captureBuild=None,
                   summary="Local events · No recording yet. Tap Measure to check offline.\n"
                   "Clocks may share a source. Absolute accuracy is unverified.")
        rc, out = cli(pack(fixture(row)))
        self.assertEqual((rc, out["distinct_capture_ids"]), (1, 0))
        self.rejected(fixture({**row, "captureId": CAPTURE}), "NO_MEASUREMENT")

    def test_same_capture_later_freeze_and_conflicts(self):
        other = "00000000-0000-4000-8000-000000000003"
        a = pack(fixture())
        b = pack(fixture(timing(None), report=other))
        out = audit.review([a, a, b])
        self.assertEqual([x["repeat"] for x in out["reports"]], [False, True, True])
        self.assertEqual(out["distinct_capture_ids"], 1)
        with self.assertRaisesRegex(audit.Invalid, "CAPTURE_CONFLICT"):
            audit.review([a, pack(fixture(timing(step=41_000_000), report=other))])
        with self.assertRaisesRegex(audit.Invalid, "REPORT_CONFLICT"):
            audit.review([a, pack(fixture(timing(None)))])
        row = {**timing(), "captureId": other}
        out = audit.review([a, pack(fixture(row, report=other))])
        self.assertTrue(out["reports"][1]["matching_previous_series"])
        self.assertIsNone(out["independent_sample_count"])

    def test_common_clock_scale_is_unidentifiable(self):
        # The observation is identical under both hypotheses. Neither is an observation
        # from a physical reference, and neither hypothetical scale is supplied to audit.
        reported = 40_000_000
        self.assertEqual(reported, 32_000_000 * 5 // 4)
        data = pack(fixture(timing(step=reported)))
        code, result = cli(data)
        self.assertEqual(code, 0)
        for key in ("authorship", "physical_independence", "absolute_accuracy"):
            self.assertEqual(result[key], "UNKNOWN")
        self.assertEqual(result["external_reference"], "NOT_MEASURED")

    def test_internally_consistent_replacement_requires_external_pin(self):
        original = pack(fixture())
        other = pack(fixture(timing(step=41_000_000)))
        self.assertEqual(cli(other)[0], 0)
        rc, out = cli(other, "--expect-sha256", digest(original))
        self.assertEqual((rc, out["error"]), (2, "EXTERNAL_DIGEST"))

    def test_bad_input_has_no_paths_or_payload(self):
        for data in (b"private control", pack(fixture(raw=b"private control"))):
            code, out = cli(data)
            self.assertEqual(code, 2)
            self.assertNotIn("private", json.dumps(out))

    def test_streaming_zip_and_malformed_descriptor(self):
        class Pipe(io.BytesIO):
            def seek(self, *args):
                raise io.UnsupportedOperation
        buf = Pipe()
        with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
            for name, data in fixture().items():
                z.writestr(name, data)
        raw = buf.getvalue()
        self.assertEqual(cli(raw)[0], 0)
        self.assertEqual(cli(raw.replace(b"PK\x07\x08", b"XXXX", 1))[0], 2)

    def test_rejected_inconsistent_or_partial_record_is_not_a_zip_error(self):
        for status, reason, message in (
                ("INCONSISTENT", "UNREADABLE", "Inconsistent data. Please try again."),
                ("INCOMPLETE", "TIME_BUDGET", "Incomplete or unsaved recording. Please try again.")):
            row = timing(None)
            row.update(status=status, reason=reason, events=[], captureId=None, captureBuild=None,
                       summary=f"Local events · {message}\nClocks may share a source. Absolute accuracy is unverified.")
            rc, out = cli(pack(fixture(row)))
            self.assertEqual((rc, out["reports"][0]["status"]), (1, status))

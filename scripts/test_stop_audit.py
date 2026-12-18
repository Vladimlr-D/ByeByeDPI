import hashlib
import io
import json
import runpy
import unittest
import zipfile
from pathlib import Path

audit = runpy.run_path(str(Path(__file__).with_name("audit-research-archive.py")))["audit"]


def event(kind, seq, **data):
    return dict(kind=kind, seq=seq, elapsedMs=seq*10, segmentId="owner",
                details=dict(runId="run", **data))


def archive(events, tail=b"", exits=None, **metadata):
    session = dict(sessionId="secret", relatedRunId="run", ownerSegment="owner",
                   origin="RESEARCH", build=dict(versionCode=1896), schemaVersion=2,
                   closedAt="end", omittedEvents=0, byteLimitOmissions=0)
    session.update(metadata)
    files = {"manifest.json": b'{"reportId":"secret"}',
             "reliability/sessions.json": json.dumps([session]).encode(),
             "timeline.jsonl": b"".join(json.dumps(dict(sessionId="secret", event=e)).encode()
                                         + b"\n" for e in events) + tail}
    if exits is not None:
        files["reliability/process-exits.json"] = exits
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        for name, data in files.items():
            z.writestr(name, data)
        z.writestr("SHA256SUMS.txt", "".join(
            f"{hashlib.sha256(data).hexdigest()}  {name}\n" for name, data in files.items()))
    return buf


class Stops(unittest.TestCase):
    def test_unlinked(self):
        for first, last, count in [(None, None, 0), ("a", "b", 0), ("a", "a", 1)]:
            events = [event("PREFLIGHT", 1, attemptId=first, decision="LOCAL_SOCKS_REJECTED"),
                      event("TERMINAL", 2, attemptId=last, reason="LOCAL_CONTROL_FAILED",
                            planned=1, completed=1, probes=[], omittedProbeRecords=0)]
            self.assertEqual(count, audit(archive(events))["identifiedControlOnlyTerminal"])
            events[0].update(seq=3, elapsedMs=30)
            self.assertEqual(0, audit(archive(events[::-1]))["identifiedControlOnlyTerminal"])

    def test_control_cli(self):
        import subprocess
        import sys
        import tempfile
        for phase, path in [("VALIDATION", "DIRECT"), ("COMPARISON", "WORKER")]:
            sample = dict(pathStage="DESTINATION_HTTP", elapsedMs=4003, deadlineMs=4000,
                          statusCode=None, receivedBytes=0, reason="PROBE_DEADLINE",
                          timing=dict(primaryDeadline=dict(requestedDelayMs=4000, nanoElapsedMs=4001)))
            control = dict(initial=sample, boundary="AFTER", path=path, phase=phase)
            if path == "DIRECT":
                control["retry"] = dict(sample, deadlineMs=491, elapsedMs=492,
                                        timing=dict(primaryDeadline=dict(requestedDelayMs=491, nanoElapsedMs=491)))
            cp = event("CHECKPOINT", 2, decision="INFRASTRUCTURE", stage="CAUGHT_EXCEPTION",
                       standardControl=control, checkpointSaved=True, completed=4118)
            with tempfile.NamedTemporaryFile() as f:
                f.write(archive([cp, event("ATTEMPT", 1, attemptId="secret", phase=phase)],
                                omittedEvents=75).getvalue())
                f.flush()
                cmd = [sys.executable, str(Path(__file__).with_name("audit-research-archive.py")),
                       f.name, "--stop"]
                text = subprocess.check_output(cmd+["text"], text=True)
                raw = subprocess.check_output(cmd+["json"], text=True)
                self.assertNotIn("secret", raw+text)
                report = json.loads(raw)
                obs = report["observation"]
                self.assertEqual([phase, path, "AFTER"], [obs["phase"], obs["path"], obs["boundary"]])
                self.assertIsNone(report["attempt"])
                self.assertEqual(4118, report["completed"])
                self.assertEqual("CONTROL_DEADLINE", report["confirmedDecisionCause"])
                self.assertEqual("UNKNOWN", report["rootCause"])
                self.assertEqual(path == "DIRECT", "retry" in obs)
                self.assertEqual("PRIMARY_WITHIN_10_MS", obs["initial"]["timer"])
                self.assertEqual("NO_STATUS_ZERO_BYTES", obs["initial"]["response"])
                for key in ("timer", "response", "stage"):
                    self.assertIn(obs["initial"][key], text)

    def test_neighbours_and_template(self):
        local = dict(matched=False, requestShape="TARGET_MISMATCH", endpointRxBytes=43,
                     builtinTemplate="BUILTIN_HTTP_MATCH", mismatchWitness="ABSENT", writtenStartLine="EXACT")
        old = event("PREFLIGHT", 1, attemptId="old", localControl=local)
        cp = event("CHECKPOINT", 2, decision="INFRASTRUCTURE", reason="LOCAL_CONTROL_FAILED",
                   stage="CAUGHT_EXCEPTION")
        foreign = dict(cp, seq=3, segmentId="other", elapsedMs=35)
        def read():
            return audit(archive([old, cp, foreign]), stop_only=True)["observation"]
        self.assertEqual("LOCAL_CONTROL_FAILED", read()["boundary"])
        self.assertNotIn("template", read())
        cp["details"]["localControl"] = local
        self.assertEqual("BUILTIN_HTTP_MATCH", read()["template"])
        local.pop("builtinTemplate")
        self.assertEqual("UNKNOWN", read()["template"])
        cp["details"]["runId"] = "other"
        self.assertEqual("UNKNOWN", read()["boundary"])

    def test_legacy_and_late(self):
        probe = dict(transportDetail="PROBE_EXECUTION_DEADLINE_OVERRUN", executionTiming=dict(
            primaryDeadline=dict(requestedDelayMs=4000, nanoElapsedMs=5175),
            backupDeadline=dict(requestedDelayMs=4100, nanoElapsedMs=5175)))
        rows = [event("TERMINAL", 1, probes=[probe])]
        result = audit(archive(rows, tail=b"{", closedAt=None, schemaVersion=None), stop_only=True)
        self.assertEqual(1, result["coverage"]["malformed"])
        self.assertIn("CORRELATED_PROCESS_EXIT", result["missing"])
        self.assertEqual("UNKNOWN", result["observation"]["boundary"])
        self.assertEqual("BOTH_LATE", result["contextOnly"][0]["timer"])
        self.assertEqual("UNKNOWN", result["contextOnly"][0]["response"])
        self.assertIsNone(result["journalSchema"])

    def test_order_and_missing_data(self):
        cp = event("CHECKPOINT", 2, decision="INFRASTRUCTURE", stage="CAUGHT_EXCEPTION",
                   standardControl=dict(path="DIRECT", boundary="AFTER", initial=dict(receivedBytes=0)))
        self.assertEqual("UNKNOWN", audit(archive([cp]), stop_only=True)["observation"]["initial"]["response"])
        for previous in [event("ATTEMPT", 2), dict(event("ATTEMPT", 1), elapsedMs=99), cp]:
            report = audit(archive([previous, cp]), stop_only=True)
            self.assertIn("MONOTONIC_SEQUENCE", report["missing"])
            self.assertIsNone(report["checkpointSeq"])

    def test_unrelated_exit_and_partial_probe(self):
        p = dict(transportDetail="PROBE_DEADLINE", responseCode=None,
                 executionTiming=dict(primaryDeadline=dict(requestedDelayMs=4000, nanoElapsedMs=4007)))
        rows = [event("BATCH", 1, probes=[p])]
        for payload, expected in [(b"{", "UNREADABLE"), (None, "NOT_INCLUDED"),
                                  (b'{"status":"ANDROID_HISTORY","records":[{"pid":1}]}', "UNLINKED_HISTORY")]:
            result = audit(archive(rows, closedAt=None, ownerPid=1, exits=payload), stop_only=True)
            self.assertEqual(expected, result["processExitContext"])
            self.assertEqual("UNKNOWN", result["rootCause"])
            self.assertEqual("PRIMARY_WITHIN_10_MS", result["contextOnly"][0]["timer"])
            self.assertEqual("NO_STATUS_BYTES_UNKNOWN", result["contextOnly"][0]["response"])

    def test_reused_attempt_and_correlation(self):
        rows = [event("PREFLIGHT", 1, attemptId="same", decision="LOCAL_SOCKS_REJECTED",
                      localControl=dict(matched=False, writtenStartLine="EXACT", receivedStartLine="METHOD_ONLY")),
                event("ATTEMPT", 2, attemptId="same"),
                event("TERMINAL", 3, attemptId="same", reason="LOCAL_CONTROL_FAILED",
                      planned=1, completed=1, probes=[], omittedProbeRecords=0),
                event("CHECKPOINT", 4, decision="TIME")]
        result = audit(archive(rows))
        self.assertEqual(0, result["identifiedControlOnlyTerminal"])
        report = result["stopAnalysis"]
        self.assertEqual("METHOD_ONLY", report["sequence"][0]["local"]["received"])
        self.assertEqual("TIME", report["outcome"])
        self.assertNotIn("received", report["observation"])

    def test_batch_summary_never_uses_unlinked_terminal(self):
        other = event("TERMINAL", 1, attemptId="other", phase="COMPARISON",
                      reason="SOCKS_BATCH", replyCodes={"1": 7})
        cp = event("CHECKPOINT", 2, decision="INFRASTRUCTURE", stage="CAUGHT_EXCEPTION",
                   reason="SOCKS_BATCH", faultStage="SOCKS_CONNECT", faultCompleted=19,
                   faultPlanned=19, faultInvalid=19, stageCounts={"SOCKS_CONNECT": 19}, replyCodes={})
        def read():
            return audit(archive([other, cp], nextSeq=3), stop_only=True)["observation"]
        self.assertEqual("UNKNOWN", read()["phase"])
        self.assertEqual(0, read()["protocolReplies"])
        self.assertEqual(19, read()["stageFailures"])
        cp["details"].update(phase="SCREENING", attemptId="exact",
                             batchTiming={"count": 19, "minOffsetMs": 0, "maxOffsetMs": 2})
        self.assertEqual("SCREENING", read()["phase"])
        self.assertEqual(2, read()["maxOffsetMs"])
        cp["details"].update(replyCodes=None, batchTiming={"count": 20})
        self.assertIsNone(read()["protocolReplies"])
        self.assertIsNone(read()["maxOffsetMs"])

import importlib.util
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("archive_audit", Path(__file__).with_name("audit-research-archive.py"))
AUDIT = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(AUDIT)


def timer(budget, elapsed, label="PROBE_DEADLINE"):
    return {"transportDetail": label, "executionTiming": {"primaryDeadline": {
        "requestedDelayMs": budget, "nanoElapsedMs": elapsed
    }}}


def event(*probes, kind="TERMINAL"):
    return {"kind": kind, "details": {"probes": probes}}


class DeadlineTimerEvidenceTest(unittest.TestCase):
    def test_separates_callback_times_by_requested_budget(self):
        report = AUDIT.deadline_timer_evidence([
            event(timer(3000, 3002), timer(3000, 3001), timer(5000, 768564)),
            event(timer(3000, 3002), kind="BATCH"),
        ])
        self.assertEqual(4, report["deadlineRows"])
        self.assertEqual(0, report["primaryCallbackMissingRows"])
        self.assertEqual([
            {"requestedDelayMs": 3000, "callbackRows": 3, "minMonotonicElapsedMs": 3001,
             "maxMonotonicElapsedMs": 3002, "maxElapsedMinusRequestedMs": 2},
            {"requestedDelayMs": 5000, "callbackRows": 1, "minMonotonicElapsedMs": 768564,
             "maxMonotonicElapsedMs": 768564, "maxElapsedMinusRequestedMs": 763564},
        ], report["primaryCallbackByBudget"])

    def test_absence_and_bad_values_do_not_become_zero(self):
        report = AUDIT.deadline_timer_evidence([event(
            {"transportDetail": "PROBE_DEADLINE"}, timer(3000, None), timer(3000, True),
            timer(0, 2), timer(3000, -1), timer("3000", 3001),
        )])
        self.assertEqual(6, report["deadlineRows"])
        self.assertEqual(2, report["primaryCallbackMissingRows"])
        self.assertEqual(4, report["primaryCallbackInvalidRows"])
        self.assertEqual([], report["primaryCallbackByBudget"])

    def test_never_uses_another_event_kind_or_error_type(self):
        report = AUDIT.deadline_timer_evidence([
            event(timer(3000, 9999), kind="PREFLIGHT"),
            event(timer(3000, 9999, "SOCKET_TIMEOUT")),
        ])
        self.assertEqual(0, report["deadlineRows"])
        self.assertEqual([], report["primaryCallbackByBudget"])


if __name__ == "__main__":
    unittest.main()

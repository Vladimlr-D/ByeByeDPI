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


def overrun(primary=11175, backup=11175, *, handled=11175,
            published=11184, delivered=11184, resumed=11185):
    return {"transportDetail": "PROBE_EXECUTION_DEADLINE_OVERRUN", "executionTiming": {
        "primaryDeadline": {"requestedDelayMs": 10000, "nanoElapsedMs": primary,
                            "callbackAtMs": primary, "scheduledAtMs": 0, "skippedAtEntry": False},
        "backupDeadline": {"requestedDelayMs": 10100, "nanoElapsedMs": backup,
                           "callbackAtMs": backup, "scheduledAtMs": 0, "skippedAtEntry": True},
        "deadlineFiredMs": primary, "deadlineHandledMs": handled,
        "resultPublishedMs": published, "deliveryStartedMs": delivered,
        "callerResumedMs": resumed,
    }}


class ExecutionOverrunEvidenceTest(unittest.TestCase):
    def test_both_late_is_not_late_delivery_or_a_normal_timeout(self):
        events = [event(overrun(), timer(3000, 3002))]
        self.assertEqual(1, AUDIT.deadline_timer_evidence(events)["deadlineRows"])
        report = AUDIT.execution_overrun_evidence(events)
        self.assertEqual(1, report["overrunRows"])
        self.assertEqual([{
            "eventKind": "TERMINAL",
            "cpuSuspendSinceRunStartMs": None,
            "primaryToBackupScheduleMs": 0,
            "primaryToBackupCallbackMs": 0,
            "primaryElapsedMinusNanoMs": 0,
            "backupElapsedMinusNanoMs": 0,
            "primaryCallbackPastRequestMs": 1175,
            "backupCallbackPastRequestMs": 1075,
            "callbackToHandlingMs": 0,
            "handlingToPublicationMs": 9,
            "publicationToDeliveryMs": 0,
            "deliveryToCallerMs": 1,
        }], report["timingRows"])

    def test_on_time_callbacks_and_delayed_caller_are_distinct(self):
        report = AUDIT.execution_overrun_evidence([event(overrun(
            primary=10000, backup=10100, handled=10000, published=10010,
            delivered=10012, resumed=11185), kind="BATCH")])
        row = report["timingRows"][0]
        self.assertEqual(0, row["primaryCallbackPastRequestMs"])
        self.assertEqual(0, row["backupCallbackPastRequestMs"])
        self.assertEqual(2, row["publicationToDeliveryMs"])
        self.assertEqual(1173, row["deliveryToCallerMs"])

    def test_missing_and_invalid_intervals_stay_unknown(self):
        report = AUDIT.execution_overrun_evidence([
            event(overrun(primary=True, backup=None, handled=50,
                          published=49, delivered=-1, resumed=200)),
            event(overrun(), kind="PREFLIGHT"),
        ])
        self.assertEqual(1, report["overrunRows"])
        row = report["timingRows"][0]
        self.assertEqual(0, row["primaryToBackupScheduleMs"])
        self.assertTrue(all(v is None for k, v in row.items()
                            if k not in ("eventKind", "primaryToBackupScheduleMs")))

    def test_clock_gaps_and_cpu_suspend_are_observations_not_inferences(self):
        item = overrun()
        d = item["executionTiming"]
        d["backupDeadline"]["callbackAtMs"] = 11203
        d["primaryDeadline"]["callbackAtMs"] = 11200
        d["primaryDeadline"]["scheduledAtMs"] = 2
        d["backupDeadline"]["scheduledAtMs"] = 4
        e = event(item)
        e["details"]["cpuSuspendSinceRunStartMs"] = 23
        row = AUDIT.execution_overrun_evidence([e])["timingRows"][0]
        self.assertEqual(23, row["primaryElapsedMinusNanoMs"])
        self.assertEqual(24, row["backupElapsedMinusNanoMs"])
        self.assertEqual(2, row["primaryToBackupScheduleMs"])
        self.assertEqual(3, row["primaryToBackupCallbackMs"])
        self.assertEqual(23, row["cpuSuspendSinceRunStartMs"])

    def test_backup_can_enter_first_and_rounding_can_make_a_negative_gap(self):
        item = overrun()
        d = item["executionTiming"]
        d["backupDeadline"]["callbackAtMs"] = 11174
        e = event(item)
        e["details"]["cpuSuspendSinceRunStartMs"] = False
        row = AUDIT.execution_overrun_evidence([e])["timingRows"][0]
        self.assertEqual(-1, row["primaryToBackupCallbackMs"])
        self.assertEqual(-1, row["backupElapsedMinusNanoMs"])
        self.assertIsNone(row["cpuSuspendSinceRunStartMs"])


if __name__ == "__main__":
    unittest.main()

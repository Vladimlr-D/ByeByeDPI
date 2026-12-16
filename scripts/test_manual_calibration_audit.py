import copy
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("audit", Path(__file__).with_name("audit-manual-calibration.py"))
a = importlib.util.module_from_spec(spec)
spec.loader.exec_module(a)


def fixture(calibration=False):
    resources = [{"url": url, "category": category} for url, category in (a.CALIBRATION if calibration else
                 [(f"https://r{i}.example/", "morphe-extra" if i >= 23 else "core") for i in range(29)])]
    profile = {"repeats": 3, "timeoutSeconds": 5}
    plan = {"manualCommands": ["candidate-A"], "resources": resources, "profile": profile, "improve": False}
    if calibration:
        plan.update(contentCalibrationRevision=1, context={"selectedListIds": ["youtube-content-calibration"]})
    probes = []
    for i, resource in enumerate(resources):
        for r in range(1, 4):
            ok = i == 0
            probes.append(dict(resource, success=ok, elapsedMs=200, statusCode=200 if ok else 404,
                               failure=None if ok else "HTTP_STATUS", pathStage="DESTINATION_HTTP",
                               plannedOrdinal=i*3+r, repeatOrdinal=r, deadlineMs=5000))
    return {"plan": plan, "measurements": [{"phase": "MANUAL", "generation": 1, "command": "candidate-A", "profile": profile,
                                            "expectedResources": resources, "scoringVersion": 5, "probes": probes}]}


class ManualAuditTest(unittest.TestCase):
    def test_87_probe_shape_counts_statuses_and_roles_without_score(self):
        result = a.summary(fixture())
        row = result["measurements"][0]
        self.assertEqual(row["raw"]["observed"], 87)
        self.assertEqual(row["raw"]["reportedSuccessful"], 3)
        self.assertEqual(row["raw"]["httpStatuses"], {"200": 3, "404": 84})
        self.assertEqual(row["roleCounts"]["optional"]["observed"], 18)
        self.assertTrue(row["exactTrialIdentity"])
        self.assertIsNone(result["functionalScore"])
        self.assertFalse(result["routeAttestation"])
        self.assertNotIn("candidate-A", str(result))
        self.assertNotIn("example/", str(result))

    def test_partial_and_legacy_identity_are_not_complete_proof(self):
        report = fixture()
        row = report["measurements"][0]
        row["probes"].pop()
        result = a.summary(report)["measurements"][0]
        self.assertFalse(result["coverageComplete"])
        self.assertFalse(result["exactTrialIdentity"])
        report = fixture()
        for p in report["measurements"][0]["probes"]:
            for k in ("plannedOrdinal", "repeatOrdinal", "deadlineMs"):
                del p[k]
        row = a.summary(report)["measurements"][0]
        self.assertTrue(row["coverageComplete"])
        self.assertFalse(row["exactTrialIdentity"])

    def test_duplicate_or_substituted_trials_are_rejected(self):
        report = fixture()
        probes = report["measurements"][0]["probes"]
        probes[-1] = copy.deepcopy(probes[0])
        with self.assertRaises(ValueError):
            a.summary(report)
        report = fixture()
        report["measurements"][0]["probes"][0]["url"] = "https://different.example/"
        with self.assertRaises(ValueError):
            a.summary(report)

    def test_content_only_on_exact_calibration_target(self):
        report = fixture(True)
        obs = {"contractId": "youtube.thumbnail.jpeg-prefix.v1", "outcome": "CONTENT_NOT_VERIFIED"}
        report["measurements"][0]["probes"][-1]["contentObservation"] = obs
        result = a.summary(report)
        self.assertEqual(result["measurements"][0]["raw"]["contentOutcomes"], {"CONTENT_NOT_VERIFIED": 1})
        self.assertIsNone(result["functionalScore"])
        report["measurements"][0]["probes"][0]["contentObservation"] = obs
        with self.assertRaises(ValueError):
            a.summary(report)
        report = fixture(True)
        report["plan"]["context"]["selectedListIds"] = ["custom"]
        with self.assertRaises(ValueError):
            a.summary(report)

    def test_execution_faults_and_unknown_status_are_kept_separate(self):
        report = fixture()
        probe = report["measurements"][0]["probes"][-1]
        probe.update(failure="IO", statusCode=None, pathStage="CLEANUP")
        row = a.summary(report)["measurements"][0]
        self.assertEqual(row["raw"]["withoutStatus"], 1)
        self.assertEqual(row["executionIssuesObserved"], 1)
        self.assertEqual(row["raw"]["failureCounts"]["IO"], 1)

    def test_duplicate_json_keys(self):
        with self.assertRaises(ValueError):
            a.unique_object([("a", 1), ("a", 2)])


if __name__ == "__main__":
    unittest.main()

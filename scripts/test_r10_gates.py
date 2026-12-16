"""Negative controls for the R10 completion check, without acceptance evidence."""

import importlib.util
import json
import re
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

spec = importlib.util.spec_from_file_location("completion", Path(__file__).with_name("check-r9-completion.py"))
completion = importlib.util.module_from_spec(spec)
spec.loader.exec_module(completion)


class ApkSourceContractTest(unittest.TestCase):
    def test_apk_source_version_matches_delivery_contract(self):
        root = Path(__file__).resolve().parents[1]
        gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
        contract = json.loads((root / "docs/R9_APK_VERSION.json").read_text(encoding="utf-8"))
        codes = re.findall(r"^\s*versionCode\s*=\s*(\d+)\s*$", gradle, re.MULTILINE)
        self.assertEqual(len(codes), 1, "Expected exactly one literal Android versionCode")
        self.assertEqual(int(codes[0]), contract["expectedVersionCode"],
                         "Update Gradle and the delivery contract together before building")
        self.assertGreater(contract["expectedVersionCode"], contract["previousDistributedVersionCode"])


class UiLayoutGateTest(unittest.TestCase):
    def setUp(self):
        work = TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.path = Path(work.name) / "unit-input.json"
        contract = completion.read_table("R10_UI_GATE.tsv",
            ("Check", "Category", "Scope", "HardBlocker", "Acceptance"), "Check")
        self.all_checks = {key: {"scope": rule["Scope"], "status": "PASS", "artifact": "unit-input"}
                           for key, rule in contract.items()}

    def evaluate(self, checks):
        self.path.write_text(json.dumps({"revision": 1, "commit": "a" * 40, "versionCode": 1, "checks": checks}))
        return completion.ui_layout_gate(self.path)

    def test_partial_evidence_has_no_final_score(self):
        self.assertEqual("UNKNOWN", completion.ui_layout_gate(None)["status"])
        result = self.evaluate({"DNS_LAYOUT_HOST": self.all_checks["DNS_LAYOUT_HOST"]})
        self.assertEqual("PROVISIONAL", result["status"])
        self.assertIsNone(result["score"])

    def test_hard_failure_blocks_even_above_the_score_target(self):
        self.all_checks["DEVICE_LIFECYCLE"]["status"] = "FAIL"
        result = self.evaluate(self.all_checks)
        self.assertGreaterEqual(result["score"], 95)
        self.assertEqual("FAIL", result["status"])
        self.assertEqual(["DEVICE_LIFECYCLE"], result["hardFailures"])

    def test_host_evidence_cannot_close_a_device_check(self):
        self.all_checks["DNS_HUAWEI_BEFORE_AFTER"]["scope"] = "HOST"
        with self.assertRaisesRegex(ValueError, "DEVICE artifact required"):
            self.evaluate(self.all_checks)

    def test_only_optional_checks_can_be_not_applicable(self):
        self.all_checks["SCROLL_READING_POSITION"].update(status="N/A", reason="unit-input")
        self.assertEqual("PASS", self.evaluate(self.all_checks)["status"])
        self.all_checks["DEVICE_LIFECYCLE"].update(status="N/A", reason="unit-input")
        with self.assertRaisesRegex(ValueError, "N/A requires"):
            self.evaluate(self.all_checks)


class ReconstructionGateTest(unittest.TestCase):
    def setUp(self):
        rows = completion.read_table("R9_ACCEPTANCE.tsv", completion.REGISTER_FIELDS, "ID")
        self.master = {key: row for key, row in rows.items() if row["Set"].startswith("MASTER_")}
        self.historical = {key: row for key, row in rows.items() if key not in self.master}

    def test_completed_implementation_does_not_close_the_task_without_evidence(self):
        for key, row in self.master.items():
            if key.startswith("01-"):
                row.update(implementationStatus="COMPLETE", evidenceStatus="PASS")
        self.master["01-C07"]["evidenceStatus"] = "BLOCKED"
        summary = completion.reconstruction(self.master, self.historical)
        self.assertTrue(summary["functionalReadinessGate"]["closed"])
        task = summary["tasks"]["01"]
        self.assertEqual((24, 24, 23), (task["total"], task["complete"], task["accepted"]))
        self.assertFalse(task["closed"])

    def test_criteria_and_historical_mapping_cannot_silently_disappear(self):
        with self.assertRaisesRegex(ValueError, "historical row"):
            completion.reconstruction(self.master, dict(list(self.historical.items())[1:]))
        del self.master["01-A02"]
        with self.assertRaisesRegex(ValueError, "criterion IDs"):
            completion.reconstruction(self.master, self.historical)


if __name__ == "__main__":
    unittest.main()

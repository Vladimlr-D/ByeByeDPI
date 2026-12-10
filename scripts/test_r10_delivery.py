"""Fixture controls for the delivery script, not real APK signing evidence."""
import importlib.util
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile


spec = importlib.util.spec_from_file_location("delivery", Path(__file__).with_name("sign-r10-apk.py"))
delivery = importlib.util.module_from_spec(spec)
spec.loader.exec_module(delivery)


class DeliveryTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        root = Path(work.name)
        self.apk = root / "input.apk"
        self.key = root / "existing.keystore"
        self.key.touch()
        self.tools = root / "tools"
        self.output = root / "delivery.apk"
        self.commit = "a" * 40
        with zipfile.ZipFile(self.apk, "w") as archive:
            archive.writestr("classes.dex", b"\x28" + self.commit.encode() + b"\x00")
        self.calls = []
        self.reject_signer = False
        self.race = False

    def fake_run(self, *args):
        self.calls.append(args)
        if args[0] == self.tools / "apksigner":
            Path(args[args.index("--out") + 1]).write_bytes(self.apk.read_bytes())
        if "--delivery" in args:
            if self.reject_signer:
                raise subprocess.CalledProcessError(1, "checker")
            if self.race:
                self.output.write_bytes(b"other publisher")

    def deliver(self, commit=None):
        with patch.object(delivery, "run", self.fake_run), patch.dict(os.environ, {
            "NETEVOLVE_KEYSTORE_PASSWORD": "fixture-password",
            "NETEVOLVE_KEY_PASSWORD": "fixture-key-password",
        }):
            return delivery.deliver(self.apk, self.tools, self.key, "existing",
                                    commit or self.commit, self.output)

    def test_only_verified_output_is_published(self):
        result = self.deliver()
        self.assertTrue(result["distributionSignerChecked"])
        self.assertEqual(self.apk.read_bytes(), self.output.read_bytes())
        self.assertTrue(any("--delivery" in call for call in self.calls))
        self.assertIn("env:NETEVOLVE_KEYSTORE_PASSWORD", self.calls[2])
        self.assertNotIn("fixture-password", self.calls[2])

    def test_wrong_signer_leaves_no_output(self):
        self.reject_signer = True
        with self.assertRaises(subprocess.CalledProcessError):
            self.deliver()
        self.assertFalse(self.output.exists())

    def test_wrong_source_rejected_before_signing(self):
        with self.assertRaisesRegex(ValueError, "source commit"):
            self.deliver("b" * 40)
        self.assertEqual([], self.calls)
        self.assertFalse(self.output.exists())

    def test_existing_output_cannot_be_replaced(self):
        self.output.write_bytes(b"existing")
        with self.assertRaisesRegex(ValueError, "overwrite"):
            self.deliver()
        self.assertEqual(b"existing", self.output.read_bytes())
        self.assertEqual([], self.calls)

    def test_concurrent_output_cannot_be_replaced(self):
        self.race = True
        with self.assertRaises(FileExistsError):
            self.deliver()
        self.assertEqual(b"other publisher", self.output.read_bytes())


if __name__ == "__main__":
    unittest.main()

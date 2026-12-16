"""Contract tests for the offline player observer (no strategy evaluation)."""
import unittest

from playback_diagnostic import Observation, classify


class PlaybackContract(unittest.TestCase):
    def test_completed_window_requires_both_media_and_wall_time(self):
        self.assertEqual(classify(Observation(True, 180, 180)), ("PASS", "PASS"))
        self.assertEqual(classify(Observation(True, 180, 20)), ("PASS", "UNKNOWN"))
        self.assertEqual(classify(Observation(True, 179.99, 182)), ("PASS", "UNKNOWN"))

    def test_real_stall_does_not_inherit_start_success(self):
        self.assertEqual(classify(Observation(True, 3, 5, stalls=1)), ("PASS", "STALLED"))

    def test_incomplete_or_invalid_capture_never_passes(self):
        self.assertEqual(classify(Observation(True, 5, 5)), ("PASS", "UNKNOWN"))
        self.assertEqual(classify(Observation(False, 180, 180)), ("UNKNOWN", "UNKNOWN"))
        self.assertEqual(classify(Observation(True, 180, 180, valid=False)), ("UNKNOWN", "UNKNOWN"))

    def test_resolution_drop_is_not_a_stall(self):
        self.assertEqual(classify(Observation(True, 10, 10, lower_resolution=True)),
                         ("PASS", "QUALITY_DROPPED"))


if __name__ == "__main__":
    unittest.main()

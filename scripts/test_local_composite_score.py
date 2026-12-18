import unittest
from dataclasses import replace
from local_composite_score import assess, fixture, Outcome, SESSIONS, OPS, F, display_percent


class CompositeTest(unittest.TestCase):
    def test_endpoints(self):
        self.assertEqual(100, assess(fixture())["percent"])
        failed = [(s, op.name) for s in SESSIONS for op in OPS]
        self.assertEqual(0, assess(fixture(failed))["percent"])
        self.assertGreater(assess(fixture(failed[:-1]))["percent"], 0)

    def test_speed(self):
        for ms, expected in [(100, 100), (200, 100), (600, F(185, 2)), (1000, 85), (1200, 85)]:
            self.assertEqual(expected, assess(fixture(ms=ms))["percent"])

    def test_distribution(self):
        spread = assess(fixture([("a", "open"), ("b", "read")]))
        clustered = assess(fixture([("a", "open"), ("a", "read")]))
        for key in ("functions", "speed"):
            self.assertEqual(80, spread[key])
            self.assertEqual(80, clustered[key])
        self.assertEqual(F(145, 2), spread["percent"])
        self.assertEqual(60, clustered["percent"])
        self.assertFalse(spread["requirements_met"])
        self.assertEqual(2, len(spread["failures"]))

    def test_missing_invalid_and_retry(self):
        rows = fixture()
        for ms in (None, -1, True, 1.5):
            self.assertIsNone(assess(fixture(ms=ms))["percent"])
        retry = replace(rows[0], attempt=2)
        partial = assess(rows[1:] * 2 + [retry])
        self.assertEqual((90, 4, None), (partial["coverage"], partial["complete_sessions"], partial["percent"]))
        self.assertIsNone(assess([])["percent"])
        self.assertEqual(assess(rows), assess(rows * 2 + [retry]))
        self.assertIsNone(assess(rows + [replace(rows[0], milliseconds=300)])["percent"])
        for outcome in (Outcome.INVALID, Outcome.NOT_RUN):
            bad = replace(rows[0], observation=replace(rows[0].observation, outcome=outcome))
            self.assertIsNone(assess([bad] + rows[1:])["percent"])

    def test_rounding(self):
        self.assertEqual(">99%", assess(fixture(ms=201))["display"])
        self.assertEqual("<1%", display_percent(F(1, 100)))
        self.assertFalse(assess(fixture(ms=201))["requirements_met"])

    def test_foreign(self):
        row = fixture()[0]
        with self.assertRaises(ValueError):
            assess([replace(row, observation=replace(row.observation, plan_id="foreign"))])

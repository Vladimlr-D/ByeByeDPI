from fractions import Fraction
import unittest

from local_functional_score import Operation, Observation, Outcome, display_percent, score


class LocalScoreTests(unittest.TestCase):
    def one(self, *outcomes):
        sessions = tuple(map(str, range(len(outcomes))))
        rows = [Observation("v1", "render", key, value)
                for key, value in zip(sessions, outcomes, strict=True) if value is not None]
        return score("v1", (Operation("render", sessions),), rows)

    def test_exact_endpoints(self):
        for outcome, percent in ((Outcome.PASS, 100), (Outcome.FAIL, 0)):
            r = self.one(*([outcome] * 10))
            self.assertEqual((r.status, r.percent, r.coverage), ("COMPLETE", percent, 100))

    def test_incomplete_bounds(self):
        r = self.one(*([Outcome.PASS] * 8), Outcome.FAIL, None)
        self.assertEqual((r.status, r.percent, r.coverage, r.bounds, r.failures),
                         ("INCOMPLETE", None, 90, (80, 90), ("render",)))

    def test_all_invalid_is_no_evidence_not_zero(self):
        r = self.one(*([Outcome.INVALID] * 19))
        self.assertEqual((r.status, r.percent, r.coverage, r.bounds), ("NO_EVIDENCE", None, 0, None))

    def test_not_run_not_failure(self):
        r = self.one(Outcome.PASS, Outcome.NOT_RUN)
        self.assertEqual((r.percent, r.bounds), (None, (50, 100)))

    def test_weight_by_operation_not_sample_volume(self):
        p = (Operation("render", ("a", "b", "c")), Operation("read", ("a",)))
        rows = [Observation("v1", "render", k, Outcome.PASS) for k in ("a", "b", "c")]
        rows += [Observation("v1", "read", "a", Outcome.FAIL)]
        r = score("v1", p, rows)
        self.assertEqual((r.percent, r.failures), (50, ("read",)))

    def test_custom_weight_and_exact_fraction(self):
        p = (Operation("render", ("a",), 2), Operation("read", ("a",)))
        r = score("v1", p, [Observation("v1", "render", "a", Outcome.PASS),
                            Observation("v1", "read", "a", Outcome.FAIL)])
        self.assertEqual(r.percent, Fraction(200, 3))

    def test_replay_does_not_inflate_coverage(self):
        p = (Operation("render", ("a", "b")),)
        rows = [Observation("v1", "render", "a", Outcome.PASS)]
        self.assertEqual(score("v1", p, rows), score("v1", p, rows * 3973))
        self.assertEqual(score("v1", p, rows * 3973).coverage, 50)

    def test_conflict_cannot_be_cherry_picked(self):
        p = (Operation("render", ("a", "b")),)
        a = Observation("v1", "render", "a", Outcome.PASS)
        b = Observation("v1", "render", "a", Outcome.FAIL)
        for rows in ([a, b], [b, a]):
            self.assertEqual(score("v1", p, rows).counts, (("render", (0, 0, 1, 1)),))

    def test_wrong_version_and_unknown_slot_rejected(self):
        p = (Operation("render", ("a",)),)
        for version, key in (("v2", "a"), ("v1", "x")):
            with self.assertRaises(ValueError):
                score("v1", p, [Observation(version, "render", key, Outcome.PASS)])

    def test_reject_invalid_plan(self):
        for p in ((), (Operation("r", ("same", "same")),), (Operation("r", ("a",), False),)):
            with self.assertRaises(ValueError):
                score("v1", p, [])

    def test_rounding_reserves_endpoints(self):
        self.assertEqual([display_percent(x) for x in
                          (Fraction(0), Fraction(1, 100), Fraction(18, 2),
                           Fraction(9999, 100), Fraction(100))],
                         ["0%", "<1%", "9%", ">99%", "100%"])

    def test_aggregate_count_is_not_an_outcome(self):
        p = (Operation("render", ("a",)),)
        with self.assertRaises(TypeError):
            score("v1", p, 3973)


if __name__ == "__main__":
    unittest.main()

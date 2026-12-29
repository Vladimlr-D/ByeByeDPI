"""Offline capture-quality checks."""
from dataclasses import replace
import unittest

import quality_learning as q


def pretest(s):
    return tuple(q.window(s, 0, t) for t in range(4))


class LearningTests(unittest.TestCase):
    def test_blind_pair_cannot_certify_common_offset(self):
        # Original rule returns YES on this identical pair in both worlds.
        from compare_local_quality import YES
        from paired_quality import Signals, predict
        self.assertEqual(predict(Signals(False, 132, 132, True), 'paired', None), YES)
        x = q.Signals(0, 132, 132)
        self.assertTrue(q.label(x, q.Reference(132, bytes([1])*132)))
        self.assertFalse(q.label(x, q.Reference(120, bytes([1])*120)))

    def test_rollback(self):
        run = q.select(pretest(3), 3, 0)
        self.assertEqual(run.action, "rollback")
        self.assertEqual(run.active, run.frozen)

    def test_persistent_shift(self):
        run = q.select(pretest(1), 1, 0)
        self.assertEqual(run.action, "replace")
        self.assertEqual(run.label_shift, ("00", "10"))
        self.assertNotEqual(run.active, run.frozen)
        self.assertFalse(run.composition_shift)

    def test_composition_is_not_label_drift(self):
        run = q.select(pretest(2), 2, 0)
        self.assertTrue(run.composition_shift)
        self.assertFalse(run.label_shift)
        self.assertEqual(run.action, "retain")

    def test_disjoint_groups_and_time(self):
        seeds = set()
        for s in range(6):
            for r in range(12):
                previous = -1
                for t in range(6):
                    batch = q.window(s, r, t)
                    self.assertGreater(batch.seed, previous)
                    previous = batch.seed
                    self.assertNotIn(batch.seed, seeds)
                    seeds.add(batch.seed)
                    self.assertEqual({row.group for row in batch.rows},
                                     {(batch.seed, i) for i in range(q.N)})
        self.assertEqual(len(seeds), 432)

    def test_replay_and_wrong_cohort(self):
        a, b, c, d = pretest(1)
        for bad in (a, q.window(1, 1, 1), q.window(1, 0, 4), None,
                    replace(b, rows=b.rows[:-1]+b.rows[:1])):
            self.assertIsNone(q.select((a, bad, c, d), 1, 0).active)
        with self.assertRaises(ValueError):
            q.select((a, b, c, d, q.window(1, 0, 4)), 1, 0)
        self.assertIsNone(q.verified(q.window(1, 0, 4), 1, 0, 4))

    def test_tampering_even_with_matching_pulses(self):
        a, b, c, d = pretest(1)
        row = b.rows[0]
        for ref in (q.Reference(90, None), q.Reference(90, b"\x01"*91),
                    q.Reference(90, b"\x01"*90), q.Reference(90, bytes(90))):
            bad = replace(b, rows=(replace(row, reference=ref),)+b.rows[1:])
            self.assertIsNone(q.select((a, bad, c, d), 1, 0).active)

    def test_control_missing_after_alarm(self):
        a, b, c, d = pretest(1)
        for windows in ((a, b, None, d), (a, b, c, c)):
            self.assertIsNone(q.select(windows, 1, 0).active)

    def test_forecast_does_not_read_reference_or_id(self):
        model = q.summarize(q.window(0, 0, 0))
        signal = q.Signals(0, 120, 120)
        self.assertEqual(set(vars(signal)), {"context", "primary", "witness"})
        rows = [q.Capture((9, i), signal, q.Reference(n, bytes([1])*n))
                for i, n in enumerate((120, 132))]
        good, bad = [q.score(model, [row]) for row in rows]
        self.assertEqual(good["reliable"], bad["reliable"])
        self.assertEqual((good["false_yes"], bad["false_yes"]), (0, 1))
        self.assertEqual(q.predict(model, signal), q.predict(model, q.Signals(0, 99, 101)))

    def test_conflict_and_missing_never_count_as_correct(self):
        model = q.summarize(q.window(0, 0, 0))
        signal = q.Signals(0, 120, 120)
        rows = [q.Capture((0, i), signal, q.Reference(120, p))
                for i, p in enumerate((None, b"\x01"*121, bytes(120)))]
        scores = q.score(model, rows)
        self.assertEqual(scores["unverified_yes"], 3)
        self.assertEqual(scores["verified_yes"], 0)
        self.assertIsNone(scores["risk"])
        self.assertIsNone(scores["brier"])

    def test_support(self):
        model = q.summarize(q.window(0, 0, 0))
        for x in (q.Signals(1, 120, 132), q.Signals(0, 120, None)):
            for paired in (True, False):
                self.assertEqual(q.predict(model, x, paired), (None, None))
        self.assertIsNone(q.predict(None, q.Signals(0, 120, 120))[0])
        self.assertIsNone(q.summarize(q.Window(0, ())))

    def test_bounds_and_uncertain(self):
        lo, hi = q.Bin(50, 100).bounds()
        self.assertAlmostEqual(lo, .40383, places=4)
        self.assertAlmostEqual(hi, .59617, places=4)
        x = q.Signals(0, 100, 105)
        for good, n in ((99, 99), (50, 100), (95, 100), (5, 100)):
            self.assertIsNone(q.predict({"00": q.Bin(good, n)}, x)[0])
        for good in (0, 100):
            self.assertEqual(q.predict({"00": q.Bin(good, 100)}, x)[0], bool(good))

    def test_guard_rejects_bad_candidate(self):
        a, b, c, _ = pretest(1)
        old, fresh = q.summarize(a), q.summarize(b)
        before, after = q.score(old, c.rows), q.score(fresh, c.rows)
        self.assertTrue(q.improves(before, after))
        for change in (dict(risk=.06), dict(decided=783), dict(reliable=303),
                       dict(cell_brier={**after["cell_brier"], "01": .8}),
                       dict(brier=before["brier"]-.01), dict(scored=799)):
            self.assertFalse(q.improves(before, {**after, **change}))
        self.assertFalse(q.improves(after, before))

    def test_reference_tolerance(self):
        ref = q.Reference(100, bytes([1])*100)
        for a in (95, 105, 94, 106):
            self.assertEqual(q.label(q.Signals(0, a, None), ref), a in (95, 105))

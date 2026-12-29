import unittest
from dataclasses import replace

import reference_freshness as f


class FreshnessTests(unittest.TestCase):
    def test_expiry_counts_from_capture(self):
        model = f.Model("adaptive")
        batch = f.make(11, "stable", 0)
        model.consume(f.close(batch, 2), 2)
        self.assertIsNotNone(model.forecast(0, 3))
        self.assertIsNone(model.forecast(0, 4))
        self.assertIsNone(model.forecast(2, 2))

    def test_future_blocked(self):
        batch = f.make(11, "stable", 0)
        with self.assertRaises(ValueError):
            f.close(batch, 1)
        with self.assertRaises(ValueError):
            f.Model("static").consume(f.close(batch, 2), 1)

    def test_replay_foreign_and_order(self):
        m = f.Model("periodic")
        c = f.close(f.make(6, "stable", 1), 3)
        m.consume(c, 3)
        for batch, t in ((c, 3), (f.close(f.make(6, "stable", 0), 2), 2),
                         (f.close(f.make(7, "stable", 2), 4), 4)):
            with self.assertRaises(ValueError):
                m.consume(batch, t)
        self.assertEqual(len(m.history), 2)
        self.assertEqual(m.fresh, {0: 1, 1: 1})

    def test_counter_corruption(self):
        trace = f.make(8, "stable", 0).entries[0].trace
        self.assertGreater(f.count(trace), 0)
        for bad in (replace(trace, source="other"),
                    replace(trace, events=trace.events[1:]),
                    replace(trace, events=trace.events[:3]+trace.events[2:]),
                    replace(trace, events=((0, 0), (1, -1)))):
            self.assertIsNone(f.count(bad))

    def test_duplicate_packets_count_once_and_conflict_excluded(self):
        b = f.make(2, "stable", 0)
        x, y = b.entries[:2]
        def first(entry):
            return f.close(replace(b, entries=(entry,)+b.entries[1:]), 2)
        duplicate = first(replace(x, packets=x.packets*5))
        self.assertEqual(duplicate.audit["verified"], 120)
        self.assertEqual(duplicate.audit["duplicate"], 4)
        for bad in (replace(x, packets=()), replace(x, packets=y.packets),
                    replace(x, packets=x.packets+y.packets),
                    replace(x, copies=(x.copies[0], y.copies[0])),
                    replace(x, packets=(replace(x.trace, source="bad"),)), y):
            self.assertIsNone(first(bad).labels[0])
        self.assertEqual(sum(len(part) for part in f.split(duplicate, 0)), 60)

    def test_both_clocks_and_counter_can_share_error(self):
        a, y = f.generate(17, "stable", 9)
        b, z = f.generate(17, "common", 9)
        self.assertEqual(f.close(a, 11).labels, f.close(b, 11).labels)
        self.assertNotEqual(y, z)
        for i, j in zip(a.entries, b.entries):
            self.assertEqual(f.count(j.trace)-f.count(i.trace), 12)
            self.assertEqual(j.copies[0].second-i.copies[0].second, 12)

    def test_disjoint_debug_cohorts_and_copies(self):
        seen = set()
        for seed in range(10, 13):
            for t in range(24):
                b = f.make(seed, "stable", t)
                for i, entry in enumerate(b.entries):
                    self.assertEqual(entry.copies[0], entry.copies[1])
                    self.assertEqual(entry.trace.group, (seed, t, i))
                    self.assertNotIn(entry.trace.group, seen)
                    seen.add(entry.trace.group)
        self.assertEqual(len(seen), 3*24*120)

    def test_no_future_or_hidden_inputs(self):
        from inspect import signature
        self.assertEqual(list(signature(f.Model.forecast).parameters), ["self", "context", "now"])
        normal = f.trial(21, "stable")
        shifted = f.trial(21, "abrupt")
        self.assertEqual(normal[4][:6], shifted[4][:6])  # t=4..9
        common = f.trial(21, "common")
        self.assertEqual(normal[4], common[4])
        self.assertNotEqual(normal[0]["adaptive"]["cost"], common[0]["adaptive"]["cost"])

    def test_outage_and_recovery(self):
        result = f.trial(12, "outage")
        self.assertEqual([t for t, p, _ in result[4] if p is None], list(range(11, 18)))
        for c in result[0].values():
            self.assertEqual(c["unsupported_decisions"], 0)
            self.assertEqual(c["unsupported"], 7*120)
            self.assertEqual(c["groups"], 2400)
            self.assertGreater(c["unverified_positive"], 0)
            self.assertEqual(c["scored"], 10*120)

    def test_rollback_and_baselines(self):
        counts, audit, delays, versions, timeline, budget = f.trial(32, "reversal")
        self.assertEqual(counts["static"]["changes"], 0)
        self.assertEqual(counts["periodic"]["changes"], 42)
        self.assertEqual(counts["adaptive"]["rollbacks"], 2)
        self.assertEqual(delays["adaptive"]["change"], 2)
        self.assertEqual(budget["verified"], 22*120)
        self.assertEqual(audit["verified"], 20*120)
        self.assertTrue(all(now >= origin+2 for now, k, kind, origin in versions))

    def test_damaged_and_unknown(self):
        counts, audit, _, _, _, budget = f.trial(3, "damaged")
        for reason in ("missing", "duplicate", "conflict", "misbound"):
            self.assertGreater(audit[reason], 0)
        self.assertEqual(sum(audit.values())-audit["duplicate"], 2400)
        self.assertEqual(budget["fit_available"]+budget["guard_available"], budget["verified"])
        for c in f.trial(4, "unknown")[0].values():
            self.assertEqual(c["unsupported_decisions"], 0)
            self.assertEqual(c["unsupported"], 16*30)

    def test_weak_cell_does_not_refresh(self):
        m = f.Model("adaptive")
        c = f.close(f.make(4, "stable", 0), 2)
        for l, r in ((0, 17), (40, 49)):
            labels = tuple(None if l <= i < r else v for i, v in enumerate(c.labels))
            m = f.Model("adaptive")
            m.consume(replace(c, labels=labels), 2)
            self.assertIsNone(m.forecast(0, 2))
            self.assertIsNotNone(m.forecast(1, 2))

    def test_no_reference_no_training_or_scoring(self):
        c = f.close(f.make(14, "outage", 9), 11)
        for name in f.METHODS:
            m = f.Model(name)
            m.consume(c, 11)
            self.assertFalse(m.active)
        from collections import Counter
        counts = Counter()
        f.evaluate(counts, .91, None, False)
        f.evaluate(counts, None, True, False)
        s = f.summary(counts)
        self.assertIsNone(s["risk"])
        self.assertIsNone(s["brier"])
        self.assertEqual(s["unverified_positive_share"], 1.)
        self.assertEqual(s["cost"], 5.25)

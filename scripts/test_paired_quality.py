import unittest
from dataclasses import replace

from paired_quality import check, fit, predict, report, split, NO, SKIP, YES


class PairedTest(unittest.TestCase):
    def test_isolation(self):
        train, valid, test = split()
        for key in ("session", "group", "family"):
            bad = replace(valid[0], **{key: getattr(train[0], key)})
            with self.assertRaisesRegex(ValueError, key):
                check([train, [bad], test])
        with self.assertRaises(ValueError):
            check([train + train])

    def test_unknown_and_damage(self):
        train, _, test = split()
        model = fit(train)
        for family, expected in (("missing", SKIP), ("no_digest", SKIP), ("corrupt", NO)):
            s = next(c.signals for c in test if c.family == family)
            self.assertEqual(predict(s, "learned", model), expected)
        self.assertEqual(predict(test[0].signals, "learned", {}), SKIP)

    def test_blind_spot(self):
        train, _, test = split()
        model = fit(train)
        c = next(c for c in test if c.family == "shared_bias")
        self.assertFalse(c.truth)
        self.assertEqual(predict(c.signals, "learned", model), YES)
        self.assertEqual(predict(replace(c, truth=True).signals, "learned", model), YES)

    def test_replay(self):
        r = report()
        self.assertEqual(r, report())
        self.assertEqual(r["test"]["paired"], r["test"]["learned"])
        self.assertEqual(r["test"]["learned"]["false_reliable"], 100)
        self.assertEqual(r["test"]["learned"]["decided"], 600)
        self.assertEqual(r["test"]["learned"]["unverified"], 0)


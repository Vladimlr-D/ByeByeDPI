"""Shadow-only measurement quality learning for annotated local fixtures.

No networking, app integration, strategy features, or imported device logs.
A label describes capture reliability, not whether the tested operation passed.
"""
from collections import defaultdict
from dataclasses import dataclass
from math import sqrt
import unittest

MIN_SESSIONS = 8
Z = 1.96
SCHEMAS = {"local-fixture-v1"}
CLOCK_STATES = {"stable", "jitter"}
CAPTURE_STATES = {"complete", "sample_gaps"}


@dataclass(frozen=True)
class Sample:
    session: str
    schema: str
    clock: str
    capture: str
    usable: bool | None       # Independent fixture oracle; None is unlabelled.


@dataclass(frozen=True)
class Assessment:
    suggestion: str
    sessions: int
    usable_sessions: int


def signature(row):
    if (row.schema in SCHEMAS and row.clock in CLOCK_STATES
            and row.capture in CAPTURE_STATES):
        return row.schema, row.clock, row.capture
    return None


def learn(rows):
    by_session = defaultdict(set)
    for row in rows:
        key = signature(row)
        if key is not None and row.session and type(row.usable) is bool:
            by_session[(row.session, key)].add(row.usable)

    counts = defaultdict(lambda: [0, 0])
    for (_, key), labels in by_session.items():
        # Repeated rows cannot inflate evidence, nor can contradictory labels vote.
        if len(labels) != 1:
            continue
        counts[key][0] += 1
        counts[key][1] += int(next(iter(labels)))
    return {key: tuple(value) for key, value in counts.items()}


def assess(model, row):
    n, good = model.get(signature(row), (0, 0))
    if n < MIN_SESSIONS:
        return Assessment("INSUFFICIENT_EVIDENCE", n, good)
    p = good / n
    center = p + Z**2 / (2 * n)
    margin = Z * sqrt(p * (1 - p) / n + Z**2 / (4 * n**2))
    denom = 1 + Z**2 / n
    lower, upper = (center - margin) / denom, (center + margin) / denom
    suggestion = ("LIKELY_RELIABLE" if lower > .8 else
                  "REVIEW_CAPTURE" if upper < .5 else "INSUFFICIENT_EVIDENCE")
    return Assessment(suggestion, n, good)


def holdout(train, validation):
    train, validation = list(train), list(validation)
    if {r.session for r in train} & {r.session for r in validation}:
        raise ValueError("training and validation share sessions")
    model = learn(train)
    expected = defaultdict(set)
    for row in validation:
        if row.session and signature(row) is not None and type(row.usable) is bool:
            expected[(row.session, signature(row))].add(row.usable)
    stats = {"eligible": 0, "assessed": 0, "correct": 0, "conflicting": 0}
    for (session, (schema, clock, capture)), labels in expected.items():
        if len(labels) != 1:
            stats["conflicting"] += 1
            continue
        stats["eligible"] += 1
        got = assess(model, Sample(session, schema, clock, capture, None)).suggestion
        if got == "INSUFFICIENT_EVIDENCE":
            continue
        stats["assessed"] += 1
        stats["correct"] += int((got == "LIKELY_RELIABLE") == next(iter(labels)))
    return stats


class QualityTests(unittest.TestCase):
    def make(self, session, label=True, *, clock="stable", capture="complete",
             schema="local-fixture-v1"):
        return Sample(str(session), schema, clock, capture, label)

    def test_learns_opposite_reliability_profiles(self):
        rows = [self.make(i) for i in range(16)]
        rows += [self.make(i, False, capture="sample_gaps") for i in range(16, 24)]
        validation = [self.make("new-good"), self.make("new-bad", False, capture="sample_gaps"),
                      self.make("unknown", clock="jitter")]
        self.assertEqual(holdout(rows, validation),
                         {"eligible": 3, "assessed": 2, "correct": 2, "conflicting": 0})

    def test_duplicate_rows_are_one_vote(self):
        row = self.make(0)
        self.assertEqual(assess(learn([row] * 100), row),
                         Assessment("INSUFFICIENT_EVIDENCE", 1, 1))

    def test_conflicting_session_has_no_vote(self):
        row = self.make(0)
        self.assertEqual(assess(learn([row, self.make(0, False)]), row).sessions, 0)

    def test_unknown_does_not_count_as_failure(self):
        row = self.make(0, None)
        self.assertEqual(assess(learn([row]), row).sessions, 0)

    def test_new_schema_abstains(self):
        rows = [self.make(i) for i in range(16)]
        self.assertEqual(assess(learn(rows), self.make("new", schema="other")).suggestion,
                         "INSUFFICIENT_EVIDENCE")

    def test_mixed_evidence_abstains(self):
        rows = [self.make(i, i % 2 == 0) for i in range(12)]
        self.assertEqual(assess(learn(rows), self.make("new")).suggestion,
                         "INSUFFICIENT_EVIDENCE")

    def test_split_rejects_shared_session(self):
        with self.assertRaisesRegex(ValueError, "share sessions"):
            holdout([self.make("same")], [self.make("same", capture="sample_gaps")])

    def test_validation_counts_unique_non_conflicting_outcomes(self):
        rows = [self.make(i) for i in range(16)]
        validation = [self.make("v")] * 5 + [self.make("w"), self.make("w", False)]
        self.assertEqual(holdout(rows, validation),
                         {"eligible": 1, "assessed": 1, "correct": 1, "conflicting": 1})


if __name__ == "__main__":
    unittest.main(verbosity=2)

"""Deterministic offline capture experiment. No arguments, external inputs or network."""
from dataclasses import dataclass, replace
from hashlib import sha256
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from local_measurement_quality import Sample, learn, assess
from local_measurement_quality_fixture import baseline

TRAIN = ("clean", "late_end", "dropped")
UNSEEN = ("late_start", "common_delay", "silent_drift", "bit_flip")
TEST = TRAIN + UNSEEN + ("no_reference", "no_clock")
TOLERANCE_MS = 5
YES, NO, SKIP = "LIKELY_RELIABLE", "REVIEW_CAPTURE", "INSUFFICIENT_EVIDENCE"


@dataclass(frozen=True)
class Trial:
    row: Sample
    integrity: bool | None
    family: str


def capture(path, session, family):
    # A separate event generator commits the expected payload and time span
    # before the recorder gets its own delays. Session numbers never reach the model.
    payload = sha256(f"fixture:{session}".encode()).digest()
    expected_digest = sha256(payload).digest()
    span = 80 + int.from_bytes(payload[:2], "little") % 241
    lag = 12 + payload[2] % 35
    small = payload[3] % 5
    start_delay, end_delay, marker_delay = {
        "clean": (0, small, small),
        "late_end": (0, lag, lag),
        "dropped": (0, small, small),
        "late_start": (lag, 0, lag),
        "common_delay": (lag, lag + small, lag),
        "silent_drift": (0, lag, small),
        "bit_flip": (0, small, small),
        "no_reference": (0, small, small),
        "no_clock": (0, small, None),
    }[family]
    recorded = payload
    if family == "dropped":
        recorded = payload[:-1]
    elif family == "bit_flip":
        recorded = bytes([payload[0] ^ 1]) + payload[1:]
    path.write_bytes(recorded)
    received = path.read_bytes()
    observed_span = span + end_delay - start_delay
    # Raw byte equality and reference duration are labels only. Marker jitter
    # is a separate scheduler observation, not the oracle duration error.
    usable = received == payload and abs(observed_span - span) <= TOLERANCE_MS
    intact = sha256(received).digest() == expected_digest
    if family == "no_reference":
        usable = intact = None
    if family == "no_clock":
        usable = None
    clock = "unknown" if marker_delay is None else "jitter" if marker_delay > 5 else "stable"
    row = Sample(str(session), "local-fixture-v1", clock,
                 "complete" if len(received) == len(payload) else "sample_gaps", usable)
    return Trial(row, intact, family)


def unique(trials):
    by_id = {}
    for t in trials:
        if not t.row.session or by_id.setdefault(t.row.session, t) != t:
            raise ValueError("missing or conflicting session")
    return list(by_id.values())


def metrics(trials, predict):
    out = dict(total=len(trials), labelled=0, unusable=0, decided=0, correct=0,
               false_reliable=0, false_review=0, abstained=0)
    for t in trials:
        actual = t.row.usable
        out["labelled"] += actual is not None
        out["unusable"] += actual is False
        # Identical eligibility and integrity gate. No label or family in the classifier.
        if t.integrity is None or t.row.clock not in ("stable", "jitter"):
            answer = SKIP
        elif not t.integrity:
            answer = NO
        else:
            answer = predict(replace(t.row, session="", usable=None))
        if answer == SKIP:
            out["abstained"] += 1
            continue
        if actual is None:
            raise ValueError("decision without reference")
        out["decided"] += 1
        out["correct"] += (answer == YES) == actual
        out["false_reliable"] += answer == YES and not actual
        out["false_review"] += answer == NO and actual
    out["coverage"] = f'{out["decided"]}/{out["total"]}'
    return out


def compare(train, test):
    train, test = unique(train), unique(test)
    if {t.row.session for t in train} & {t.row.session for t in test}:
        raise ValueError("overlapping sessions")
    if any(t.family not in TRAIN for t in train):
        raise ValueError("family leakage")
    model = learn(t.row for t in train if t.integrity is True)
    groups = {"all": test, "held_out_families": [t for t in test if t.family in UNSEEN],
              **{f: [t for t in test if t.family == f] for f in TEST}}
    return {name: {key: metrics(rows, fn) for key, fn in (
        ("fixed", baseline), ("fixed_review_jitter", lambda r: NO if r.clock == "jitter" else baseline(r)),
        ("learned", lambda r: assess(model, r).suggestion))}
        for name, rows in groups.items()}


def dataset():
    with TemporaryDirectory() as directory:
        path = Path(directory) / "capture.bin"
        train = [capture(path, i, family) for i, family in enumerate(TRAIN * 24)]
        test = [capture(path, i, family) for i, family in enumerate(TEST * 12, 1000)]
    return train, test


class ComparisonTest(unittest.TestCase):
    def test_split_and_replays(self):
        train, test = dataset()
        self.assertEqual(compare(train, test), compare(train * 2, test * 2))
        with self.assertRaisesRegex(ValueError, "overlapping"):
            compare(train, test + train[:1])
        with self.assertRaisesRegex(ValueError, "family leakage"):
            compare(train + [test[3]], test[:2])
        with self.assertRaisesRegex(ValueError, "conflicting"):
            unique([test[0], replace(test[0], integrity=False)])

    def test_unknown_and_deceptive_timing(self):
        results = compare(*dataset())
        for group in results.values():
            self.assertEqual(group["fixed_review_jitter"], group["learned"])
        for key in ("fixed", "learned"):
            for family in ("no_reference", "no_clock"):
                self.assertEqual(results[family][key]["abstained"], 12)
            self.assertEqual(results["bit_flip"][key]["correct"], 12)
            self.assertEqual(results["silent_drift"][key]["false_reliable"], 12)
        self.assertEqual(results["common_delay"]["learned"]["false_review"], 12)
        self.assertEqual(results["late_start"]["learned"]["correct"], 12)


if __name__ == "__main__":
    print(json.dumps(compare(*dataset()), indent=2))

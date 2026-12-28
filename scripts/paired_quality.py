"""Synthetic paired clocks. No device input, network or persistent model."""
from dataclasses import dataclass
import json
from random import Random

from compare_local_quality import YES, NO, SKIP, TOLERANCE_MS
from local_measurement_quality import Sample, assess, learn


@dataclass(frozen=True)
class Signals:
    jitter: bool | None
    primary: int
    witness: int | None
    intact: bool | None


@dataclass(frozen=True)
class Case:
    group: int
    family: str
    session: int
    signals: Signals
    truth: bool | None


def fixture(seed, families):
    rng = Random(seed)
    other = Random(seed + 10000)
    for index, family in enumerate(families):
        for i in range(100):
            span = rng.randint(80, 320)
            small = rng.randint(-4, 4)
            lag = rng.randint(7, 24)
            # Recorder error, marker alarm, extra offset on secondary clock.
            error, alarm, offset = {
                "quiet": (small, False, 0),
                "late_end": (lag, True, 0),
                "early_end": (-lag, True, 0),
                "busy_clean": (0, True, 0),
                "late_start": (-lag - 2, True, 0),
                "common_delay": (small, True, 0),
                "silent_drift": (lag, False, 0),
                "shared_bias": (lag, False, lag),
                "bad_witness": (small, False, lag),
                "missing": (small, False, None),
                "corrupt": (small, False, 0),
                "no_digest": (small, False, 0),
            }[family]
            secondary = span + other.randint(-3, 3)
            witness = None if offset is None else secondary + offset
            intact = None if family == "no_digest" else family != "corrupt"
            measured = span + error
            truth = None if intact is None else intact and abs(measured - span) <= TOLERANCE_MS
            group = seed * 100 + index
            yield Case(group, family, group * 100 + i,
                       Signals(alarm, measured, witness, intact), truth)


def split():
    parts = [
        list(fixture(101, ("quiet", "late_end"))),
        list(fixture(202, ("early_end", "busy_clean"))),
        list(fixture(303, ("late_start", "common_delay", "silent_drift",
                           "shared_bias", "bad_witness", "missing", "corrupt", "no_digest"))),
    ]
    check(parts)
    return parts


def check(parts):
    for key in ("group", "family", "session"):
        seen = set()
        for part in parts:
            values = {getattr(c, key) for c in part}
            if seen & values or (key == "session" and len(values) != len(part)):
                raise ValueError(key)
            seen.update(values)


def discrepancy(s):
    if s.witness is None:
        return None
    return abs(s.primary - s.witness) > TOLERANCE_MS


def sample(flag, session="", truth=None):
    return Sample(session, "local-fixture-v1", "jitter" if flag else "stable",
                  "complete", truth)


def fit(train):
    return learn(sample(discrepancy(c.signals), str(c.session), c.truth)
                 for c in train if c.signals.intact is True and c.signals.witness is not None)


def predict(s, method, model):
    if s.intact is None:
        return SKIP
    if not s.intact:
        return NO
    flag = s.jitter if method == "marker" else discrepancy(s)
    if flag is None:
        return SKIP
    if method == "learned":
        return assess(model, sample(flag)).suggestion
    return NO if flag else YES


def scores(rows, model):
    result = {}
    for method in ("marker", "paired", "learned"):
        pairs = [(predict(c.signals, method, model), c.truth) for c in rows]
        result[method] = dict(
            total=len(rows), labelled=sum(t is not None for _, t in pairs),
            decided=sum(a != SKIP for a, _ in pairs),
            reliable=sum(a == YES for a, _ in pairs),
            false_reliable=pairs.count((YES, False)),
            false_review=pairs.count((NO, True)),
            unknown=sum(a == SKIP for a, _ in pairs),
            unverified=sum(a != SKIP and t is None for a, t in pairs))
    return result


def report():
    train, validation, test = split()
    model = fit(train)
    return {"validation": scores(validation, model), "test": scores(test, model),
            "families": {f: scores([c for c in test if c.family == f], model)
                         for f in sorted({c.family for c in test})}}


if __name__ == "__main__":
    print(json.dumps(report(), indent=2))


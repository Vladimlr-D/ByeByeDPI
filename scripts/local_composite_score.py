"""Frozen local reader fixture. Only the first attempt per scheduled slot counts."""
from dataclasses import dataclass
from fractions import Fraction as F
from local_functional_score import Observation, Operation, Outcome, display_percent, score

PLAN = "local-reader-v2"
SESSIONS = ("a", "b", "c", "d", "e")
OPS = (Operation("open", SESSIONS), Operation("read", SESSIONS))
FAST, SLOW = 200, 1000


@dataclass(frozen=True)
class Sample:
    observation: Observation
    milliseconds: int | None = None
    attempt: int = 1


def assess(samples):
    slots = {}
    for sample in samples:
        row = sample.observation
        if (row.plan_id != PLAN or row.session not in SESSIONS or
                row.operation not in ("open", "read") or not isinstance(row.outcome, Outcome)
                or type(sample.attempt) is not int or sample.attempt < 1):
            raise ValueError("foreign or malformed fixture")
        if sample.attempt != 1:
            continue
        key = row.session, row.operation
        elapsed = sample.milliseconds
        if row.outcome == Outcome.NOT_RUN:
            continue
        if (row.operation == "open" and row.outcome == Outcome.PASS
                and (type(elapsed) is not int or elapsed < 0)):
            elapsed = None
        if row.operation != "open" or row.outcome != Outcome.PASS:
            elapsed = None
        value = row.outcome, elapsed
        if key in slots and slots[key] != value:
            value = Outcome.INVALID, None
        slots[key] = value

    result = score(PLAN, OPS, [Observation(PLAN, op, session, outcome)
                              for (session, op), (outcome, _) in slots.items()])
    full = []
    failures = []
    speed = []
    for session in SESSIONS:
        outcomes = [slots.get((session, op.name), (Outcome.NOT_RUN, None))[0] for op in OPS]
        failures.extend((session, op.name) for op, out in zip(OPS, outcomes) if out == Outcome.FAIL)
        if all(out in (Outcome.PASS, Outcome.FAIL) for out in outcomes):
            full.append(F(100 * outcomes.count(Outcome.PASS), len(OPS)))
        if outcomes[0] == Outcome.FAIL:
            speed.append(F(0))
        elif outcomes[0] == Outcome.PASS:
            ms = slots[session, "open"][1]
            if ms is not None:
                speed.append(F(100 * (SLOW - max(FAST, min(ms, SLOW))), SLOW - FAST))

    n = len(SESSIONS)
    functions = result.percent
    stability = min(full) if len(full) == n else None
    latency = sum(speed, F()) / n if len(speed) == n else None
    total = None
    if functions is not None and stability is not None and latency is not None:
        total = (60 * functions + 25 * stability + 15 * latency) / 100
    return dict(plan=PLAN, coverage=result.coverage, complete_sessions=len(full),
                planned_sessions=n, speed_slots=len(speed), counts=result.counts,
                failures=failures, functions=functions, stability=stability, speed=latency,
                percent=total, display=display_percent(total) if total is not None else "не оценено",
                requirements_met=total == 100, qualified=False)


def fixture(failures=(), ms=200):
    return [Sample(Observation(PLAN, op.name, session,
                   Outcome.FAIL if (session, op.name) in failures else Outcome.PASS),
                   ms if op.name == "open" else None)
            for session in SESSIONS for op in OPS]


if __name__ == "__main__":
    import json
    for failures, ms in [((), 200), ((), 600), ([("a", "open"), ("b", "read")], 200),
                         ([("a", "open"), ("a", "read")], 200)]:
        print(json.dumps(assess(fixture(failures, ms)), default=float, ensure_ascii=False))

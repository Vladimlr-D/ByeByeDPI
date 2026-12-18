"""Offline scorer for frozen first-party local functional test plans.

Receives qualified outcomes only. No raw-log importer, networking, adaptive
selection, or app integration. Session IDs must come from the trusted runner,
not from retry counters or import timestamps.
"""
from collections import defaultdict
from dataclasses import dataclass
from enum import Enum
from fractions import Fraction


class Outcome(Enum):
    PASS = "pass"
    FAIL = "fail"
    INVALID = "invalid"
    NOT_RUN = "not_run"


@dataclass(frozen=True)
class Operation:
    name: str
    sessions: tuple[str, ...]
    weight: int = 1


@dataclass(frozen=True)
class Observation:
    plan_id: str
    operation: str
    session: str
    outcome: Outcome


@dataclass(frozen=True)
class Score:
    status: str
    percent: Fraction | None
    coverage: Fraction
    bounds: tuple[Fraction, Fraction] | None
    failures: tuple[str, ...]
    # Per-operation (pass, fail, invalid, not run), kept in plan order.
    counts: tuple[tuple[str, tuple[int, int, int, int]], ...]


def display_percent(value: Fraction) -> str:
    if not 0 <= value <= 100:
        raise ValueError("outside percent scale")
    if 0 < value < 1:
        return "<1%"
    if 99 < value < 100:
        return ">99%"
    return f"{round(value)}%"


def score(plan_id: str, plan: tuple[Operation, ...], observations) -> Score:
    def valid_id(value):
        return isinstance(value, str) and bool(value.strip()) and value == value.strip()
    if not valid_id(plan_id) or not plan:
        raise ValueError("plan must be nonempty and versioned")
    names = set()
    for op in plan:
        if (not valid_id(op.name) or op.name in names or not op.sessions
                or not all(map(valid_id, op.sessions))
                or len(op.sessions) != len(set(op.sessions))
                or type(op.weight) is not int or op.weight < 1):
            raise ValueError("invalid operation specification")
        names.add(op.name)
    allowed = {(op.name, session) for op in plan for session in op.sessions}
    seen = defaultdict(set)
    for row in observations:
        slot = row.operation, row.session
        if row.plan_id != plan_id or slot not in allowed or not isinstance(row.outcome, Outcome):
            raise ValueError("observation does not match frozen plan")
        seen[slot].add(row.outcome)

    lower = upper = Fraction()
    valid = 0
    failed = []
    stats = []
    for op in plan:
        tally = dict.fromkeys(Outcome, 0)
        for session in op.sessions:
            values = seen[(op.name, session)] - {Outcome.NOT_RUN}
            outcome = Outcome.NOT_RUN if not values else (
                next(iter(values)) if len(values) == 1 else Outcome.INVALID)
            tally[outcome] += 1
        passed, failed_count, invalid, missing = (tally[x] for x in Outcome)
        valid += passed + failed_count
        if failed_count:
            failed.append(op.name)
        lower += Fraction(op.weight * passed, len(op.sessions))
        upper += Fraction(op.weight * (passed + invalid + missing), len(op.sessions))
        stats.append((op.name, (passed, failed_count, invalid, missing)))
    total = len(allowed)
    coverage = Fraction(100 * valid, total)
    denom = sum(op.weight for op in plan)
    low, high = 100 * lower / denom, 100 * upper / denom
    status = "COMPLETE" if valid == total else "INCOMPLETE" if valid else "NO_EVIDENCE"
    return Score(status, low if valid == total else None, coverage,
                 (low, high) if valid else None, tuple(failed), tuple(stats))

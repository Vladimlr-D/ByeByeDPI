"""Closed offline experiment. No imported observations, persistence or networking."""
import argparse
from collections import Counter
from dataclasses import dataclass, replace
import json
from random import Random
import time

SCENARIOS = ("stable", "gradual", "abrupt", "reversal", "outage", "damaged", "unknown", "common")
METHODS = ("static", "periodic", "adaptive")
TTL = 3
SOURCE = "event-counter-v1"


@dataclass(frozen=True)
class Trace:
    group: tuple
    source: str
    events: tuple


@dataclass(frozen=True)
class Observation:
    group: tuple
    context: int
    first: int
    second: int


@dataclass(frozen=True)
class Entry:
    trace: Trace
    copies: tuple
    packets: tuple


@dataclass(frozen=True)
class Batch:
    seed: int
    t: int
    entries: tuple


@dataclass(frozen=True)
class Closed:
    seed: int
    t: int
    labels: tuple
    contexts: tuple
    audit: dict


def produce(group, rng, skew):
    # Source runs before either timer. No desired duration or timer values as input.
    events = [(0, 0)]
    elapsed = 0
    for seq in range(1, rng.randint(8, 16) + 1):
        step = rng.randint(3, 14)
        elapsed += step
        events.append((seq, step + (skew if seq == 1 else 0)))
    return Trace(group, SOURCE, tuple(events)), elapsed


def count(trace):
    if trace.source != SOURCE or not trace.events or trace.events[0] != (0, 0):
        return None
    total = 0
    for i, (seq, step) in enumerate(trace.events[1:], 1):
        if seq != i or type(step) is not int or step <= 0:
            return None
        total += step
    return total or None


def record(group, context, elapsed, skew, fault, probability):
    # Separate recorder path, not fed the event counter's result.
    error = fault.randint(-3, 3) if fault.random() < probability else fault.choice((-12, 12))
    first = elapsed + skew + error
    return Observation(group, context, first, first + fault.choice((-1, 0, 1)))


def generate(seed, scenario, t):
    ticks, faults, delivery = (Random(f"{seed}/{t}/{name}")
                               for name in ("source", "timers", "delivery"))
    if scenario == "gradual":
        shift = max(0, min(1, (t-8)/8))
    else:
        shift = int((scenario == "abrupt" and t >= 8)
                    or (scenario == "reversal" and 8 <= t <= 13))
    skew = 12 if scenario == "common" and t >= 8 else 0
    entries, truth = [], []
    for i in range(120):
        group = seed, t, i
        trace, physical = produce(group, ticks, skew)
        context = i // 60
        p = .98 - .96*shift
        obs = record(group, context, physical, skew, faults, p if context == 0 else 1-p)
        if scenario == "unknown" and t >= 8 and i % 4 == 0:
            obs = replace(obs, context=2)
        packets = (trace,)
        if scenario == "outage" and 8 <= t <= 15:
            packets = ()
        if scenario == "damaged" and t >= 8:
            mode = delivery.randrange(10)
            if mode == 0:
                packets = ()
            elif mode == 1:
                packets += (replace(trace, events=trace.events[:-1]),)
            elif mode == 2:
                packets += (trace,)
            elif mode == 3:
                packets = (replace(trace, group=(seed, t, (i+1) % 120)),)
        entries.append(Entry(trace, (obs, replace(obs)), packets))
        truth.append(abs(obs.first - physical) <= 5)
    return Batch(seed, t, tuple(entries)), tuple(truth)


def make(seed, scenario, t):
    return generate(seed, scenario, t)[0]


def close(batch, now):
    if now != batch.t + 2 or len(batch.entries) != 120:
        raise ValueError("not a complete, due cohort")
    audit, labels, contexts = Counter(), [], []
    for i, row in enumerate(batch.entries):
        group = (batch.seed, batch.t, i)
        if not row.copies:
            raise ValueError("missing original")
        obs = row.copies[0]
        contexts.append(obs.context)
        ref = count(row.trace)
        y = None
        if (len(row.copies) != 2 or obs != row.copies[1] or obs.group != group
                or row.trace.group != group or ref is None):
            audit["invalid"] += 1
        elif not row.packets:
            audit["missing"] += 1
        elif any(packet != row.trace for packet in row.packets):
            audit["conflict" if len(row.packets) > 1 else "misbound"] += 1
        else:
            audit["duplicate"] += len(row.packets)-1
            audit["verified"] += 1
            y = abs(obs.first - ref) <= 5
        labels.append(y)
    return Closed(batch.seed, batch.t, tuple(labels), tuple(contexts), dict(audit))


def split(closed, context):
    pairs = [(i, y) for i, y in enumerate(closed.labels)
             if closed.contexts[i] == context and y is not None]
    return ([y for i, y in pairs if i % 60 < 40],
            [y for i, y in pairs if i % 60 >= 40])


def loss(p, ys):
    return sum((p-y)**2 for y in ys) / len(ys)


@dataclass(frozen=True)
class Version:
    window: int
    probability: float


class Model:
    def __init__(self, method):
        if method not in METHODS:
            raise ValueError(method)
        self.method = method
        self.seed = None
        self.last = -1
        self.active, self.previous, self.initial, self.fresh = {}, {}, {}, {}
        self.history, self.alarms = [], []

    def consume(self, closed, now):
        if (closed.t + 2 != now or closed.t <= self.last
                or self.seed not in (None, closed.seed)):
            raise ValueError("future, replayed or foreign labels")
        self.seed, self.last = closed.seed, closed.t
        for k in (0, 1):
            fit, guard = split(closed, k)
            if len(fit) < 24 or len(guard) < 12:
                continue
            self.fresh[k] = closed.t
            new = Version(closed.t, (sum(fit)+1)/(len(fit)+2))
            if k not in self.active:
                self.initial[k] = self.active[k] = new
                self.history.append((now, k, "init", new.window))
                continue
            if abs(new.probability-self.initial[k].probability) >= .15:
                self.alarms.append((now, k))
            if self.method == "static":
                continue
            old = self.active[k]
            action = "refit"
            if self.method == "adaptive":
                previous = self.previous.get(k)
                current_loss = loss(old.probability, guard)
                if previous and current_loss - loss(previous.probability, guard) >= .02:
                    new, action = previous, "rollback"
                elif (abs(new.probability-old.probability) >= .15
                      and current_loss-loss(new.probability, guard) >= .01):
                    action = "update"
                else:
                    continue
            self.previous[k], self.active[k] = old, new
            self.history.append((now, k, action, new.window))

    def forecast(self, context, now):
        if context not in self.active or not 2 <= now-self.fresh[context] <= TTL:
            return None
        return self.active[context].probability


def decision(p):
    if p is None:
        return None
    return True if p >= .85 else False if p <= .15 else None


def evaluate(counts, p, label, hidden):
    a = decision(p)
    counts["groups"] += 1
    counts["decided"] += a is not None
    counts["positive"] += a is True
    counts["abstain"] += a is None
    counts["physical_false"] += a is True and not hidden
    counts["physical_review"] += a is False and hidden
    counts["cost"] += (.25 if a is None else 5*int(not hidden) if a else int(hidden))
    counts["unverified"] += a is not None and label is None
    counts["unverified_positive"] += a is True and label is None
    if label is not None:
        counts["verified_positive"] += a is True
        counts["false_positive"] += a is True and not label
        counts["false_review"] += a is False and label
        if p is not None:
            counts["scored"] += 1
            counts["squared"] += (p-label)**2


def summary(c):
    out = dict(c)
    for metric, numerator, denominator in (
            ("risk", "false_positive", "verified_positive"),
            ("coverage", "decided", "groups"), ("positive_share", "positive", "groups"),
            ("unverified_share", "unverified", "decided"),
            ("unverified_positive_share", "unverified_positive", "positive"),
            ("physical_risk", "physical_false", "positive"),
            ("brier", "squared", "scored"), ("cost_per_group", "cost", "groups")):
        out[metric] = c[numerator]/c[denominator] if c[denominator] else None
    return out


def trial(seed, scenario):
    models = {m: Model(m) for m in METHODS}
    pending, truth, predictions = {}, {}, {}
    counts = {m: Counter() for m in METHODS}
    audit, timeline, budget = Counter(), [], Counter()
    for t in range(26):
        if t >= 2:
            closed = close(pending.pop(t-2), t)
            if t < 24:
                budget.update(closed.audit)
                for k in (0, 1):
                    fit, guard = split(closed, k)
                    budget["fit_available"] += len(fit)
                    budget["guard_available"] += len(guard)
                for model in models.values():
                    model.consume(closed, t)
            if t >= 6:
                audit.update(closed.audit)
                for m in METHODS:
                    for p, y, hidden in zip(predictions[t-2][m], closed.labels, truth[t-2]):
                        evaluate(counts[m], p, y, hidden)
        if t >= 24:
            continue
        batch, hidden = generate(seed, scenario, t)
        pending[t] = batch
        if t < 4:
            continue
        truth[t], predictions[t] = hidden, {}
        for m, model in models.items():
            values = []
            for entry in batch.entries:
                k = entry.copies[0].context
                p = model.forecast(k, t)
                if k not in (0, 1) or t-model.fresh.get(k, -100) > TTL:
                    counts[m]["unsupported"] += 1
                    counts[m]["unsupported_decisions"] += decision(p) is not None
                values.append(p)
            predictions[t][m] = values
        timeline.append([t, *[models["adaptive"].forecast(k, t) for k in (0, 1)]])
    delays = {}
    for method, model in models.items():
        changes = [t for t, k, action, version in model.history if action != "init"]
        delays[method] = dict(
            alarm=next((t-8 for t, k in model.alarms if t >= 8), None),
            change=next((t-8 for t in changes if t >= 8), None),
            pre_alarms=sum(t < 8 for t, k in model.alarms))
        counts[method]["changes"] = len(changes)
        counts[method]["rollbacks"] = sum(a == "rollback" for _, _, a, _ in model.history)
    return counts, audit, delays, models["adaptive"].history, timeline, budget


def scenario_result(s, name):
    total = {m: Counter() for m in METHODS}
    totals, lags, gains, available = Counter(), [], [], Counter()
    for r in range(10):
        counts, audit, delays, versions, timeline, budget = trial(730000+100*s+r, name)
        if not r:
            example = dict(versions=versions, probabilities=timeline)
        lags.append(delays)
        totals.update(audit)
        available.update(budget)
        for m in METHODS:
            total[m].update(counts[m])
        gains.append((counts["periodic"]["cost"]-counts["adaptive"]["cost"])
                     /counts["adaptive"]["groups"])
    metrics = {m: summary(c) for m, c in total.items()}
    a, p = metrics["adaptive"], metrics["periodic"]
    better = (all(metrics[m]["cost_per_group"] - a["cost_per_group"] >= .01
                  for m in ("periodic", "static"))
              and sum(g >= .01 for g in gains) >= 8
              and a["risk"] is not None and p["risk"] is not None
              and a["risk"] <= p["risk"] and a["coverage"] >= p["coverage"]-.02)
    return dict(metrics=metrics, audit=dict(totals), lags=lags, gains=gains,
                available_per_method=dict(available),
                example=example, better=better if name in ("gradual", "abrupt") else None)


def report():
    results = {name: scenario_result(s, name) for s, name in enumerate(SCENARIOS)}
    safe = all(not metrics.get("unsupported_decisions", 0)
               for v in results.values() for metrics in v["metrics"].values())
    return dict(protocol="reference-20261229", scenarios=results, expiry_and_unknown=safe,
                advantage=safe and all(results[k]["better"] for k in ("gradual", "abrupt")))


def clocks():
    raw = getattr(time, "CLOCK_MONOTONIC_RAW", None)
    if raw is None:
        return {"available": False}
    stamps = []
    for i in range(33):
        before = time.monotonic_ns()
        other = time.clock_gettime_ns(raw)
        after = time.monotonic_ns()
        stamps.append(((before+after)//2, other, after-before))
        if i < 32:
            time.sleep(.002)
    return dict(available=True, intervals=32,
                monotonic_ns=stamps[-1][0]-stamps[0][0],
                raw_ns=stamps[-1][1]-stamps[0][1],
                max_bracket_ns=max(c for a, b, c in stamps),
                strictly_increasing=all(a < d and b < e for (a,b,c),(d,e,f)
                                        in zip(stamps, stamps[1:])))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--clocks", action="store_true")
    args = parser.parse_args()
    print(json.dumps(clocks() if args.clocks else report(), sort_keys=True, indent=2,
                     allow_nan=False))

"""Pre-registered synthetic duration audit. Python 3.10+, no I/O except stdout."""
from collections import Counter
from dataclasses import dataclass
import json
from math import sqrt
from random import Random

SCENARIOS = ("stable", "persistent", "mix", "temporary", "blind", "unsupported")
CELLS = ("00", "10", "01")
N = 800
MIN = 100


@dataclass(frozen=True)
class Signals:
    context: int
    primary: int
    witness: int | None


@dataclass(frozen=True)
class Reference:
    duration: int
    pulses: bytes | None


@dataclass(frozen=True)
class Capture:
    group: tuple[int, int]
    signals: Signals
    reference: Reference


@dataclass(frozen=True)
class Window:
    seed: int
    rows: tuple[Capture, ...]


def label(x, ref):
    """Count 1 ms pulses independently of the two timers. Demand manifest agreement."""
    if not ref.pulses or ref.pulses.count(1) != len(ref.pulses):
        return None
    if len(ref.pulses) != ref.duration:
        return None
    return abs(x.primary - len(ref.pulses)) <= 5


def cell(x):
    if x.witness is None or x.context not in (0, 1):
        return None
    return f"{x.context}{int(abs(x.primary - x.witness) > 5)}"


def window(s, r, t):
    if s not in range(6) or r not in range(12) or t not in range(6):
        raise ValueError("outside protocol")
    seed = 100000 + 1000*s + 10*r + t
    # Distinct streams for reference, allocation and measurement faults.
    truth, mix, fault = (Random(f"{seed}/{name}") for name in ("ticks", "mix", "fault"))
    weights = (520, 120, 160) if s == 2 and t >= 1 else (320, 320, 160)
    keys = [k for k, count in zip(CELLS, weights) for _ in range(count)]
    mix.shuffle(keys)
    switched = (s == 1 and t >= 1) or (s == 3 and t in (1, 2))
    rows = []
    for i, key in enumerate(keys):
        span = truth.randint(100, 300)
        ref = Reference(span, bytes([1])*span)
        p = .98 if key == ("10" if switched else "00") else .02
        error = fault.randint(-3, 3) if fault.random() < p else fault.choice((-12, 12))
        a = span + error
        b = a + fault.choice((-9, 9) if key[1] == "1" else (-2, 0, 2))
        context = int(key[0])
        if s == 4 and t >= 4:
            a, b = a + 12, b + 12
        if s == 5 and t >= 4:
            if i % 5 == 0:
                context, b = 1, a + 9
            elif i % 5 == 1:
                b = None
            elif i % 5 == 2:
                ref = Reference(span, None)
            elif i % 5 == 3:
                ref = Reference(span + 1, ref.pulses)
        rows.append(Capture((seed, i), Signals(context, a, b), ref))
    return Window(seed, tuple(rows))


def schedule(s, r):
    return tuple(window(s, r, t) for t in range(6))


@dataclass(frozen=True)
class Bin:
    good: int
    n: int

    @property
    def rate(self):
        return self.good / self.n

    def bounds(self):
        p, z = self.rate, 1.96
        center = p + z*z/(2*self.n)
        radius = z * sqrt((p*(1-p) + z*z/(4*self.n))/self.n)
        scale = 1 + z*z/self.n
        return (center - radius)/scale, (center + radius)/scale


def summarize(batch):
    n, good = Counter(), Counter()
    for row in batch.rows:
        k = cell(row.signals)
        y = label(row.signals, row.reference)
        if k not in CELLS or y is None:
            return None
        n[k] += 1
        good[k] += y
    if any(n[k] < MIN for k in CELLS):
        return None
    return {k: Bin(good[k], n[k]) for k in CELLS}


def verified(batch, s, r, t):
    # Closed fixture only. Regenerate the entire scheduled batch, including
    # IDs, observed values and independent references. No arbitrary imports.
    if batch is None or t not in range(4) or batch != window(s, r, t):
        return None
    return summarize(batch)


def drift(old, fresh):
    tv = sum(abs(old[k].n - fresh[k].n) for k in CELLS) / (2*N)
    changed = []
    for k in CELLS:
        a, b = old[k], fresh[k]
        lo, hi = a.bounds()
        lower, upper = b.bounds()
        if abs(a.rate - b.rate) >= .20 and (hi < lower or upper < lo):
            changed.append(k)
    return tv, changed


def predict(model, x, paired=False):
    """Only signals are visible. None means no decision, not a bad capture."""
    k = cell(x)
    if not model or k not in model or model[k].n < MIN:
        return None, None
    if paired:
        return k[1] == "0", float(k[1] == "0")
    lo, hi = model[k].bounds()
    return (True if lo > .90 else False if hi < .10 else None), model[k].rate


def score(model, rows, paired=False):
    return pooled_score(((model, row) for row in rows), paired)


def pooled_score(pairs, paired=False):
    counts = dict(total=0, decided=0, reliable=0, verified_yes=0, false_yes=0,
                  false_review=0, unverified=0, unverified_yes=0, scored=0,
                  unseen=0, missing=0, unsupported_decisions=0, no_label=0)
    errors, bias, support = Counter(), Counter(), Counter()
    for model, row in pairs:
        x = row.signals
        answer, p = predict(model, x, paired)
        y = label(x, row.reference)
        k = cell(x)
        counts["total"] += 1
        counts["decided"] += answer is not None
        counts["reliable"] += answer is True
        counts["missing"] += k is None
        counts["unseen"] += k == "11"
        counts["unsupported_decisions"] += k not in CELLS and answer is not None
        if y is None:
            counts["no_label"] += 1
            counts["unverified"] += answer is not None
            counts["unverified_yes"] += answer is True
            continue
        if answer is True:
            counts["verified_yes"] += 1
            counts["false_yes"] += not y
        counts["false_review"] += answer is False and y
        if p is not None:
            counts["scored"] += 1
            errors[k] += (p - y)**2
            bias[k, p] += p - y
            support[k] += 1
    n = counts["scored"]
    counts["abstain"] = counts["total"] - counts["decided"]
    counts["risk"] = (counts["false_yes"]/counts["verified_yes"]
                      if counts["verified_yes"] else None)
    counts["brier"] = sum(errors.values())/n if n else None
    counts["ece"] = sum(map(abs, bias.values()))/n if n else None
    counts["cell_brier"] = {k: errors[k]/support[k] for k in support}
    return counts


def improves(before, after):
    return (before["risk"] is not None and after["risk"] is not None
            and before["scored"] == after["scored"] == after["total"] == before["total"]
            and after["risk"] <= min(.05, before["risk"])
            and before["brier"] - after["brier"] >= .02
            and all(before[m] - after[m] <= .02*after["total"]
                    for m in ("reliable", "decided"))
            and all(k in after["cell_brier"] and k in before["cell_brier"]
                    and after["cell_brier"][k] <= before["cell_brier"][k] + .02
                    for k in CELLS))


@dataclass(frozen=True)
class Run:
    frozen: dict | None
    active: dict | None
    action: str
    composition_shift: bool = False
    label_shift: tuple = ()


def select(batches, s, r):
    if len(batches) != 4:
        raise ValueError("expected four pre-test windows")
    old, candidate, guard, monitor = (verified(w, s, r, t) for t, w in enumerate(batches))
    if not old or not candidate:
        return Run(old, None, "insufficient")
    tv, changed = drift(old, candidate)
    flags = tv > .15, tuple(changed)
    if not changed:
        return Run(old, old, "retain", *flags)
    for t, control in ((2, guard), (3, monitor)):
        if not control:
            return Run(old, None, "insufficient", *flags)
        rows = batches[t].rows
        before, after = score(old, rows), score(candidate, rows)
        if not improves(before, after):
            if before["risk"] is None or before["risk"] > .05:
                return Run(old, None, "unsafe", *flags)
            return Run(old, old, "reject" if t == 2 else "rollback", *flags)
    return Run(old, candidate, "replace", *flags)


def compare(runs, times):
    def pairs(active):
        for run, batches in runs:
            for t in times:
                for row in batches[t].rows:
                    yield (run.active if active else run.frozen), row
    return {method: pooled_score(pairs(method == "adaptive"), method == "paired")
            for method in ("frozen", "adaptive", "paired")}


def experiment(s):
    runs = []
    for r in range(12):
        batches = schedule(s, r)
        runs.append((select(batches[:4], s, r), batches))
    both = (4, 5)
    result = compare(runs, both)
    repeats = [compare([pair], both) for pair in runs]
    gains = [v["frozen"]["brier"] - v["adaptive"]["brier"]
             for v in repeats if v["adaptive"]["brier"] is not None]
    wins = sum(d >= .02 for d in gains)
    return dict(actions=dict(Counter(run.action for run, _ in runs)),
                composition_alarms=sum(run.composition_shift for run, _ in runs),
                conditional_alarms=sum(bool(run.label_shift) for run, _ in runs),
                held_out=result, by_time={t: compare(runs, [t]) for t in both},
                brier_gains=gains, wins=wins,
                primary_pass=(wins >= 10 and improves(result["frozen"], result["adaptive"])
                              if s == 1 else None))


def report():
    results = {name: experiment(s) for s, name in enumerate(SCENARIOS)}
    controls = (all(results[name]["actions"] == {"retain": 12} for name in ("stable", "mix"))
                and results["temporary"]["actions"] == {"rollback": 12}
                and all(v["unsupported_decisions"] == 0
                        for v in results["unsupported"]["held_out"].values()))
    return dict(protocol="quality-20261229", scenarios=results, controls_pass=controls,
                synthetic_pass=controls and results["persistent"]["primary_pass"])


if __name__ == "__main__":
    print(json.dumps(report(), indent=2, sort_keys=True, allow_nan=False))

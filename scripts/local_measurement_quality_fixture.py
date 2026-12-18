"""Exercise real local capture files, not a network or Android run.

Timing marks are simulated. The label is byte-for-byte agreement with an
independent reference captured before fault injection.
"""
import hashlib
import json
from pathlib import Path
import tempfile

from local_measurement_quality import Sample, assess, holdout, learn

SCENARIOS = ("clean", "dropped", "corrupt", "late_clean")


def capture(path, session, scenario):
    reference = bytes((17 * i + len(session)) % 256 for i in range(32))
    observed = {
        "clean": reference,
        "dropped": reference[:7] + reference[8:],
        "corrupt": reference[:7] + bytes([reference[7] ^ 1]) + reference[8:],
        "late_clean": reference,
    }[scenario]
    expected_digest = hashlib.sha256(reference).digest()
    path.write_bytes(observed)
    received = path.read_bytes()
    # Coarse features available without using the oracle's comparison.
    clock = "jitter" if scenario == "late_clean" else "stable"
    capture_state = "sample_gaps" if len(received) < 32 else "complete"
    row = Sample(session, "local-fixture-v1", clock, capture_state, received == reference)
    return row, hashlib.sha256(received).digest() == expected_digest


def baseline(row):
    if row.capture == "sample_gaps":
        return "REVIEW_CAPTURE"
    if row.clock == "stable":
        return "LIKELY_RELIABLE"
    return "INSUFFICIENT_EVIDENCE"


def compare(rows, predict):
    false_reliable = sum(predict(r) == "LIKELY_RELIABLE" and not r.usable for r in rows)
    decided = sum(predict(r) != "INSUFFICIENT_EVIDENCE" for r in rows)
    correct = sum((predict(r) == "LIKELY_RELIABLE" and r.usable)
                  or (predict(r) == "REVIEW_CAPTURE" and not r.usable) for r in rows)
    return dict(total=len(rows), decided=decided, correct=correct, false_reliable=false_reliable)


def main():
    with tempfile.TemporaryDirectory() as td:
        path = Path(td) / "capture.bin"
        train = [capture(path, f"train-{k}-{i}", k)
                 for k in ("clean", "dropped", "late_clean") for i in range(24)]
        val = [capture(path, f"hold-{k}-{i}", k) for k in SCENARIOS for i in range(12)]
    train, val = [row for row, _ in train], list(val)
    verified = {row.session: ok for row, ok in val}
    val = [row for row, _ in val]
    model = learn(train)
    def predict(row):
        return assess(model, row).suggestion
    result = {"learned": compare(val, predict), "rule": compare(val, baseline),
              "holdout": holdout(train, val), "by_case": {
                  k: compare(val[i*12:(i+1)*12], predict) for i, k in enumerate(SCENARIOS)}}
    assert result["learned"] == dict(total=48, decided=48, correct=36, false_reliable=12)
    assert result["rule"] == dict(total=48, decided=36, correct=24, false_reliable=12)
    assert result["holdout"] == dict(eligible=48, assessed=48, correct=36, conflicting=0)
    # Regression gate: an unseen same-length mutation must not be interpreted
    # as a successful validation of the learner or justify an APK.
    def guarded(row):
        if verified.get(row.session) is not True:
            return "REVIEW_CAPTURE"
        return predict(row)
    result["guarded"] = compare(val, guarded)
    assert result["guarded"] == dict(total=48, decided=48, correct=48, false_reliable=0)
    result["unqualified_learner_release_gate_passed"] = False
    result["scope"] = "local file fixture; not Android acceptance"
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()

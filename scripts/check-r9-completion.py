#!/usr/bin/env python3
"""Validate the canonical R9 register and check the agreed release conditions."""

import argparse
import csv
import json
import re
import sys
from collections import Counter
from fractions import Fraction
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
SPEC = DOCS / "updates/NE-R9-001-006/NetEvolve_R9_Consolidated_v1.6.1.md"
MASTER_PLAN = DOCS / "updates/NE-R10-001/NetEvolve_R10_Reconstruction_Master_Plan_v1.0.md"
REGISTER_FIELDS = ("Set", "ID", "Criterion", "RequiredEvidence", "implementationStatus",
                   "evidenceStatus", "Mapping", "EvidenceOrNext")
IMPLEMENTATION = {"COMPLETE", "PARTIAL", "NOT_IMPLEMENTED", "BLOCKED", "UNKNOWN"}
EVIDENCE = {"PASS", "FAIL", "BLOCKED", "NOT_RUN", "SKIPPED", "ABORTED"}
# Preserve approved top-level R10 contracts even if a row and its index entry are both removed.
R10_UI_BASE = {f"R10-UI-{index:02d}" for index in range(1, 9)}
UI_WEIGHTS = {"space": 25, "ergonomics": 25, "adaptive": 20, "access": 15, "consistency": 10, "state": 5}


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def read_table(name, fields, key):
    with (DOCS / name).open(encoding="utf-8", newline="") as stream:
        reader = csv.DictReader(stream, delimiter="\t")
        require(tuple(reader.fieldnames or ()) == fields, f"{name}: unexpected columns")
        rows = {}
        for row in reader:
            require(None not in row and None not in row.values(), f"{name}:{reader.line_num}: invalid column count")
            value = row[key]
            require(value and value not in rows, f"{name}:{reader.line_num}: empty or duplicate ID {value!r}")
            rows[value] = row
        return rows


def measure(rows, before):
    total = len(rows)
    implemented = Counter(row["implementationStatus"] for row in rows)
    evidence = Counter(row["evidenceStatus"] for row in rows)
    done = implemented["COMPLETE"]
    before_open = [row for row in rows if row["ID"] in before and before[row["ID"]]["implementationStatus"] != "COMPLETE"]
    return {
        "total": total,
        "implementation": dict(sorted(implemented.items())),
        "evidence": dict(sorted(evidence.items())),
        "complete": done,
        "verified": evidence["PASS"],
        "minimum": (80 * total + 99) // 100,
        "target": (99 * total + 99) // 100,
        "g0Backlog": len(before_open),
        "g0BacklogCompleted": sum(row["implementationStatus"] == "COMPLETE" for row in before_open),
        "newSinceG0": sum(row["ID"] not in before for row in rows),
    }


def ui_layout_gate(evidence_path):
    contract = read_table("R10_UI_GATE.tsv", ("Check", "Category", "Scope", "HardBlocker", "Acceptance"), "Check")
    require({row["Category"] for row in contract.values()} == UI_WEIGHTS.keys(), "UI gate category coverage")
    require(all(row["Scope"] in {"HOST", "DEVICE"} and row["HardBlocker"] in {"YES", "NO"}
                and row["Acceptance"].strip() for row in contract.values()), "Invalid UI gate contract")
    envelope = json.loads(evidence_path.read_text(encoding="utf-8")) if evidence_path else None
    commit, build, evidence = None, None, {}
    if envelope is not None:
        require(isinstance(envelope, dict) and envelope.get("revision") == 1, "Unsupported UI evidence schema")
        commit, build, evidence = envelope.get("commit"), envelope.get("versionCode"), envelope.get("checks")
        require(isinstance(commit, str) and re.fullmatch(r"[0-9a-f]{40}", commit) and type(build) is int and build > 0,
                "UI evidence requires exact APK source revision and build number")
        require(isinstance(evidence, dict) and evidence.keys() <= contract.keys(), "Unknown UI evidence check")
    counts = {category: Counter() for category in UI_WEIGHTS}
    pending, failed = [], []
    for key, rule in contract.items():
        item = evidence.get(key, {})
        require(isinstance(item, dict), f"{key}: invalid UI evidence")
        status = item.get("status", "NOT_RUN")
        hard = rule["HardBlocker"] == "YES"
        require(status in {"PASS", "FAIL", "BLOCKED", "NOT_RUN", "N/A"}, f"{key}: invalid UI status")
        if status in {"PASS", "FAIL"}:
            require(item.get("scope") == rule["Scope"] and bool(str(item.get("artifact") or "").strip()),
                    f"{key}: {rule['Scope']} artifact required for {status}")
        if status == "N/A":
            require(not hard and bool(str(item.get("reason") or "").strip()), f"{key}: N/A requires applicable justification")
        counts[rule["Category"]][status] += 1
        if status in {"BLOCKED", "NOT_RUN"}:
            pending.append(key)
        if status == "FAIL" and hard:
            failed.append(key)
    known = sum(count["PASS"] + count["FAIL"] for count in counts.values())
    applicable = sum(sum(count.values()) - count["N/A"] for count in counts.values())
    score = None
    if not pending and all(count["PASS"] + count["FAIL"] for count in counts.values()):
        score = sum(weight * Fraction(counts[category]["PASS"], counts[category]["PASS"] + counts[category]["FAIL"])
                    for category, weight in UI_WEIGHTS.items())
    status = "FAIL" if failed or (score is not None and score < 95) else (
        "PASS" if score is not None else ("PROVISIONAL" if known else "UNKNOWN"))
    return {"revision": 1, "commit": commit, "versionCode": build, "status": status,
            "score": round(float(score), 2) if score is not None else None, "target": 95,
            "coverage": {"tested": known, "applicable": applicable},
            "categories": {category: dict(count) for category, count in counts.items()},
            "pending": pending, "hardFailures": failed}


def master_summary(rows):
    total = len(rows)
    completed = sum(row["implementationStatus"] == "COMPLETE" for row in rows)
    accepted = sum(row["implementationStatus"] == "COMPLETE" and row["evidenceStatus"] == "PASS" for row in rows)
    return {"total": total, "complete": completed, "accepted": accepted,
            "implementationPercent": round(100 * completed / total, 2),
            "acceptancePercent": round(100 * accepted / total, 2), "closed": accepted == total,
            "pending": [row["ID"] for row in rows if row["evidenceStatus"] != "PASS"]}


def reconstruction(rows, historical):
    spec_rows = dict(re.findall(r"^\| (0[1-6]-(?:[ABC])?\d{2}) \| (.*?) \|", MASTER_PLAN.read_text(), re.MULTILINE))
    tasks = {f"{index:02d}": [] for index in range(1, 7)}
    expected = {f"01-{stage}{index:02d}" for stage, count in {"A": 12, "B": 5, "C": 7}.items()
                for index in range(1, count + 1)} | {
        f"{task:02d}-{index:02d}" for task, count in {2: 6, 3: 5, 4: 5, 5: 5, 6: 4}.items() for index in range(1, count + 1)}
    require(rows.keys() == spec_rows.keys() == expected, "Master Plan criterion IDs or denominators changed")
    for key, row in rows.items():
        task = key[:2]
        require(row["Set"] == f"MASTER_{task}" and row["Criterion"] == spec_rows[key] and row["RequiredEvidence"].strip(),
                f"{key}: master scope, text or required evidence is missing")
        if row["evidenceStatus"] == "PASS":
            require(row["implementationStatus"] == "COMPLETE", f"{key}: PASS requires COMPLETE")
        tasks[task].append(row)
    crosswalk = read_table("R10_SCOPE_MAPPING.tsv", ("HistoricalID", "Decision", "MasterCriteria", "Rationale"), "HistoricalID")
    require(crosswalk.keys() == historical.keys(), "Every historical row must retain an explicit Master Plan mapping")
    for key, row in crosswalk.items():
        decision = row["Decision"]
        targets = row["MasterCriteria"].split(",") if row["MasterCriteria"] else []
        require(decision in {"RETAINED", "MERGED", "SUPERSEDED", "VERIFIED_REGRESSION_ONLY", "ARCHIVED_OUT_OF_SCOPE"}
                and len(set(targets)) == len(targets) and set(targets) <= rows.keys() and row["Rationale"].strip()
                and bool(targets) == (decision != "ARCHIVED_OUT_OF_SCOPE"), f"{key}: invalid scope mapping")
    return {"functionalReadinessGate": master_summary([r for r in tasks["01"] if r["ID"].startswith("01-A")]),
            "tasks": {key: master_summary(value) for key, value in tasks.items()}}


def check(ui_evidence=None):
    registered = read_table("R9_ACCEPTANCE.tsv", REGISTER_FIELDS, "ID")
    master = {key: row for key, row in registered.items() if row["Set"].startswith("MASTER_")}
    current = {key: row for key, row in registered.items() if key not in master}
    original = read_table("R9_G0.tsv", REGISTER_FIELDS, "ID")
    aliases = read_table("R9_SUPERSESSION.tsv",
                         ("HistoricalId", "CountedIn", "Decision", "PreservedConditions", "NormativeSource"),
                         "HistoricalId")
    gates = read_table("R9_RELEASE_GATES.tsv", ("Gate", "Status", "EvidenceOrBlocker"), "Gate")
    additions = set(re.findall(r"^\| (R10-UI-\d{2}) \| P1 \|",
                               (ROOT / "REQUIREMENTS.md").read_text(encoding="utf-8"), re.MULTILINE))
    require(R10_UI_BASE <= additions, "Approved R10 UI-01 through UI-08 must remain registered")
    require(len(original) == 402 and set(current) == set(original) | additions,
            "The original 402 IDs and approved R10 additions must remain traceable")
    require(not (set(original) & additions) and all(current[key]["Set"] == "R10_P1" for key in additions),
            "Approved R10 additions must be distinct and counted once")
    core = {key for key, row in original.items() if row["Set"] == "CORE"}
    expected_core = set(re.findall(
        r"^\| (R[89]-(?:\d{3}|VIS|REL)-\d{2}) \|", SPEC.read_text(encoding="utf-8"), re.MULTILINE))
    require(len(expected_core) == 85 and core == expected_core == {key for key, row in current.items() if row["Set"] == "CORE"},
            "The original 85 core IDs must remain active")
    trace = {key for key, row in current.items() if row["Set"] == "TRACE_ONLY"}
    counted = set(current) - trace
    require(trace == set(aliases) and len(counted) == 397 + len(additions), "The canonical 397 and explicit supersessions must agree")
    for key, row in registered.items():
        require(row["Set"] in {"CORE", "HIST", "TRACE_ONLY", "R10_P1"} or key in master, f"{key}: invalid register set")
        require(row["Criterion"].strip() and row["Mapping"].strip() and row["EvidenceOrNext"].strip(),
                f"{key}: missing contract, mapping or evidence/next step")
        require(row["implementationStatus"] in IMPLEMENTATION and row["evidenceStatus"] in EVIDENCE,
                f"{key}: invalid implementation or evidence status")
        if key in current and row["evidenceStatus"] == "PASS":
            require(key in counted and row["implementationStatus"] == "COMPLETE", f"{key}: PASS requires COMPLETE")
    for key, row in aliases.items():
        targets = row["CountedIn"].split(";")
        require(len(set(targets)) == len(targets) and set(targets) <= counted, f"{key}: missing or chained supersession")
        require(row["Decision"] in {"SUPERSEDED", "DUPLICATE"} and row["PreservedConditions"].strip()
                and row["NormativeSource"].strip(), f"{key}: incomplete supersession evidence")
        require(current[key]["Mapping"] == f'{row["Decision"]} → {row["CountedIn"]}', f"{key}: conflicting mappings")
    require(list(gates) == [f"G{i}" for i in range(7)], "Expected G0–G6 in execution order")
    for key, row in gates.items():
        require(row["Status"] in {"PASS", "OPEN", "BLOCKED"} and row["EvidenceOrBlocker"].strip(), f"{key}: missing gate evidence")
    registries = {"core": measure([current[key] for key in sorted(core)], original),
                  "full": measure([current[key] for key in sorted(counted)], original)}
    minimum = all(row["complete"] >= row["minimum"] for row in registries.values())
    target = all(row["complete"] >= row["target"] for row in registries.values())
    open_gates = [key for key, row in gates.items() if row["Status"] != "PASS"]
    # Historical gates are kept as evidence. Current release criteria are those retained by the Master Plan.
    queue = reconstruction(master, current)
    ui = ui_layout_gate(ui_evidence)
    accepted = all(task["closed"] for task in queue["tasks"].values()) and ui["status"] == "PASS"
    return {"registries": registries, "supersededOrDuplicate": len(trace), "minimumMet": minimum,
            "targetMet": target, "openGates": open_gates, "masterPlan": queue, "uiLayoutGate": ui, "releaseAccepted": accepted}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--validate", action="store_true", help="check register consistency, allow development backlog (default)")
    mode.add_argument("--minimum", action="store_true", help="historical report: require 80%% implementation in the old registers")
    mode.add_argument("--task01", action="store_true", help="require all 24 reconstruction criteria to pass")
    mode.add_argument("--release", action="store_true", help="require proof for the retained Master Plan contracts and the UI gate")
    mode.add_argument("--ui-layout", action="store_true", help="require accepted UI evidence for a specific APK")
    parser.add_argument("--ui-evidence", type=Path, help="versioned UI evidence JSON from host and physical checks")
    args = parser.parse_args()
    try:
        result = check(args.ui_evidence)
    except (OSError, ValueError, csv.Error) as error:
        print(f"R9 registry: {error}", file=sys.stderr)
        return 2
    print(json.dumps(result, indent=2))
    if ((args.minimum and not result["minimumMet"]) or (args.release and not result["releaseAccepted"]) or
            (args.task01 and not result["masterPlan"]["tasks"]["01"]["closed"]) or
            (args.ui_layout and result["uiLayoutGate"]["status"] != "PASS")):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())

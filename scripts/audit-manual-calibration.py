#!/usr/bin/env python3
"""Read-only summary of a TestActivity JSON export; no network, scores or route attestation."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path

MAX_BYTES = 32 * 1024**2
OPTIONAL = {"morphe-extra", "morphe-support"}
TYPED = {"core", "images", "video"} | OPTIONAL
FAILURES = {"SOCKS", "CONNECT", "DNS", "TLS", "CERTIFICATE", "TIMEOUT", "HTTP_STATUS", "RESPONSE", "IO"}
STAGES = {"UNKNOWN", "WORKER_START", "LISTENER_TCP", "SOCKS_GREETING", "SOCKS_CONNECT",
          "DESTINATION_TLS", "DESTINATION_HTTP", "CLEANUP", "CONTEXT"}
CALIBRATION = [("https://www.youtube.com/embed/M7lc1UVf-VE", "core"),
               ("https://i.ytimg.com/vi/M7lc1UVf-VE/hqdefault.jpg", "images")]
CONTENT_OUTCOMES = {"INVALID_EXECUTION", "TRANSPORT_FAILURE", "HTTP_STATUS_REJECTED", "HTTP_RESPONSE_UNVERIFIED",
                    "HTTP_SAMPLE_ONLY", "CONTENT_NOT_VERIFIED", "CONTENT_PREFIX_VERIFIED", "CONTENT_SCHEMA_VERIFIED"}


def unique_object(items):
    obj = {}
    for key, value in items:
        if key in obj:
            raise ValueError("Duplicate JSON key")
        obj[key] = value
    return obj


def integer(value, low, high):
    return type(value) is int and low <= value <= high


def resource_key(row):
    if not isinstance(row, dict) or not all(isinstance(row.get(k), str) and row[k] for k in ("url", "category")):
        raise ValueError("Invalid resource identity")
    return row["url"], row["category"]


def summary(report):
    if not isinstance(report, dict) or not isinstance(report.get("plan"), dict):
        raise ValueError("Not a research JSON export")
    plan = report["plan"]
    commands = plan.get("manualCommands")
    if not isinstance(commands, list) or not 1 <= len(commands) <= 40 or not all(isinstance(c, str) for c in commands):
        raise ValueError("Not a manual research plan")
    profile = plan.get("profile")
    if not isinstance(profile, dict) or not integer(profile.get("repeats"), 1, 100) or not integer(profile.get("timeoutSeconds"), 1, 60):
        raise ValueError("Invalid manual profile")
    repeats = profile["repeats"]
    deadline = profile["timeoutSeconds"] * 1000
    resources = [resource_key(r) for r in plan.get("resources", [])]
    if not 1 <= len(resources) <= 200 or len(set(resources)) != len(resources) or len(resources) * repeats * len(commands) > 12000:
        raise ValueError("Invalid manual resource budget or duplicate targets")
    revision = plan.get("contentCalibrationRevision")
    context = plan.get("context") or {}
    calibration = type(revision) is int and revision == 1 and resources == CALIBRATION and context.get("selectedListIds") == ["youtube-content-calibration"] and plan.get("improve") is False
    if revision is not None and not calibration:
        raise ValueError("Unrecognized calibration scope")
    rows = report.get("measurements", [])
    if not isinstance(rows, list) or len(rows) > len(commands):
        raise ValueError("Invalid manual measurement count")
    seen = set()
    results = []
    for row in rows:
        if not isinstance(row, dict) or row.get("phase") != "MANUAL":
            raise ValueError("Unexpected measurement phase")
        generation = row.get("generation")
        if not integer(generation, 1, len(commands)) or generation in seen or row.get("command") != commands[generation - 1]:
            raise ValueError("Invalid or duplicated manual command slot")
        seen.add(generation)
        if row.get("profile") != profile:
            raise ValueError("Measurement profile mismatch")
        if row.get("expectedResources") is not None and [resource_key(r) for r in row["expectedResources"]] != resources:
            raise ValueError("Measurement resource scope mismatch")
        probes = row.get("probes")
        if not isinstance(probes, list) or len(probes) > len(resources) * repeats:
            raise ValueError("Invalid probe count")
        indexed = {r: [] for r in resources}
        slots = set()
        identity_fields = ("plannedOrdinal", "repeatOrdinal", "deadlineMs")
        has_identity = any(p.get(k) is not None for p in probes if isinstance(p, dict) for k in identity_fields)
        invalid = 0
        for probe in probes:
            key = resource_key(probe)
            if key not in indexed:
                raise ValueError("Unexpected resource in measurement")
            idx = resources.index(key)
            if has_identity:
                slot, rep = probe.get("plannedOrdinal"), probe.get("repeatOrdinal")
                if not integer(rep, 1, repeats) or slot != idx * repeats + rep or type(slot) is not int or slot in slots or probe.get("deadlineMs") != deadline:
                    raise ValueError("Probe identity mismatch or duplicate")
                slots.add(slot)
            status, failure, elapsed = probe.get("statusCode"), probe.get("failure"), probe.get("elapsedMs")
            if type(probe.get("success")) is not bool or not integer(elapsed, 0, 2**63 - 1) or (status is not None and not integer(status, 100, 599)) or (failure is not None and failure not in FAILURES):
                raise ValueError("Malformed probe outcome")
            if probe["success"] and (failure is not None or elapsed > deadline) or failure in {"IO", "SOCKS"}:
                invalid += 1
            content = probe.get("contentObservation")
            if content is not None and (not calibration or key != CALIBRATION[1] or not isinstance(content, dict) or content.get("contractId") != "youtube.thumbnail.jpeg-prefix.v1" or content.get("outcome") not in CONTENT_OUTCOMES):
                raise ValueError("Unexpected content observation")
            indexed[key].append(probe)
        complete = all(len(group) == repeats for group in indexed.values())
        def counts(group):
            return {"observed": len(group), "reportedSuccessful": sum(p["success"] for p in group),
                    "httpStatuses": dict(sorted(Counter(str(p["statusCode"]) for p in group if p.get("statusCode") is not None).items())),
                    "withoutStatus": sum(p.get("statusCode") is None for p in group),
                    "failureCounts": dict(Counter(p["failure"] for p in group if p.get("failure") is not None)),
                    "stageCounts": dict(Counter(p.get("pathStage") if p.get("pathStage") in STAGES else "UNKNOWN" for p in group)),
                    "contentOutcomes": dict(Counter(p["contentObservation"]["outcome"] for p in group if p.get("contentObservation") is not None))}
        version = row.get("scoringVersion")
        roles = {"mandatory": [], "optional": [], "unknown": []}
        details = []
        for ordinal, (key, group) in enumerate(indexed.items(), 1):
            role = ("optional" if key[1] in OPTIONAL else "mandatory") if integer(version, 3, 5) else "mandatory" if integer(version, 0, 2) else "unknown"
            roles[role].extend(group)
            details.append({"ordinal": ordinal, "category": key[1] if key[1] in TYPED else "custom", "role": role,
                            "planned": repeats, **counts(group)})
        results.append({"commandSlot": generation, "planned": len(resources) * repeats, "exactTrialIdentity": has_identity and complete,
                        "coverageComplete": complete, "executionIssuesObserved": invalid, "raw": counts(probes),
                        "roleCounts": {role: counts(group) for role, group in roles.items()}, "resources": details})
    return {"calibrationRevision": revision, "plannedCommandSlots": len(commands), "missingCommandSlots": sorted(set(range(1, len(commands) + 1)) - seen),
            "measurements": sorted(results, key=lambda x: x["commandSlot"]), "routeAttestation": False, "functionalScore": None,
            "interpretation": "Raw report counts only. Coverage and reported success do not establish strategy validity, route or service functionality."}


def read_report(path):
    with Path(path).open("rb") as stream:
        raw = stream.read(MAX_BYTES + 1)
    if len(raw) > MAX_BYTES:
        raise ValueError("Manual JSON exceeds audit size limit")
    result = summary(json.loads(raw, object_pairs_hook=unique_object))
    result["inputSha256"] = hashlib.sha256(raw).hexdigest()
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", help="NetEvolve-manual-*.json export")
    args = parser.parse_args()
    try:
        print(json.dumps(read_report(args.report), ensure_ascii=False, indent=2))
    except (ValueError, OSError, TypeError, KeyError) as error:
        parser.exit(1, f"Manual report rejected: {type(error).__name__}\n")


if __name__ == "__main__":
    main()

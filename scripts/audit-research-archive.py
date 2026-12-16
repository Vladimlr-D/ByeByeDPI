#!/usr/bin/env python3
"""Read-only audit of a NetEvolve diagnostics ZIP; no network or private URLs."""
import argparse
import collections
import hashlib
import json
import re
import zipfile

FIELDS = ("observed", "successful", "http400", "http404", "redirects", "otherHttp",
          "withoutHttpStatus", "socksFailures", "socksConnectDeadlines",
          "socksGreetingDeadlines", "destinationHostUnreachable")
SCOPES = ("screeningCoreResources", "screeningFullResources", "fullBatchResources", "terminalResources")
PUBLIC_REF = re.compile(r"(?:youtube|telegram|discord|instagram|speedtest|cloudflare)_universal-[1-9][0-9]{0,4}")


def deadline_timer_evidence(events):
    """Report retained timer rows only; missing and invalid observations are separate."""
    delays = collections.defaultdict(collections.Counter)
    rows = 0
    missing = 0
    invalid = 0
    for event in events:
        if event.get("kind") not in {"BATCH", "TERMINAL"}:
            continue
        for probe in event["details"].get("probes") or []:
            if probe.get("transportDetail") != "PROBE_DEADLINE":
                continue
            rows += 1
            timing = probe.get("executionTiming") or {}
            primary = timing.get("primaryDeadline") or {}
            budget = primary.get("requestedDelayMs")
            elapsed = primary.get("nanoElapsedMs")
            if budget is None or elapsed is None:
                missing += 1
            elif type(budget) is not int or type(elapsed) is not int or budget <= 0 or elapsed < 0:
                invalid += 1
            else:
                delays[budget][elapsed] += 1
    budgets = []
    for requested, matched in sorted(delays.items()):
        budgets.append({"requestedDelayMs": requested, "callbackRows": sum(matched.values()),
                        "minMonotonicElapsedMs": min(matched), "maxMonotonicElapsedMs": max(matched),
                        "maxElapsedMinusRequestedMs": max(matched) - requested})
    return {"scope": "RETAINED_PROBE_DEADLINE_ROWS_IN_SELECTED_SESSION",
            "deadlineRows": rows, "primaryCallbackMissingRows": missing,
            "primaryCallbackInvalidRows": invalid, "primaryCallbackByBudget": budgets,
            "interpretation": "Timer callback evidence only. Not a cause of the missing response or a count of independent tests."}


def _interval_ms(begin, end):
    return end - begin if type(begin) is int and type(end) is int and 0 <= begin <= end else None


def _callback_past_request_ms(schedule):
    schedule = schedule or {}
    budget, elapsed = schedule.get("requestedDelayMs"), schedule.get("nanoElapsedMs")
    if type(budget) is not int or type(elapsed) is not int or budget <= 0 or elapsed < 0:
        return None
    return elapsed - budget


def _observed_ms(value):
    return value if type(value) is int and value >= 0 else None


def _observed_difference_ms(first, second):
    a, b = _observed_ms(first), _observed_ms(second)
    return b - a if a is not None and b is not None else None


def _elapsed_minus_nano_ms(observation):
    elapsed = _interval_ms(observation.get("scheduledAtMs"), observation.get("callbackAtMs"))
    return _observed_difference_ms(observation.get("nanoElapsedMs"), elapsed)


def execution_overrun_evidence(events):
    """Separate timer ingress, execution, publication and caller dispatch for fault rows."""
    rows = []
    for event in events:
        kind = event.get("kind")
        if kind not in {"BATCH", "TERMINAL"}:
            continue
        for probe in event["details"].get("probes") or []:
            if probe.get("transportDetail") != "PROBE_EXECUTION_DEADLINE_OVERRUN":
                continue
            t = probe.get("executionTiming") or {}
            fired, handled = t.get("deadlineFiredMs"), t.get("deadlineHandledMs")
            published, delivered = t.get("resultPublishedMs"), t.get("deliveryStartedMs")
            primary, backup = t.get("primaryDeadline") or {}, t.get("backupDeadline") or {}
            rows.append({
                "eventKind": kind,
                "cpuSuspendSinceRunStartMs": _observed_ms(event["details"].get("cpuSuspendSinceRunStartMs")),
                "primaryToBackupScheduleMs": _interval_ms(primary.get("scheduledAtMs"), backup.get("scheduledAtMs")),
                "primaryToBackupCallbackMs": _observed_difference_ms(primary.get("callbackAtMs"), backup.get("callbackAtMs")),
                "primaryElapsedMinusNanoMs": _elapsed_minus_nano_ms(primary),
                "backupElapsedMinusNanoMs": _elapsed_minus_nano_ms(backup),
                "primaryCallbackPastRequestMs": _callback_past_request_ms(primary),
                "backupCallbackPastRequestMs": _callback_past_request_ms(backup),
                "callbackToHandlingMs": _interval_ms(fired, handled),
                "handlingToPublicationMs": _interval_ms(handled, published),
                "publicationToDeliveryMs": _interval_ms(published, delivered),
                "deliveryToCallerMs": _interval_ms(delivered, t.get("callerResumedMs")),
            })
    return {"scope": "RETAINED_EXECUTION_OVERRUN_ROWS_IN_SELECTED_SESSION",
            "overrunRows": len(rows), "timingRows": rows,
            "interpretation": "Observed timing segments only. Null is not zero. Millisecond clock differences can reflect rounding, and a small gap does not exclude a process or thread scheduling pause."}


def audit(path, build=None, session_id=None):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        if len(set(names)) != len(names) or sum(i.file_size for i in archive.infolist()) > 128 * 1024**2:
            raise ValueError("Duplicate names or archive exceeds audit size limit")
        if archive.testzip() is not None:
            raise ValueError("ZIP CRC failure")
        listed = set()
        for line in archive.read("SHA256SUMS.txt").decode("utf-8").splitlines():
            digest, name = line.split(maxsplit=1)
            if name in listed or hashlib.sha256(archive.read(name)).hexdigest() != digest.lower():
                raise ValueError("SHA256 mismatch or duplicate checksum entry")
            listed.add(name)
        if listed != set(names) - {"SHA256SUMS.txt"}:
            raise ValueError("Checksum coverage mismatch")
        manifest = json.loads(archive.read("manifest.json"))
        sessions = json.loads(archive.read("reliability/sessions.json"))
        selected = [s for s in sessions if s.get("origin") == "RESEARCH"
                    and (build is None or s.get("build", {}).get("versionCode") == build)
                    and (session_id is None or s.get("sessionId") == session_id)]
        if not selected:
            raise ValueError("No matching research session")
        session = max(selected, key=lambda s: (s.get("openedAt", ""), s.get("sessionId", "")))
        events = [row["event"] for row in map(json.loads, archive.read("timeline.jsonl").splitlines())
                  if row.get("sessionId") == session["sessionId"]]
    totals = session.get("researchTotals") or {}
    phases = totals.get("byPhase") or {}
    reported = sum(p.get("batchReportedProbes", 0) + p.get("terminalReportedProbes", 0)
                   for p in phases.values()) if phases else None
    failed_preflight = {e["details"].get("attemptId") for e in events if e.get("kind") == "PREFLIGHT"
                        and e["details"].get("decision") == "LOCAL_SOCKS_REJECTED"}
    control_only = sum(d["completed"] for e in events if e.get("kind") == "TERMINAL"
                       for d in [e["details"]] if d.get("attemptId") in failed_preflight
                       and d.get("reason") in {"LOCAL_CONTROL_FAILED", "LOCAL_CONTROL_HTTP_INTERRUPTED"}
                       and d.get("completed") == d.get("planned") == 1
                       and d.get("probes") == [] and d.get("omittedProbeRecords") == 0)
    sampled = collections.Counter(p.get("outcome", "UNKNOWN") for e in events
                                  if e.get("kind") in {"BATCH", "TERMINAL"}
                                  for p in e["details"].get("probes") or [])
    rows = {}
    for scope in SCOPES:
        for ordinal, data in (totals.get(scope) or {}).items():
            identity = data["identity"]
            ordinal = int(ordinal)
            if identity["ordinal"] != ordinal or not 1 <= ordinal <= 128:
                raise ValueError("Invalid resource identity")
            counts = {k: data.get(k, 0) for k in FIELDS}
            if any(type(v) is not int or v < 0 or v > counts["observed"] for v in counts.values()):
                raise ValueError("Invalid resource counts")
            if sum(counts[k] for k in ("http400", "http404", "redirects", "otherHttp", "withoutHttpStatus")) != counts["observed"]:
                raise ValueError("HTTP status partition mismatch")
            row = rows.setdefault(ordinal, {"ordinal": ordinal, "refs": set(), "roles": set(), "scopes": {}})
            ref = identity.get("catalogRef")
            if isinstance(ref, str) and PUBLIC_REF.fullmatch(ref):
                row["refs"].add(ref)
            role = identity.get("optionalForScoring")
            if type(role) is bool:
                row["roles"].add(role)
            row["scopes"][scope] = counts
    resources = []
    role_totals = {name: {"observed": 0, "successful": 0} for name in ("mandatory", "optional", "unknown")}
    for ordinal, row in sorted(rows.items()):
        counts = {k: sum(c[k] for c in row["scopes"].values()) for k in FIELDS}
        role = next(iter(row["roles"])) if len(row["roles"]) == 1 else None
        role_name = "optional" if role is True else "mandatory" if role is False else "unknown"
        for k in ("observed", "successful"):
            role_totals[role_name][k] += counts[k]
        resources.append({"ordinal": ordinal, "catalogRef": next(iter(row["refs"])) if len(row["refs"]) == 1 else None,
                          "optionalForScoring": role, "counts": counts, "scopes": row["scopes"]})
    tracked = sum(r["counts"]["observed"] for r in resources)
    return {"reportId": manifest["reportId"], "sessionId": session["sessionId"],
            "build": session["build"]["versionCode"], "eventCount": len(events),
            "journalOmissions": {k: session.get(k) for k in ("omittedEvents", "byteLimitOmissions")},
            "reportedBatchAndTerminal": reported, "identifiedControlOnlyTerminal": control_only,
            "reportedControlProbes": sum(p.get("controlReportedProbes") or 0 for p in phases.values())
            if any(p.get("controlReportedProbes") is not None for p in phases.values()) else None,
            "reportedInvalidControls": sum(p.get("controlReportedInvalid") or 0 for p in phases.values())
            if any(p.get("controlReportedInvalid") is not None for p in phases.values()) else None,
            "trackedTargetObservations": tracked if rows else None,
            "unclassifiedReportedAfterControlExclusion": reported - control_only - tracked if reported is not None and rows else None,
            "trackedRoleTotals": role_totals if rows else None, "sampledTargetOutcomes": dict(sampled),
            "deadlineTimerEvidence": deadline_timer_evidence(events),
            "executionOverrunEvidence": execution_overrun_evidence(events),
            "resources": resources, "interpretation": "Tracked raw observations, not accepted strategies; sampled rows are not exhaustive. Unknown or untracked data are not inferred."}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive")
    parser.add_argument("--build", type=int)
    parser.add_argument("--session")
    args = parser.parse_args()
    print(json.dumps(audit(args.archive, args.build, args.session), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()

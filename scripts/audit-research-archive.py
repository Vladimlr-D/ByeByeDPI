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


def obj(value):
    return value if isinstance(value, dict) else {}


def code(value, allowed):
    return value if isinstance(value, str) and value in allowed.split() else "UNKNOWN"


def identifier(value):
    return value if isinstance(value, str) and value.strip() else None


def number(value):
    return value if type(value) is int and 0 <= value < 2**63 else None


def control_count(events):
    # A missing key is never a join. Reused attempt keys are ambiguous.
    pending = {}
    count = 0
    for e in events:
        d = e["details"]
        key = identifier(d.get("attemptId"))
        if e.get("kind") == "ATTEMPT":
            pending.clear()
        if not key:
            continue
        if e.get("kind") == "PREFLIGHT" and d.get("decision") == "LOCAL_SOCKS_REJECTED":
            pending[key] = key not in pending
        if e.get("kind") == "TERMINAL":
            if (pending.get(key) and d.get("reason") in
                    ("LOCAL_CONTROL_FAILED", "LOCAL_CONTROL_HTTP_INTERRUPTED")
                    and d.get("completed") == d.get("planned") == 1
                    and d.get("probes") == [] and d.get("omittedProbeRecords") == 0):
                count += 1
            pending[key] = False
    return count


def deadline(sample):
    t = obj(sample.get("timing") or sample.get("executionTiming"))

    def offset(key):
        schedule = obj(t.get(key))
        if all(number(schedule.get(k)) is not None for k in ("requestedDelayMs", "nanoElapsedMs")):
            return _callback_past_request_ms(schedule)
        return None

    primary, backup = [offset(k)
                       for k in ("primaryDeadline", "backupDeadline")]
    # Descriptive bands only, never a change to the application's deadline.
    timer = "UNKNOWN"
    if primary is not None:
        if backup is not None and min(primary, backup) >= 100:
            timer = "BOTH_LATE"
        elif abs(primary) <= 10:
            timer = "PRIMARY_WITHIN_10_MS"
        else:
            timer = "OTHER_OFFSET"
    response = "UNKNOWN"
    if (number(sample.get("statusCode")) or 0) in range(100, 600) or number(sample.get("receivedBytes")):
        response = "DATA_OBSERVED"
    elif number(sample.get("receivedBytes")) == 0 and "statusCode" in sample and sample["statusCode"] is None:
        response = "NO_STATUS_ZERO_BYTES"
    if "transportDetail" in sample and "responseCode" in sample:
        if sample["responseCode"] is None:
            response = "NO_STATUS_BYTES_UNKNOWN"
        elif (number(sample["responseCode"]) or 0) in range(100, 600):
            response = "DATA_OBSERVED"
    return dict(timer=timer, primaryOffsetMs=primary, backupOffsetMs=backup,
                response=response, elapsedMs=number(sample.get("elapsedMs")),
                budgetMs=number(sample.get("deadlineMs")),
                reason=code(sample.get("reason") or sample.get("transportDetail"),
                            "PROBE_DEADLINE PROBE_EXECUTION_DEADLINE_OVERRUN"),
                stage=code(sample.get("pathStage") or sample.get("stage"),
                           "CONTEXT LISTENER_TCP SOCKS_GREETING SOCKS_CONNECT DESTINATION_TLS DESTINATION_HTTP"),
                directStep=code(sample.get("lastDirectStep"),
                                "NETWORK_BIND DNS_LOOKUP DNS_RESOLVED TCP_CONNECT TCP_CONNECTED"))


def local_evidence(local):
    return dict(
        shape=code(local.get("requestShape"), "TARGET_MISMATCH OTHER_TARGET_METHOD_VERSION OTHER"),
        target=code(local.get("mismatchTarget"), "DIFFERENT_CANONICAL_TOKEN NO_DIFFERENT_CANONICAL_TOKEN"),
        witness=code(local.get("mismatchWitness"), "EXACT ABSENT DIFFERENT_OR_MALFORMED DUPLICATE"),
        template=code(local.get("builtinTemplate"), "BUILTIN_HTTP_MATCH OTHER_SAME_LENGTH")
        if number(local.get("endpointRxBytes")) == 43 and local.get("requestShape") == "TARGET_MISMATCH" else "UNKNOWN",
        bytes=number(local.get("endpointRxBytes")), replyBytes=number(local.get("clientRxBytes")),
        readOrder=code(local.get("readOrder"), "BEFORE_WRITE_START_MARK AFTER_WRITE_RETURN_MARK ORDER_UNRESOLVED WRITE_START_NOT_OBSERVED"),
        written=code(local.get("writtenStartLine"), "EXACT METHOD_ONLY HTTP_VERSION_ONLY BOTH"),
        received=code(local.get("receivedStartLine"), "EXACT METHOD_ONLY HTTP_VERSION_ONLY BOTH"))


def stop_report(session, events, malformed):
    run = identifier(session.get("relatedRunId"))
    owner = identifier(session.get("ownerSegment"))
    ordered = sorted(events, key=lambda e: number(e.get("seq")) or 0)
    seq = [number(e.get("seq")) for e in ordered]
    times = [number(e.get("elapsedMs")) for e in ordered]
    valid = (None not in seq and 0 not in seq and len(set(seq)) == len(seq)
             and None not in times and times == sorted(times))
    scoped = [e for e in ordered if run and e["details"].get("runId") == run
              and (e.get("segmentId") is None or owner and e["segmentId"] == owner)]
    attempts = {}
    ordinal_count = 0
    trace = []
    samples = []
    for e in scoped if valid else []:
        d = e["details"]
        key = identifier(d.get("attemptId"))
        if e.get("kind") == "ATTEMPT":
            attempts.clear()
        if key and key not in attempts:
            ordinal_count += 1
            attempts[key] = ordinal_count
        ordinal = attempts.get(key)
        trace.append(dict(seq=e["seq"], elapsedMs=e["elapsedMs"], attempt=ordinal,
                          phase=code(d.get("phase"), "CONTROL SCREENING VALIDATION COMPARISON MANUAL"),
                          kind=code(e.get("kind"), "RUN_STATE ATTEMPT PREFLIGHT BATCH TERMINAL CLEANUP CHECKPOINT RECOVERY")))
        local = obj(d.get("localControl"))
        if e.get("kind") == "PREFLIGHT" and local.get("matched") is False:
            trace[-1]["local"] = local_evidence(local)
        probes = d.get("probes")
        if e.get("kind") in ("BATCH", "TERMINAL") and isinstance(probes, list):
            for p in probes:
                if obj(p).get("transportDetail") in ("PROBE_DEADLINE", "PROBE_EXECUTION_DEADLINE_OVERRUN"):
                    samples.append(dict(seq=e["seq"], attempt=ordinal, **deadline(p)))
    cps = [e for e in scoped if e.get("kind") == "CHECKPOINT"]
    cp = cps[0] if valid and len(cps) == 1 else {}
    d = cp.get("details", {})
    cp_attempt = next((r["attempt"] for r in trace if r["seq"] == cp.get("seq")), None)
    outcome = code(d.get("decision"), "TARGET MANUAL_COMPLETE TIME BUDGET RESPONSE_BUDGET EXHAUSTED STOPPED PAUSED NETWORK_CHANGED INFRASTRUCTURE INTERRUPTED MANUAL_PARTIAL")
    source = code(d.get("stage"), "CAUGHT_EXCEPTION REPORTED_OUTCOME NO_REPORTED_OUTCOME") if outcome == "INFRASTRUCTURE" else "UNKNOWN"
    missing = []
    closed = bool(identifier(session.get("closedAt")))
    if not closed:
        missing.extend(["SESSION_CLOSE", "CORRELATED_PROCESS_EXIT"])
    if not cp or outcome == "UNKNOWN":
        missing.append("UNAMBIGUOUS_CHECKPOINT")
    if not valid:
        missing.append("MONOTONIC_SEQUENCE")
    if not run:
        missing.append("RUN_ID")
    if any(e.get("segmentId") is None for e in scoped):
        missing.append("SEGMENT_BINDING")
    if outcome == "INFRASTRUCTURE" and source == "UNKNOWN":
        missing.append("OUTCOME_SOURCE")
    if not identifier(d.get("attemptId")):
        missing.append("CHECKPOINT_ATTEMPT")
    observation = dict(boundary="UNKNOWN", phase=code(d.get("phase"),
                       "SCREENING VALIDATION COMPARISON CONTROL MANUAL"),
                       faultStage=code(d.get("faultStage"), "WORKER_START LISTENER_TCP SOCKS_GREETING "
                                       "SOCKS_CONNECT DESTINATION_TLS DESTINATION_HTTP CLEANUP CONTEXT"))
    local = obj(d.get("localControl"))
    standard = obj(d.get("standardControl"))
    if local and standard:
        missing.append("UNAMBIGUOUS_CONTROL")
    elif (outcome == "INFRASTRUCTURE" and local.get("matched") is False
          and d.get("reason") == "LOCAL_CONTROL_FAILED"):
        observation.update(boundary="LOCAL_CONTROL", **local_evidence(local))
        missing.append("SENDER_TO_RECEIVER_CORRELATION")
    elif source == "CAUGHT_EXCEPTION" and standard:
        observation.update(boundary=code(standard.get("boundary"), "BEFORE AFTER"),
                           path=code(standard.get("path"), "DIRECT WORKER"),
                           phase=code(standard.get("phase"), "SCREENING VALIDATION COMPARISON CONTROL MANUAL"))
        for key in ("initial", "retry"):
            if key == "initial" or standard.get(key) is not None:
                row = deadline(obj(standard.get(key)))
                observation[key] = row
                for field in ("timer", "response", "stage", "reason"):
                    if row[field] == "UNKNOWN":
                        missing.append(key.upper()+"_"+field.upper())
                if row["timer"] == "BOTH_LATE":
                    missing.append("SCHEDULER_TRACE")
        missing.append("INDEPENDENT_PEER_OBSERVATION")
    elif source == "CAUGHT_EXCEPTION" and d.get("reason") == "SOCKS_BATCH":
        completed = number(d.get("faultCompleted"))
        invalid = number(d.get("faultInvalid"))
        if completed is None or invalid is None or invalid > completed:
            invalid = None
        stage = observation["faultStage"]
        failed = number(obj(d.get("stageCounts")).get(stage))
        if stage == "UNKNOWN" or failed is None or invalid is None or failed > invalid:
            failed = None
            missing.append("FAULT_STAGE_COUNTS")
        codes = d.get("replyCodes")
        replies = None
        if isinstance(codes, dict) and all(number(n) is not None for n in codes.values()):
            total = sum(codes.values())
            if completed is not None and total <= completed:
                replies = total
        if replies is None:
            missing.append("PROTOCOL_REPLY_COUNTS")
        elif replies == 0:
            missing.append("INDEPENDENT_PEER_OBSERVATION")
        timing = obj(d.get("batchTiming"))
        count = number(timing.get("count"))
        low, high = timing.get("minOffsetMs"), timing.get("maxOffsetMs")
        if not (identifier(d.get("attemptId")) and completed and count and count <= completed
                and type(low) is int and type(high) is int and -2**63 <= low <= high < 2**63):
            count = low = high = None
        if count is None or count != completed:
            missing.append("PRIMARY_TIMER_COVERAGE")
        observation.update(boundary="SOCKS_BATCH", faultPlanned=number(d.get("faultPlanned")),
                           faultCompleted=completed, faultInvalid=invalid, stageFailures=failed,
                           protocolReplies=replies, primaryTimerCount=count, minOffsetMs=low, maxOffsetMs=high,
                           response="UNKNOWN" if replies is None else
                           "NO_PROTOCOL_REPLY" if replies == 0 else "PROTOCOL_REPLY_OBSERVED")
    elif outcome == "INFRASTRUCTURE":
        if d.get("reason") in ("LOCAL_CONTROL_FAILED", "SOCKS_BATCH", "LOCAL_CONTROL_HTTP_INTERRUPTED"):
            observation["boundary"] = d["reason"]
        missing.append("CHECKPOINT_CONTROL_OR_PROBE")
    next_seq = number(session.get("nextSeq"))
    gaps = next_seq-1-len(seq) if valid and next_seq and next_seq > max(seq, default=0) else None
    if gaps != 0 or malformed or session.get("omittedEvents") != 0 or session.get("byteLimitOmissions") != 0:
        missing.append("FULL_TIMELINE")
    cause = "SOCKS_BATCH" if observation["boundary"] == "SOCKS_BATCH" and source == "CAUGHT_EXCEPTION" else "UNKNOWN"
    if observation["boundary"] == "LOCAL_CONTROL" and observation["shape"] != "UNKNOWN":
        cause = "LOCAL_REQUEST_REJECTED"
    elif observation["boundary"] in ("BEFORE", "AFTER") and observation.get("path") in ("DIRECT", "WORKER"):
        final = observation.get("retry", observation["initial"])
        if final["reason"] == "PROBE_DEADLINE" and not standard.get("retryWithoutProbeReason"):
            cause = "CONTROL_DEADLINE"
    if observation["boundary"] == "UNKNOWN" and outcome == "INFRASTRUCTURE":
        missing.append("EXACT_BOUNDARY")
    if observation["phase"] == "UNKNOWN":
        missing.append("PHASE")
    if any(row["timer"] == "BOTH_LATE" for row in samples):
        missing.append("SCHEDULER_TRACE")
    if samples and any(row["response"] != "DATA_OBSERVED" for row in samples):
        missing.append("PROBE_RESPONSE_BYTES")
    return dict(schema=1, journalSchema=number(session.get("schemaVersion")),
                build=number(obj(session.get("build")).get("versionCode")),
                coverage=dict(events=len(events), malformed=malformed, missingSlots=gaps,
                              omitted=number(session.get("omittedEvents")), byteLimit=number(session.get("byteLimitOmissions")),
                              outsideRun=len(events)-len(scoped), monotonic=valid),
                closed=closed, checkpointSeq=cp.get("seq"), attempt=cp_attempt,
                outcome=outcome, source=source, reason=code(d.get("reason"), "LOCAL_CONTROL_FAILED LOCAL_CONTROL_HTTP_INTERRUPTED SOCKS_BATCH"),
                completed=number(d.get("completed")), saved=d.get("checkpointSaved") if type(d.get("checkpointSaved")) is bool else None,
                observation=observation, confirmedDecisionCause=cause, rootCause="UNKNOWN", missing=sorted(set(missing)),
                contextOnly=samples, sequence=trace), scoped if valid else []


def audit(path, build=None, session_id=None, stop_only=False):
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
        selected = [s for s in sessions if obj(s).get("origin") == "RESEARCH"
                    and (build is None or obj(s.get("build")).get("versionCode") == build)
                    and (session_id is None or s.get("sessionId") == session_id)]
        if not selected:
            raise ValueError("No matching research session")
        session = max(selected, key=lambda s: (identifier(s.get("openedAt")) or "", identifier(s.get("sessionId")) or ""))
        sid = identifier(session.get("sessionId"))
        if not sid or sum(obj(s).get("sessionId") == sid for s in sessions) != 1:
            raise ValueError("Ambiguous session")
        events = []
        malformed = 0
        if "timeline.jsonl" in names:
            for line in archive.read("timeline.jsonl").splitlines():
                try:
                    row = obj(json.loads(line))
                except (ValueError, RecursionError):
                    malformed += 1
                    continue
                if not identifier(row.get("sessionId")):
                    malformed += 1
                elif row["sessionId"] == sid:
                    e = obj(row.get("event"))
                    if isinstance(e.get("details"), dict):
                        events.append(e)
                    else:
                        malformed += 1
        else:
            malformed += 1
        exits = "NOT_INCLUDED"
        if "reliability/process-exits.json" in names:
            try:
                history = obj(json.loads(archive.read("reliability/process-exits.json")))
                records = history.get("records")
                if history.get("status") == "ANDROID_HISTORY" and isinstance(records, list):
                    # DiagnosticSessions.owner and ReliabilityRuntime.segment are
                    # independently generated. PID/time cannot bridge that gap.
                    exits = "UNLINKED_HISTORY" if records else "EMPTY_HISTORY"
                else:
                    exits = "UNAVAILABLE"
            except (ValueError, RecursionError):
                exits = "UNREADABLE"
    stop, scoped = stop_report(session, events, malformed)
    stop["processExitContext"] = exits
    if stop_only:
        return stop
    totals = session.get("researchTotals") or {}
    phases = totals.get("byPhase") or {}
    reported = sum(p.get("batchReportedProbes", 0) + p.get("terminalReportedProbes", 0)
                   for p in phases.values()) if phases else None
    control_only = control_count(scoped)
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
    return {"stopAnalysis": stop, "reportId": manifest["reportId"], "sessionId": session["sessionId"],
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
    parser.add_argument("--stop", choices=("json", "text"), help="Only bounded stop evidence")
    args = parser.parse_args()
    if args.stop:
        try:
            report = audit(args.archive, args.build, args.session, stop_only=True)
        except (ValueError, KeyError, TypeError, OSError, zipfile.BadZipFile, RuntimeError):
            parser.error("Cannot verify archive or select research session")
        if args.stop == "json":
            print(json.dumps(report, indent=2))
        else:
            print("Завершение по журналу", report["outcome"], "· источник", report["source"])
            print("Наблюдение", report["observation"]["boundary"], "· первопричина", report["rootCause"])
            print("Недостающие сигналы", ", ".join(report["missing"]) or "—")
            print("Основание решения", report["confirmedDecisionCause"], "· замеры", report["completed"],
                  "· сохранение", report["saved"])
            for key in ("initial", "retry"):
                row = report["observation"].get(key)
                if row:
                    print(key, report["observation"]["path"], row["stage"], row["timer"], row["response"])
            print("Контекст, без привязки к причине завершения")
            for event in report["sequence"]:
                if "local" in event:
                    print(event["seq"], event["attempt"], json.dumps(event["local"]))
            for row in report["contextOnly"]:
                print(row["seq"], row["attempt"], row["stage"], row["timer"], row["response"])
            for key in ("build", "journalSchema", "coverage", "processExitContext", "closed", "checkpointSeq", "attempt", "reason", "observation"):
                print(key, "=", json.dumps(report[key]))
        return
    print(json.dumps(audit(args.archive, args.build, args.session), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()

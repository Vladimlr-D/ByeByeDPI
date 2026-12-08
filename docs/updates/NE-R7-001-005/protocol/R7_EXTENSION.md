# R7 — дополнение к протоколу R6 v1

Основной контракт и три схемы находятся в неизменённом history/R6. Сохранить импорт исторических v1 и исходные stable IDs. Не добавлять поля в strict schema без versioned migration/совместимого расширения; для новых полей отчёта допустим отдельный versioned payload с hash в manifest либо новая schema version с reader v1/v2. Codex выбирает и документирует механизм, поставляет схемы, actual registry, migration tests и examples. Ниже требования к семантике, не существующие IDs.

## Identity & correlation
scenarioId/revision/stepId/action/actionVersion/testId/testVersion стабильны; runId/sessionId/attemptId/eventId уникальны для фактического запуска; probeId/workerId/candidateId/contextId correlate. Original hash = исходные байты, representation hash = экспортная redacted копия, effective plan hash = реальные выбранные действия/лимиты. В обычном безопасном случае оригинал byte-exact. Privacy alias только при необходимости, с явной отметкой и stable mapping для сравнения; legacy 1829 не переписывать. Report/plan/timeline/CSV reference integrity. Отчёт не изменяется после экспорта; очищенные исходные диагностические данные отмечаются в новом отчёте.

## Diagnostic session envelope
sessionId, scope (normal/benchmark), build/version, openedAt/closedAt UTC, monotonicSegment, state, relatedRunId nullable, contexts, start/end snapshot, redaction/cleanup/truncation records; per event category, source, UTC/elapsed, ids, type, sanitized payload, seq. Writer routes by originating operation not current UI. Archive session separate; clear scope explicit; protected evidence immutable; unknown historical build distinct. Define severity/event types and retention, document schema. No sensitive traffic content. Missing fields with reason, no zero substitution.

## Capability expansion priorities
Implement via registered typed operations, finite budgets, independent oracle and real production adapter. Names below are semantic groups; new exact action IDs agreed in repo/actual export, not generated scripts at this point. Preserve old compatible operations; distinguish supported implementation vs runtime readiness. Every action registers levels, safety, leaf IDs, dependencies, limits, valid fixture IDs and evidence links. No arbitrary host/URL commands, no scripts, no code, no production writes. Live target selection via approved local profile/catalog, read-only snapshot with consent. If unavailable, BLOCKED with reason.

| Group | BT | Evidence |
|---|---|---|
| Active route and monitor collection (existing IDs) | 02/08 | LIVE verified route, raw measurements, actual config and comparable profile |
| External one-worker control | 03 | INTEGRATION controlled + LIVE, per probe correlation, no cross-worker/VPN loops |
| Engine lifecycle and research runs |04–06/12| FIXTURE scheduler + INTEGRATION real isolated pipeline + bounded LIVE; original vs candidate |
| Memory protection, learning, import/merge |07/15| INTEGRATION real test repo + negative guards, equal budgets and frozen snapshots |
| DNS transport and whitelist |09/10| actual transport + raw stages, positive/negative fixture; unsupported DoQ remains debt |
| Library/data/guide |11| real handlers, UI/developer evidence, migration |
| Performance and scaling |13/14| baseline/repeated samples/recovery, proven isolation each level; separate local and live |
| Report, regressions, history, coverage |01/01B/16| schema/hash/IDs/evidence, intentional negative, all statuses, partial and resume |

Retain budgets of R6; effective limits shown before start. Actual total network counters include local and external, declared payload vs wire and TX/RX scope. No invented measured traffic, device fields or stack. Report contains no personal identifiers, raw credentials or content. Manual Morphe step is not live QoE. Provide validated scenarios only after actual registry exists. BT01/BT01B originals in evidence are immutable; copy for execution without modification or versioned successor with traceable changes. BT01B expected BLOCKED is contextual, use controlled prerequisite negative test once route supported.

## INC-R6-0533: дополнительные evidence/fixture requirements
Не новые исполняемые action IDs: BT03/04/05/12 должны покрыть production one-worker preflight, stage classification, контролируемые 0/12, 1/12, persistent error, route loss, checkpoint/retry/cleanup, короткий multi-batch live и отдельный bounded soak на устройстве. Структурированное событие terminal failure с reason, window counts и denominators, provenance, source, phase, classified result, worker/process instance correlation, retry history, checkpoint and cleanup status; missing/unknown reasons обязательны. Safe report versioning, schema validation, no secrets. Не подменять реальные сетевые результаты fixture. Точный контракт — INC_R6_0533.md и TZ §5.1.

# Baseline 1829 — факты, доказательства и открытые вопросы

08.12.2026. В `evidence/` оригинальные BT01, BT01B, ZIP, два registry, скриншоты R5/R6, R5 diagnostic ZIP. SHA256 и схемы проверены локально при подготовке пакета; это не запуск Android и не аудит кода.

## Сборка и статус
Оба реестра содержат versionCode 1829, versionName 1.8.2-netevolve-r6, commit f2a885115c4a7d8a9ba0275045ce67db1e708a23, APK hash f4db88f9064f8c1e4170960824483e572b3f02c972b28d7b77b6b2212b417aa3, core ba53229, scoring 2, memory 1, registry 1.0.0. APK bytes и HEAD не предоставлены. Скриншот Codex 05:02: 91 automated tests, standard Robolectric 8/8, regression 4/4, negative control FAIL, 14 confirmed/42 in progress/6 blocked из 62. Нет фактической построчной матрицы — извлечь из репозитория, не реконструировать статусы по агрегату. Скрины физического устройства 05:05/05:09 подтверждают entry, DBY2-L09/API31, Wi-Fi/VPN off, импорт и вывод 9/9. Обновление с полным сохранением всех данных не доказано. UI проще R6 HTML, точную визуальную приёмку провести по контракту.

## BT01 — Foundation
Run c7f737d7-b67a-430b-abfc-6da7e8a47419, UTC 02:09:29.612–02:09:31.861. 9 PASS, 0 остальных. ZIP 12844 bytes, 12 entries, 11/11 checksum; manifest/file hash/size, original scenario hash, effective plan hash, schema и projection совпали. Monotonic duration 2281 ms (wall 2249 ms, разные scopes/clock); CPU 3098 ms app process all threads, Java heap 15635056 bytes, PSS 181006 KiB, thermal status 0 (NONE). Это одно измерение, не доказательство отсутствия утечек/нагрева. 

| Original step | Test | Level | ms | Scope |
|---|---|---|---:|---|
| BT01-T01 | benchmark.isolation.v1 | INTEGRATION |78| private scratch write/read/delete, не весь production |
| BT01-T02 | scoring.mixed.v1 | FIXTURE |72| 5 resources ×3: success counts 3,2,1,0,3; 9/15, 2/5 stable, 4/5 available; nearest rank sorted 10..90ms step10 => 50/90 |
| BT01-T03 | scoring.invalid.v1 | FIXTURE |64| null estimates; learningEligible=false |
| BT01-T04 | whitelist.clear.v1 | FIXTURE |70| A24/32 B24/33 C47/55; not_detected, synthetic, no live proof |
| BT01-T05 | memory.rollback.v1 | INTEGRATION |138| isolated test DB/one supplied observation; no proof all nine knowledge types or production unchanged |
| BT01-T06 | dns.statistics.v1 | FIXTURE |114| 10,90ms successes, timeout3000, warmup1; no transport proof |
| BT01-T07 | engine.parser.v1 | FIXTURE |107| control args, no socket opened; not full grammar coverage |
| BT01-T08 | engine.listener.loopback.v1 | INTEGRATION |595| worker PID23848, local HTTP200/27ms, one probe, endpoint payload241 and inspected response84 bytes, timeout3000; no external route proof |
| BT01-T09 | benchmark.report.v1 | INTEGRATION |185| partial report fixture/hashes; not full process death proof |

## BT01B — Capability Guard
Run a68aea65-3164-4942-920b-01516a8dcd34, UTC 02:14:28.298–02:14:28.718; monotonic 441ms, ZIP7945 bytes, 11 entries, 10/10 checksums. Original BT01B-T01 monitor.verify_route BLOCKED VERIFIED_ACTIVE_ROUTE_REQUIRED, T02 scoring fixture BLOCKED PREREQUISITE_NOT_PASSED, attempts empty for both, T03 report PASS149ms. Counts/projection and schemas validated. Correct behavior of guard, not 3 functional passes. If route becomes available, use controlled unavailable prerequisite to test guard independently; retain this scenario as historical evidence.

## BT-D01–06
D01 original scenarioId BT01-1829-foundation replaced by scenario-2efac40cbc4f3a08; BT01B similarly. Original steps BT01-T01..09 → step-1..9, BT01B-T01..03 → step-1..3. Original hashes correct, exported redacted representation hashes correct. BT01 report limit 41943040→4194304 bytes. Fix identity and split original vs effective plan; privacy preserved. D02 timeline start/preflight/attempt/result primarily, engine/memory events omitted with reasons; require correlation and richer operations. D03 manifest `RAW_STACKS_EXCLUDED_FOR_PRIVACY`, no proof actual new exception occurred; scrub if available. D04 traffic metric null NO_NETWORK_ACTIONS despite local probe and payload evidence; not wire counter. D05 scratch sentinel not comprehensive protected data proof. D06 manifest lacks device details, live context not present in fixture report. All map to NE-R7-005 and R6 original criteria; no double counting.

## Capability limits and test programme
Registry byte-identical across two exports. 12 listed actions; 9 supported: scoring.verify_fixture (2 fixtures), whitelist.verify_fixture, benchmark.verify_isolation, benchmark.verify_report, memory.verify_rollback, dns.verify_statistics, engine.verify_parser, engine.verify_listener (local-control only), manual.morphe_observe (manual). 3 unsupported: monitor.verify_route VERIFIED_ACTIVE_ROUTE_REQUIRED; monitor.collect ISOLATED_MONITOR_ADAPTER_UNAVAILABLE; dns.verify_doq DOQ_TRANSPORT_UNAVAILABLE. Second file was sent after instruction to activate VPN; registry itself does not prove VPN actually active or route verified. No declared full engine lifecycle, multiworker or memory learning action. BT02 paired monitoring blocked by capability. BT03 local part pass, external untested. BT04–16 require implementation or further manual/developer tests. Keep IDs BT01, BT01B, BT02 Scoring, BT03 route, BT04 integrity, BT05 improvement, BT06 creation, BT07 memory, BT08 monitor, BT09 DNS, BT10 whitelist, BT11 library/data, BT12 stability/recovery, BT13 performance, BT14 scaling, BT15 experience, BT16 regression. Use actual exported registry for new scripts. Do not treat 9/12 as coverage of app.

## R5 historical evidence
Screenshot 04:41 improvement: Wi-Fi YouTube Morphe, 1:15:16, 9 generations, 47 strategies, 1740 probes, one executor, no confirmed candidate, best absent, goal90, ∞ time, repeated check. R5 diagnostic archive summary after stop: 47/1850, STOPPED, 46 journal events, 9 fatal markers (5 NetworkOnMainThreadException, 4 IllegalFormatConversionException), all dated 07.12, no build attribution; do not assert 9 new R5 crashes. Missing candidate/route details. Reason for one executor unknown. No evidence that research failed or memory changed. Need live and bounded research tests. Original R5 monitoring 3/66 and whitelist 95 vs119 stored in R6 knowledge history, not new results.

# INC-R6-0533 — завершение исследования по инфраструктурной ошибке
Дата наблюдения: 08.12.2026, 05:33 по часам устройства (UTC offset не подтверждён). Ревизия пакета R7.1, не новый раунд R8. Уточнение утверждённых NE-R7-001/002/004/005 и NE-R6-001. Приоритет P0 для достоверности и работоспособности тракта.

## Доказательства
- Скриншот: улучшение стратегии, Wi-Fi, YouTube Morphe, список YouTube, цель 90%, лимит времени ∞, профиль Авто; время 1:25:10 (5110 с), поколение 11, 57 проверенных стратегий, 2146 проб, 0 активных воркеров на момент завершения. Лучшая стабильность «—», подтверждённых кандидатов нет, дубликаты/резерв «—», горизонтальная линия графика без подтверждённых данных. Исходные аргументы `-d1 -s6+s -s15+s -s20+s -s30+s`. Статус «Ошибка тестового тракта», строка `Isolated worker SOCKS protocol failures: 1/12 probes`.
- ZIP: 711 байт, два файла, CRC проверен. summary.txt: version=1.8.2-netevolve-r6-debug, android_api=31, connection=Halted, mode=VPN, transport=wifi, validated=true, test_running=false, test_stopping=false, research_outcome=INFRASTRUCTURE, research_candidates=57, research_probes=2146. В summary нет versionCode, commit, runId, actual route; точная связь с APK 1829 и предыдущим run не доказана. validated=true не подтверждает маршрут каждой пробы. 0 активных исполнителей после завершения не доказывает ошибку планировщика.
- journal.txt: 2283 байта, events=46, 9 FATAL EXCEPTION от 07.12, пять NetworkOnMainThreadException, четыре IllegalFormatConversionException. Побайтно совпадает с R5 `netevolve-diagnostic-report (1).zip`. SHA256 journal: ecc6b2a1d80e4fca959a807b67dc1b71170f1fa4dc0fac6bebb205312ad272ea. Нет событий текущего SOCKS-сбоя, стека, стадий, причины или доказательств нового вылета.
- SHA256 оригинального ZIP: 33eab4a8889d2174a9317df97b5ccf3724f58e2051d68233d18a67dc02dc48b2. SHA256 скриншота: a8093a16e3ab39b1839eb1ed758d275b864e74441f44fc36bae4d94e36214a86. Оригиналы в evidence.

## Интерпретация и ограничения
1/12 = 8,33% ошибок указанной группы, не доля всех 2146 проб и не доказательство 11 успешных проб. Неизвестны правило остановки, точный знаменатель, валидность остальных результатов, наличие подтверждённой оценки исходной стратегии, фактическое состояние Memory и причины отсутствия кандидатов. 57/2146 — счётчики интерфейса/summary, не доказательство полезных измерений. Сравнение R5 (47/1850 STOPPED) и R6 (57/2146 INFRASTRUCTURE) не доказывает продолжение того же checkpoint. Не считать гипотезу о нативном процессе, SOCKS handshake, lifecycle, маршрутизации, конкурентном закрытии сокетов или пороге ошибок установленной причиной. BT01 подтверждает только единичный локальный HTTP через отдельный процесс; не доказывает продолжительную работу или внешний маршрут. Отсутствие улучшения не является дефектом само по себе; недоказанный baseline и недиагностированный останов требуют исправления.

Обязательные уточнения: `INC_R6_0533.md`, TZ §5.1. Не заменять результаты BT01/BT01B.

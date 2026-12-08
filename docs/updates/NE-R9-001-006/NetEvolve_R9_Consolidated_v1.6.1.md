# NetEvolve R9 — Stability & Reliability

**База знаний v1.6.1 · 08.12.2026 · R9 открыт для правок.** Технический норматив и рабочий backlog, подготовленные по поручению владельца. Стабильность приложения — первоочередная задача, затем завершение всех незакрытых обязательств R8 и R1–R7.1. R8 закрыт для сбора требований, но не принят. Последняя наблюдаемая сборка 1831, не гарантированно текущий HEAD. Никаких изменений кода/APK при подготовке этого файла не выполнено.

## 0. Задание Codex и обязательный порядок

Работай в текущем репозитории и продолжай существующие R8_PROGRESS/RESUME, матрицы и тесты. Не начинай проект заново, не сбрасывай пользовательские данные и не откатывай чужие изменения. Сначала сверить actual HEAD, ветку, package/signature, текущий versionCode, schemas, actual test results, исходную построчную матрицу R8 (70 строк), R7.1 (61), R6 (62) и historical R4/R5 (162 записи до supersession). Не складывать эти числа как уникальные задачи. На скриншоте Codex от 09:30 сообщается 2/70 полностью подтверждённых; какие именно — неизвестно. В предоставленных файлах и поиске доступных источников индивидуальная матрица 1831 не найдена. Поэтому все 70 ID сохранены в §5, статус приоритизации основан на доступных доказательствах, а не выдуманных PASS. Сохрани реально доказанные результаты, переоткрой противоречащие новой физической проверке и реализуй все оставшиеся требования по исходному нормативу. Не переписывай доказанно работающие функции без причины.

Обязательное решение владельца: сначала безотказная работа системы, затем оставшийся функционал. Стабильность означает отсутствие известных воспроизводимых аварий в проверяемых сценариях, корректное восстановление, сохранность данных, измеренную нагрузку и прозрачные ограничения, а не обещание 100% отсутствия будущих ошибок. Не подменять исправление исключений blanket catch, скрытием кнопок, очисткой данных, увеличением порогов или принудительным перезапуском. Не добавлять новых пользовательских функций вне согласованных R1–R9. Сохранить утверждённые визуальные эталоны R5/R6/R7, пять вкладок, RU/EN, dark/light/system, обе ориентации phone/tablet. N.A.E. = NetEvolve Adaptive Engine; не «N.A.E. Engine».

### 0.1. Обязательный контракт завершения R9 — Completion Gate (решение владельца)

**Минимальный порог реализации — 80%; целевой — не менее 99%, предпочтительно 100%.** Это условие выполнения всего согласованного объёма, а не повод остановиться на 80%. Codex должен максимально полно реализовать и проверить требования в рамках одного консолидированного задания, самостоятельно проходя последовательные циклы audit → fix → test → regression → next item. Не завершать работу после первой APK, первой успешной группы тестов, составления плана или достижения минимального порога, если остаются выполнимые требования и доступен ресурс выполнения. Не ждать промежуточного согласования обычных инженерных действий; обязательные разрешения, физические испытания и ограничения безопасности сохраняются. Внутренние этапы, коммиты и контрольные точки необходимы, но не являются отдельными раундами правок пользователя.

**Метод расчёта (инженерная детализация):**

- Фиксированный основной реестр: 70 исходных критериев R8 (§5) + 15 критериев R9 (§4) = **85 строк**. Каждый ID учитывается один раз, даже если его проверка совпадает с другой строкой. Одна реализация может закрыть несколько исходных требований только при независимой проверке каждого их условия. Не добавлять строки для искусственного увеличения процента, не дробить/объединять/удалять утверждённые строки ради метрики.
- На G0 сверить также все прежние действующие требования R1–R7.1, включая 62/61/162 исторических записей и их supersession. Установить отдельный реестр оставшихся обязательств, не представленных в основных 85, с сохранением оригинальных IDs и mapping, исключая только доказанные дубли/явно переопределённые нормы. Зафиксировать полный канонический знаменатель N = 85 + число уникальных дополнительных обязательств. Опубликовать оба знаменателя и список соответствий до изменения кода; последующие исправления реестра только с явным обоснованием и сравнением до/после. Все прежние обязательства сохраняются, даже если они не являются отдельными строками в основном реестре.
- Для каждой строки отдельно вести `implementationStatus` (COMPLETE/PARTIAL/NOT_IMPLEMENTED/BLOCKED/UNKNOWN) и `evidenceStatus` (PASS/FAIL/BLOCKED/SKIPPED/ABORTED/NOT_RUN). COMPLETE означает, что весь контракт реализован в рабочем production path, без заглушек и TODO, код и доступные проверяемые испытания подтверждают реализацию. Если отсутствует только физическое/LIVE доказательство, оно остаётся BLOCKED/NOT_RUN отдельно и не превращается в PASS. При противоречащем наблюдении или непроверенной работоспособности реализации COMPLETE не присваивать. PARTIAL/BLOCKED/UNKNOWN не дают частичных баллов. PASS требует всех предусмотренных уровней доказательств, не только одного fixture или unit-теста.
- `Implementation completion = 100 × COMPLETE / N`; `Verified acceptance = 100 × PASS / N` при наличии COMPLETE. Показывать точные числители/знаменатели, без округления вверх при сравнении с порогом. По основному реестру 85 строк минимум **68/85**, целевые ≥99% требуют **85/85** (84/85 = 98,82%, близко к цели, но ниже 99%). Для полного канонического реестра пороги `ceil(0.80 × N)` и `ceil(0.99 × N)`. Минимум 80% требуется одновременно для основного и полного реестров; 99% — цель для обоих. Отдельно показывать долю завершённого первоначально незакрытого backlog относительно G0, чтобы старые PASS не выдавались за новую работу. Подтверждённые ранее результаты можно сохранить, только если они применимы к актуальному коду и не опровергнуты регрессией.
- Все обязательные блокеры P0 имеют приоритет независимо от процентов: известные воспроизводимые вылеты, нарушения жизненного цикла, потеря/порча данных, невалидные измерения/обучение, нарушения изоляции и диагностические пробелы, мешающие установлению причины. Не объявлять R9 принятым или готовым финальным релизом при открытом критическом дефекте, обязательном непроверенном критерии или незакрытом release gate. Не ослаблять предохранители ради метрики. Полная приёмка по G6 по-прежнему требует предусмотренных доказательств; процент реализации не заменяет её.

**Условие продолжения и ограничения среды.** Если порог не достигнут, продолжай исправлять и реализовывать все доступные задачи по G0–G6. При локальном блокере сначала устраняй его, не расходуй работу на косметику; при действительно внешнем блокере изолируй зависимость, реализуй доступную часть и продолжи безопасные независимые задачи. При достижении 80% продолжай к 99–100%, пока есть выполнимые работы. Не повторяй бессмысленно один и тот же неуспешный тест: меняй проверяемую гипотезу, сохраняй доказательства. Реальные лимиты времени/контекста/инструментов, отсутствующее устройство, доступ или обязательное разрешение нельзя преодолеть одним промптом. При вынужденном завершении сохрани durable checkpoint (commit, R9_PROGRESS/RESUME, актуальная матрица, фактические проценты, что осталось, точная причина остановки и следующий шаг). Назови результат промежуточным, если минимум не достигнут или критические условия не выполнены. Не обещай автономное продолжение после остановки среды; следующий запуск возобновляет тот же R9 без нового раунда требований и повторной реализации уже сделанного.

**Итоговый отчёт Codex:** таблица по направлениям с числом COMPLETE/PARTIAL/NOT_IMPLEMENTED/BLOCKED/UNKNOWN и PASS/FAIL/BLOCKED/не проверено; G0 vs итог; основной 85 и полный N; перечень P0 с доказательствами, невыполненные строки и причины; какой остаток технически выполним; commit/APK/test evidence и точные действия владельца только при необходимости. Проценты не являются оценкой общей безотказности. Стабильность проверяется отдельными критериями и воротами. Не считать 80% разрешением отказаться от оставшихся 20%.

## 1. Baseline 1831: подтверждённые наблюдения

### 1.1 Идентификация

Benchmark manifest: versionCode 1831, versionName 1.8.2-netevolve-r8; full diagnostics versionName 1.8.2-netevolve-r8-debug, commit `edc00198e141c608d7d0c03e9e601440829c372a`, core `ba53229`, scoring 3, memory 1, language 1. APK SHA-256 по benchmark manifest `e1524782ef8861787a87efda336117a0256ed345d3653268baeaaad26800fa2d`. HUAWEI DBY2-L09 / API31 / arm64-v8a / Wi-Fi. APK bytes, подпись, код и точный текущий HEAD независимо не проверены. Codex сообщает совпадение package/signature с 1830, 105 automated tests, 3 Linux native checks, 178 host UI renders, 2/70 полностью подтверждены. Это сообщение, не физическая приёмка. Host renders не доказывают работу navigation на Android.

### 1.2 INC-R8-CREATE-ENTRY — REOPEN / FAIL по наблюдаемому поведению, P0

Видео `SVID_20261208_095308_1.mp4` (~18.72 с по метаданным, просмотр кадров с интервалом 1 с) показывает повторное исчезновение приложения и системный диалог о сбое при попытках открыть экран исследования. Две точки входа: «Лаборатория → Создание стратегий» (~1–3, 5–7 с) и «Открыть исследование» (~10–12, 16–18 с). Время приблизительное, это не stack trace. Лаборатория отображается, явный Start нового исследования не требуется. Номер сборки на видео отсутствует; контекст испытаний 1831. Ранее на 1830 пользователь сообщал тот же симптом и приложил Screenshot_20261208_084055.webp. Codex воспроизвёл на 1830 повреждённую отметку сброса и исправил конкретный сценарий в 1831; это не устанавливает причину нынешнего вылета. Общая инициализация/restore, DI, lifecycle, migration, saved state, форматирование — кандидаты аудита, не диагноз. Не просить владельца снова многократно воспроизводить известный дефект на 1831. Видео записано после последнего ZIP; нельзя привязывать его к шести более ранним системным записям как доказанную идентичность.

### 1.3 Архивы диагностики

| Показатель | Первый Full | Второй Full (1) |
|---|---|---|
| reportId | 77a52cdc-2adc-4f8b-a1d6-80ebd1a851c8 | efc9ecc7-7c1f-4ad8-a6d0-2ea0b87dc4b1 |
| captured UTC | 06:34:50.295 | 06:49:49.204 |
| unique eventId | 106 | 166 |
| selected sessions | 12 | 12 |
| omitted/unreadable sessions | 0 | 7 |
| SHA256SUMS | 15/15 | 15/15 |
| source status | 12/12 PARTIAL | 12/12 PARTIAL |
| route | NO_ROUTE_ATTESTATION | NO_ROUTE_ATTESTATION |
| historical IllegalStateException | 11 | 17 |
| historical FATAL markers | 20 | 26 |

Не суммировать повторные отчёты и не трактовать +60 событий как точный delta: окна различаются. `omittedSessions=7` — ограничение/недоступность экспорта, не доказанное уничтожение данных. `omittedEvents=0` в выбранных сессиях не означает полное покрытие: отдельно ограничено число probe records. Старый legacy journal без привязки к сборке. System history ограничена 16 записями в каждом отчёте; buildAttribution UNKNOWN, нет process name/operation/stack. Шесть новых FATAL/IllegalStateException записей и близкие OS reasonCode=4 (REASON_CRASH):

| Часы устройства UTC+3 (по корреляции) | PID OS | UTC OS exit |
|---|---:|---|
| 09:46:21.534 | 5018 | 06:46:21.540 |
| 09:46:24.342 | 5019 | 06:46:24.345 |
| 09:46:51.917 | 5020 | 06:46:53.299 |
| 09:47:02.300 | 7244 | 06:47:03.514 |
| 09:47:36.602 | 7246 | 06:47:38.032 |
| 09:47:41.510 | 11395 | 06:47:42.774 |

Первый отчёт также содержит новые относительно 1830 записи 08:40:56.460, 09:33:08.177, 09:34:32.056. Корреляция по времени сильна, но не доказывает одинаковую первопричину или принадлежность каждой записи 1831. Системные reasonCode=2/statusCode=9 включают подтверждённые завершения исполнителей (например PID9585/9628/9673 BT16); не классифицировать как аварии без контекста. JobCancellationException у отменённых операций не равно fatal. В structured timeline отсутствует захват шести IllegalStateException. Обнаруженный ранее R8-004-01 частный reset-marker regression не закрывает инцидент. Нужен свежий очищенный stack на воспроизведённой копии и точная связь build/process/operation.

### 1.4 Сеть и согласованность состояний

| Run / session | Phase, result | planned/completed | Подробные записи |
|---|---|---:|---:|
| 66f2faf4-b342-4ef6-933d-a904e962888f / 164f732f (1831) | CONTROL attempt0, SOCKS_BATCH | 58/58 | 24, omitted34 |
| тот же run, attempt1 | CONTROL, CANCELLED | 58/54 | 24, omitted30 |
| 683217dd-164e-46af-bce9-3312291cbd8e / 2c62ba2b | CONTROL, CANCELLED | 58/54 | 24, omitted30 |
| 045c64d3-76ef-4409-85a7-ec5f0ad81942 / e8973f2c | MANUAL, CANCELLED | 290/21 | 21, omitted0 |

Первый run: PID6309 и 6536, обе local readiness PASS, первая попытка 49 SOCKS REP=0, 6 REP=4, 3 no-reply; bounded retry и cleanup подтверждены; 112/116 контрольных завершено, только 48 подробных. Не считать REP=0 HTTP success. Повторный CONTROL PID11413, 24 видимые записи 7 HTTP, 13 TLS timeout, 3 REP4/DNS и 1 no-reply; MANUAL PID12293, 18 HTTP (включая 301), 3 SOCKS_CONNECT; обе операции отменены, cleanup и checkpoint event есть. CONTROL deadline3000ms, MANUAL15000ms; сравнение не matched, обрезано cancellation и sampling. Гипотеза о недостаточном timeout требует контрольного эксперимента на тех же целях, одинаковых маршруте/конфигурации/порядке и при независимом внешнем контроле. Нельзя лечить повышением deadline вслепую. Псевдонимы целей должны быть stable в пределах сопоставимого scope, без экспорта приватных URL. Исторический run 1830 4a1dbb08… из R8 не считать новым.

`nae/snapshot.json` в обоих Full побайтно одинаков: runId 4a1dbb08-fbf4-4db6-bf9f-8d79c1fc0501, outcome INFRASTRUCTURE, reservedProbes116, completedMeasuredProbes0, running=false. Не объяснено, почему это старый run, а не последний 1831. Требовать active/last terminal/restored checkpoint отдельными полями с provenance. Это дефект объяснимости; не утверждать автоматически, что выбранная модель неверна. DNS snapshot 06:47:46.373 UTC execution RUNNING, measured245/responses245, P50=197/P95=429ms: завершение не подтверждено. Allowlist 06:48:03.732 UTC DONE, REACHABLE, 120/120, Wi-Fi, classifier r5-2; не доказывает классификацию T2 или универсальную доступность. Memory 72 observations/57 strategies/1 context/0 imported/98304 bytes в обоих отчётах: сохранение счётчиков, не доказательство неизменности содержимого.

### 1.5 BT16 1831 — независимая проверка архива

Run `33520217-21dd-406d-92d7-71591ebea379`, 06:41:24.621–06:41:35.665 UTC, 11.044s. Original scenario SHA совпадает с файлом `.netest`: `970773bb6bff99131db9e6cdf406d3ec7b0bb338b7c8b2ac0812398620780b73`. CRC и SHA 12/12. 43 исходных шага + diagnostic-1 (автоматическое расширение после blocked route) = 44, 40 PASS / 4 BLOCKED expected / 0 FAIL, 27 FIXTURE + 13 INTEGRATION, 0 LIVE. Локальные PID9585/9628/9673 HTTP200 30/21/19ms, доказательство трёх loopback проб, не внешней сети. Recovery 12 synthetic cases, Scoring6, memory rollback3, scratch isolation3, parser3, local3, DNS3, allowlist3, report4. Blocked step39 VERIFIED_ACTIVE_ROUTE_REQUIRED, 40 PREREQUISITE_NOT_PASSED, 41 ISOLATED_MONITOR_ADAPTER_UNAVAILABLE, 42 DOQ_TRANSPORT_UNAVAILABLE. Registry 13 actions/10 supported incl manual; 9 automatic types; no new real full-lifecycle/external actions. Guard корректен в этих условиях, не считать blocked capability выполненной. Adaptive diagnostic addition подтверждает один зарегистрированный шаг отчётности, не root cause diagnosis. Original safe step IDs заменены `R6_POSITIONAL_ALIAS_V1` несмотря на original hash; общий timeline использует иные безопасные aliases, нужна traceability mapping. Scratch sentinel не подтверждает полную изоляцию. Дополнительный run 7528fff2… 06:48:56–58 UTC 9/9 PASS по common timeline; самостоятельный ZIP не предоставлен. Не использовать эти результаты для закрытия физических UI crash или долгого endurance. Не повторять BT16 на неизменной 1831; регрессия обоснована на следующем APK.

## 2. Реестр R9 — обязательные уточнения и действия

### NE-R9-001 P0 — UI Crash Elimination (R8-004/005/009/015; BT06/12/16)

1. Воспроизвести оба entry paths на 1831 с сохранённым состоянием обновления 1830→1831 (или минимальной изолированной копией, которая воспроизводит тот же stack/invariant). Найти actual navigation handler и цепочку click→route→screen model/DI→state restore→first render. Приложить failing regression и sanitized stack с message/cause/class/method/line/build. Проверить общее и отдельные участки обеих кнопок; не предполагать общий обработчик до аудита. Исследовать reset marker, frozen checkpoint, schema migration, stale callbacks, invalid navigation route, null/enum/formatting, composition/observer ownership, lifecycle, race/cancellation, heavy main-thread work. Исправлять установленную причину, а не маскировать симптом. Если исходное состояние недоступно, минимальный reproducer и явно BLOCKED physical cause; не требовать рабочий DB целиком или приватные данные.
2. Разделить navigation/render и восстановление/запуск N.A.E. Экран доступен без VPN, сети, внешнего контроля, worker, готовой Memory или checkpoint. Loading/empty/ready/degraded/error UI, безопасный retry/back, draft сохранён. Start отдельно и явно, с обязательным preflight. Existing run/queue/strategy/settings не меняются от входа. На повреждённом checkpoint — quarantine/совместимый reader и сохранение оригинала; reset только явно и scope ограничен. Никакого destructive fallback, поглощения fatal corruption или скрытия entry point.
3. Проверить ВСЕ пять основных вкладок, лабораторные 4 раздела, обе точки входа исследования, детали/историю, настройки, picker, library, DNS, allowlist, Memory, Benchmark, diagnostics/exports, все dialogs/back/rotation. Составить inventory actual routes/screens/actions из кода; automated UI traversal на реальном Android (instrumentation), actual render/state/assertions, исключить фальшивый PASS по host screenshots. Test matrix empty/valid/legacy/malformed/unavailable dependencies, error/retry/cancel/rapid taps, background/foreground/recreate/process restoration, network off/on, VPN idle/active where safe, RU/EN, dark/light/system, phone/tablet orientations. Тяжёлые/опасные actions только в isolated harness, никакой автосмены VPN или рабочей стратегии. Не превращать в визуальный редизайн. Исправить любые выявленные воспроизводимые UI exceptions, ANR, навигационные loops, stuck states. Проверить читаемость и отсутствие clipping/overflow по R5–R7 эталонам.
4. Gate: 10 последовательных входов/выходов по каждой из двух кнопок на физическом Huawei с migrated data (предлагаемый минимум), cold/warm и восстановление после recreation; ни одного crash/ANR/необъяснимого выхода, нет автозапуска/потери данных. Проверить начальный Start в контролируемом контексте отдельно. Тест должен падать на доказанном baseline и проходить на исправлении. Пока физическая проверка или первопричина не подтверждена, incident open; не обещать безотказность навсегда.

### NE-R9-002 P0 — Lifecycle, Data & Resource Integrity (R8-004/007/008/010/013)

Завершить все LC-01–10, RL-01–12, CD-01–08 по §3.4 R8. Один authoritative state owner/serialized transition и run epoch; atomic terminal commit, idempotent cleanup, ownership, stale rejection, cancel/join, transactional store/checkpoint migration/rollback, bounded resource/recovery policies. Разделять user cancellation, worker shutdown, process kill, crash, ANR и network loss. Reconcile после process death; Safe Mode с независимым доступом к diagnostics/library/backup и без автозапуска проблемного run. Audit start/stop/reset/import/export/rotation/network change/race/low storage/OOM/resource leaks. Проверить no active worker after terminal, pending/late event invariants, no UI main-thread I/O, no orphaned tasks/sockets/native processes. Не снижать фиксированное N молча. Обновление поверх 1831 с same applicationId/signature, выше versionCode; защищённые Memory/library/folders/history/settings/checkpoints и migration compatibility, pre/post integrity proof scoped per table/store, allowed changes documented. Не пересоздавать app data ради PASS. До доказательства изоляции и one-worker endurance production cap1. Внешняя недоступность не должна ломать локальные экраны. Не вводить общий скрытый time/probe/candidate cap обычного N.A.E.

### NE-R9-003 P0 — Complete Error Evidence & Export (R8-004/015)

Довести EI-01–12, UD-01–12, Incident Intelligence, Time Capsule, Coverage Monitor, Smart Export и Recovery Intelligence по R8, одной инфраструктурой. Перед navigation и operation start записывать bounded durable breadcrumbs: build/process instance/role/PID/segment/operation/session/run, from/to screen, state/load/restore stage, first frame/terminal, source code location при ошибке. Structured sanitized exception with full available stack, cause/suppressed, message, thread; critical minimal event before process death where possible, next-start ApplicationExitInfo own processes and available traces, symbols/mapping matched build. Privacy filter вместо indiscriminate `MESSAGE_WITHHELD_PRIVACY`: безопасные поля/frames сохранять, sensitive значения редактировать с reason, без payload/токенов/личных URL. Не утверждать доступ к недоступным OS traces. Unknown явно. Отличать SIGKILL planned teardown vs unexpected. Critical error evidence must survive ordinary clear/TTL within stated quotas; durable Flight Recorder bounded ring/time capsule before/after, priority retention, per-source sequence/gaps, source failure self-check; no unbounded memory/I/O, no blocking crash-handler. Safe mode and recovery must be bounded and not mask failures. Correlation by identity/cause, not timestamps alone; distinct occurrences counted.

Одна кнопка полного ZIP как согласовано; active/last/restored snapshots отдельно с capture times/versions/watermarks, no false global atomicity; include actual raw proof or reason; all 12 categories (Full default all retained within budgets), selectable archived sessions and differential export base/cursors; seven omitted sessions enumerate IDs if safe, exact reason (quota vs unreadable vs excluded), offer selective export. Prioritize failed probes and complete failed groups, summarize counts/omissions, stable scoped target aliases/repeat IDs with no private data. Fix DNS terminal snapshot and inconsistent state, do not infer completion from measured count. Report original safe scenario IDs or explicit redaction mapping, separate original/effective hashes. Summary ANALYSIS.md include incident-specific data, affected source/reasons/confidence and record pointers, no invented diagnosis. Validate CRC/SHA manifest and actual source statuses, offline after restart even if Creation crashes, export while running without changing state, no full private DB or user payload. Check fault of collector/export, truncation/disk full/cancel, diagnostic overhead. All R8 privacy and protection contracts unchanged.

### NE-R9-004 P0 — Measurement Integrity (R8-003/005/007/009)

Finish one-worker external path and actual route attestation, stage-specific result/deadline and independent control on authorized known endpoint. Distinguish readiness, SOCKS response/malformed/no reply, destination DNS/TCP/TLS/HTTP/payload, cancellation, route drift, invalid target and true protocol fault. Reproduce historical #30/#57 mapping and new failures with production handlers in isolation; explicitly unresolved if data unavailable. Controlled matched deadline experiment (3000 vs 15000 ms observed settings, not mandated universal defaults): same approved targets and actual route/profile/args, comparable budget, repeats and order, independent controls, full response validation, cancellation/completion counts and latency distributions; determine stage timeout policy and root cause. No trust-all TLS, no silent network changes, no scoring/learning invalid runs. Recheck full response TLS/length/hash against authorized static object, pair baseline/candidate only when context verified. No claim universal allowlist bypass. Keep R8-003 and appendix B intact. No external server available -> BLOCKED with reason, independent safe work continues. Only after valid one-worker real short runs then ≥85m10s endurance (R7.1 approved finite benchmark budget) allow higher production levels after 2→4→8 isolation/validation. N.A.E. regular research unlimited if both optional stop conditions off.

### NE-R9-005 P0 — App Benchmark / real regression (R8-005/006/012)

Expand actual registry/Runner, not just factory cards. BT16 remains original regression with versioned successor where capabilities change; no fake BLOCKED required if capability now available, use controlled guard negative test. Add actual production integration for navigation/state restoration, fault injection, external route, manual/active monitor comparable, complete create/improve, Memory, DNS/allowlist, data, performance and scaling. Physical UI automation via developer instrumentation (do not invent .netest action for unsupported UI click); App Benchmark may invoke registered safe isolated production handlers. Registry typed schema/params/version/prerequisites/safety/evidence, finite budgets, no arbitrary code/commands/URLs, separate stores/no real Memory writes, explicit consent for live effects. Implement and verify the full BT01/01B/02–16, NAE-BT01–06, 12 reliability groups, incident replay and regression collection from R8. Every reproducible defect gets stable case, negative/positive control, commit and evidence. Guard prevents false PASS; fixtures != integration != LIVE/MANUAL/DEVELOPER. Verify captured errors, fault of diagnostics, resource leaks, recovery, protected stores with independent assertions and scoped hashes, actual route and context. Benchmarks cannot assert physical absence of crash from synthetic fixtures or one short run. Keep earlier data and history.

### NE-R9-006 P0/P1/P2 — Completion of inherited backlog

After stability gates, complete all unresolved R8 directions plus earlier obligations exactly as preserved in Appendix R8. Implement only missing/partially implemented behavior after source audit. Preserve all 44 Cognitive Evolution positions, A–E/11 paired evidence criteria, all LC/CD/RL/EI/UD requirements and eight accepted additions; retain source priority, dependencies and original IDs. Work on isolated non-impacting developer tests as needed to fix P0, but do not prioritize feature expansion over stability. No new unrelated scope. See §5 exact 70-row inventory and evidence status. Existing partial UI/catalog/picker/language/benchmark/export features need completion, not a second implementation. Full Memory context/provenance L0–L3, IE-01–09 (actual historical JSON schema/sample needed), UI-01–08, AE-01–09 and six NAE-BT groups still require evidence. Language registry scope currently PARSER_SYNTAX only (50 options per export), verify native grammar/semantics/compatibility, reference/editor/parser/validator/autocomplete/formatter as approved. Maintain branding/compatibility exceptions. Source of 2/70 not available: verify repo matrix, do not label particular rows complete from aggregate.

## 3. Mapping D14–D34 from field analysis (not new independent projects)

| IDs | Observation / mandatory action | Owner |
|---|---|---|
| D14,D21 | repeated IllegalStateException; reproduce current incident and other distinct causes | R9-001/002 |
| D15,D16,D22 | OS exit identity, build/process/operation, sanitized full stacks and structured events | R9-003 |
| D17,D24 | old N.A.E. snapshot; separate active/last/restored scopes | R9-002/003 |
| D18,D23 | SOCKS/TLS timeouts, matched deadline validation | R9-004 |
| D19,D25,D27 | failed probe details, session omission reason, stable safe resource IDs | R9-003/004 |
| D20 | expand real benchmark operations | R9-005 |
| D26,D32 | navigation/operation breadcrumbs before transitions | R9-001/003 |
| D28,D29,D30 | audit both entry handlers, restore and 1830→1831 migration | R9-001/002 |
| D31,D34 | independent screen rendering and safe invalid checkpoint states | R9-001 |
| D33 | regression for both buttons on Android with migrated data | R9-005/001 |

## 4. Release gates — ordered, not optional

| Gate | Required exit evidence |
|---|---|
| R9-G0 | Audit actual repo/HEAD, all original criteria reconciled, baseline protected, actual reproduction test. |
| R9-G1 | Both entry paths and all screens pass relevant UI/lifecycle regression on developer Android; actual Huawei update/entry smoke and protected data verified for full acceptance. Capture actual root cause or unresolved. |
| R9-G2 | Shared crash diagnostics and lifecycle/transaction/recovery tests, structured evidence, own coverage/overhead; export usable after failure and on partial sources. No unexplained known P0 crashes, no data loss. |
| R9-G3 | Real one-worker external route/control and matched timeout tests, full valid measure and short create/improve cycles; no invalid scoring/learning; BT12 real production faults; endurance ≥85m10s per R7.1 before scaling. |
| R9-G4 | 2→4→8 proved isolation then live; Fixed and Adaptive semantics; safety cap if unavailable. |
| R9-G5 | Complete inherited backlog in dependency order: protected Memory/exchange + language registry → cognitive generation/learning and matched benchmarks → remaining UX/catalog/picker/registry/library/brand/diagnostics; preserve already working functions. |
| R9-G6 | Combined regression all historical IDs and R9 criteria, upgrade physical, RU/EN themes/orientations, evidence, actual APK/registry/symbols and open limitations. No owner acceptance inferred from test count. |

If physical Huawei/authorized server unavailable, continue developer-side reproduction/isolated stability and independent non-risky obligations once local stability gates pass; mark field gates BLOCKED and deliver exact physical test steps. Do not silently relax production safety or claim full acceptance; if unresolved P0 local instability persists, focus on it rather than expanding user-facing functionality. Apply Completion Gate §0.1 throughout G0–G6; continue toward 99–100%, not merely 80%. If task execution limit, save durable checkpoint, exact completion/acceptance ratios, blocker and next exact task, do not promise background work. Provide intermediate stable APK for user verification if required by physical gate, without calling it final R9 release.

### R9 acceptance additions (engineering minima, existing R8 criteria retained)

| ID | Criterion | Evidence |
|---|---|---|
| R9-001-01 | Reproduce both entry paths, capture actual failing cause or explicit unresolved; negative baseline→fixed regression | DEVELOPER |
| R9-001-02 | Huawei migrated update, 10 cycles each entry, cold/warm and restore, no unexpected exit/ANR/autostart; protected data verified | MANUAL/DEVELOPER |
| R9-001-03 | All actual screen/action routes inventoried and exercised with appropriate empty/error/ready/background/back/rotation/settings states | DEVELOPER/MANUAL |
| R9-002-01 | Single state owner/terminal/cleanup; stop/reset/recovery/late callback race and process restoration tested | INTEGRATION/DEVELOPER |
| R9-002-02 | Upgrade, schema rollback, stale checkpoint quarantine, no destructive recovery or protected-store writes | INTEGRATION/MANUAL |
| R9-002-03 | Leak/resource/endurance and bounded recovery, explicit Safe Mode; no unbounded restarts | INTEGRATION/DEVELOPER |
| R9-003-01 | Known controlled exceptions captured with sanitized stack/build/process/operation and breadcrumbs, exit classification, actual OS limits | DEVELOPER |
| R9-003-02 | Complete priority evidence/coverage and gaps; one-click export after restart, full/diff and missing-session reasons, valid hashes | INTEGRATION/MANUAL |
| R9-003-03 | active/last/restored and DNS/allowlist state consistency, traceable per-probe and scenario identities, no double count | INTEGRATION |
| R9-004-01 | Same-target deadline comparison and real external route/control, typed stage errors, independently confirmed results | INTEGRATION/LIVE |
| R9-004-02 | Valid one-worker complete lifecycle and physical endurance, no invalid learning; scaling only after proof | LIVE/DEVELOPER |
| R9-005-01 | Actual expanded capability registry, UI tests separately; negative controls, production adapters, protected stores | INTEGRATION/DEVELOPER |
| R9-005-02 | Regression coverage links to incidents, full BT/NAE programme with honest level and status | DEVELOPER/LIVE/MANUAL |
| R9-006-01 | All inherited R8 70 rows and earlier obligations reconciled individually, missing/partial implemented, proofs recorded | DEVELOPER |
| R9-006-02 | Final release preserves visual contract, signature/compatibility/data, all unresolved blockers disclosed, owner physical acceptance separate | DEVELOPER/MANUAL |

## 5. R8 carryover — exact criterion IDs and normative text

Statuses here are **review labels**, not official PASS/FAIL matrix. PARTIAL = some evidence/implementation reported but no full criterion evidence; OPEN = no adequate evidence for complete criterion; BLOCKED = specific field/capability prerequisite currently unavailable, independent implementation can proceed; FAIL_OBSERVED = contrary physical symptom; RECONCILE = inspect source/actual matrix. Every row must be reconciled in repo; do not conclude that 68 are wholly unimplemented, or pick two PASS rows arbitrarily. R8 normative evidence requirements repeated verbatim. Source precedence R9 stability order, then R8 and its original earlier appendices. Current field observations do not erase earlier verified evidence.

| ID | Исходный критерий R8 | Требуемый уровень | Состояние / пробел 1831 |
|---|---|---|---|
| R8-001-01 | Семь exact Morphe domains по §3.1 добавлены/дедуплицированы, 22→29 при отсутствии совпадений; actual factory migration, user lists/history/frozen run неизменны | INTEGRATION BT11 | PARTIAL: Codex сообщает каталог; migration/dedup не проверены |
| R8-001-02 | Категории extras отдельно от core score, catalog version, безопасные методы без логина/голосования/отправки; все потребители используют общий список, 29×3=87 при выбранных 29 | INTEGRATION BT02/04/11 | OPEN: категория extras и все потребители не доказаны |
| R8-002-01 | Picker из поля ввода: folders/pins/search, multi-add/replace с явным выбором, duplicate handling, single choice в improve; не запускает VPN/тест | DEVELOPER/MANUAL BT11 | PARTIAL: picker заявлен; полная функциональность не доказана |
| R8-002-02 | Draft/selection/probe plan корректны; stopped checkpoint resume uses frozen config, сохранение при back/rotation | INTEGRATION/DEVELOPER BT04/11/12 | OPEN: frozen plan/rotation не проверены |
| R8-003-01 | Один worker local/external control, actual route and endpoint validation; отсутствующий control не обвиняет worker, не допускает поиск/обучение/0% | INTEGRATION/LIVE BT03 | BLOCKED: local pass, external route unknown |
| R8-003-02 | №30/57 и все пробы однозначно связаны с target/stage/worker/order; различаются timeout/REP/route/destination; причина или явное unresolved | DEVELOPER/LIVE BT03/12 | PARTIAL: stage IDs есть; 24 records cap, причины не установлены |
| R8-003-03 | 0/12, 1/12, persistent и route loss: bounded recovery, fresh attempt, no stale/double count, valid checkpoint, actual decisions | FIXTURE+INTEGRATION BT12 | PARTIAL: fixtures 12 PASS, реальные faults не доказаны |
| R8-003-04 | Полный контрольный объект: TLS/length/hash, cache/redirect/compression; HTTP200 truncated/wrong hash не PASS, own/authorized server | INTEGRATION/LIVE BT03 | BLOCKED: согласованный внешний объект не предоставлен |
| R8-003-05 | Matched pairs baseline/candidate, actual routes, same policy/context/catalog, invalid/excluded separate; denominator zero unknown | INTEGRATION/LIVE BT03/10 | BLOCKED: route/paired live не подтверждены |
| R8-003-06 | Independent repeat, regressions per resource, availability/latency/stability separate; no claim of general allowlist bypass | LIVE/MANUAL BT02/10 | BLOCKED: independent external confirmation отсутствует |
| R8-003-07 | Execution/verdict/effect independent; 360/360 with unknown verdict handled; partial retest immutable links; all 11 appendix B criteria | FIXTURE+INTEGRATION/LIVE BT10 | PARTIAL: allowlist DONE/REACHABLE aggregate, парный сценарий не доказан |
| R8-003-08 | Morphe video/preview observations separate, 4K only observed; context drift invalidates affected pairs; no learning from tests | MANUAL/INTEGRATION BT02/10 | OPEN: Morphe/paired validity не проверены |
| R8-004-01 | INC-R8-CREATE-ENTRY reproduction and actual root cause/invariant evidence, source fix, negative→positive regression; unknown stays open | DEVELOPER BT06/12 | OPEN: reset-marker repro заявлен, нынешняя причина неизвестна |
| R8-004-02 | Actual Huawei: open Creation before Start, first usable UI, repeated/back/cold/warm, no VPN/network prerequisite for rendering, no crash or unintended start | MANUAL/DEVELOPER BT06/12 | FAIL_OBSERVED: видео обеих кнопок; 1831 по контексту |
| R8-004-03 | Creation screen with migrated data, checkpoint, missing dependency, concurrent taps, rotation/process restoration, both themes/RU EN; safe state/retry, data preserved | INTEGRATION/DEVELOPER/MANUAL BT06/11/12 | FAIL_OBSERVED: migrated-state symptom; остальные варианты не проверены |
| R8-004-04 | LC-01–06 atomic owner/state transitions, stop/close idempotence, stale rejection, concurrency, no stuck tasks/sockets/processes | INTEGRATION/DEVELOPER BT12 | PARTIAL: cleanup events, lifecycle полный не доказан |
| R8-004-05 | LC-07–10 recovery/checkpoint, actual process state reconciliation, controlled failures, no auto apply/autostart VPN, no blanket exception suppression | INTEGRATION/DEVELOPER BT12 | PARTIAL: recovery fixtures и checkpoint events, actual restoration неизвестно |
| R8-004-06 | CD-01–08: sanitized available stack/cause/message/build/process/operation, crash recovery, fingerprint, history; legacy records unknown | DEVELOPER/MANUAL BT12 | PARTIAL: OS exit metadata, stack отсутствует |
| R8-004-07 | RL-01–03/06–08/12: isolation, bounded watchdog/breaker/recovery, safe mode, graceful degradation, independent access to diagnostics | INTEGRATION/DEVELOPER BT12 | OPEN: watchdog/safe mode/границы отказа не доказаны |
| R8-004-08 | RL-04/05/09–11 resource/ownership/transaction/invariants/startup, no leak/corruption or main-thread blocking | INTEGRATION/DEVELOPER BT12/13 | OPEN: transactions/resources/startup не доказаны |
| R8-004-09 | EI-01–06 structured classification, fingerprint, stack and breadcrumbs/snapshot with correlated IDs, not inferred cause from time | INTEGRATION/DEVELOPER BT12 | PARTIAL: typed stages, нет navigation/exception stacks |
| R8-004-10 | EI-07–12 native/system exit/ANR/logical errors/correlation/hypotheses/build tracking; available OS evidence vs unavailable, correct symbol mapping | DEVELOPER BT12/16 | PARTIAL: Android exit metadata без attribution, native/ANR неизвестны |
| R8-004-11 | Flight Recorder/Time Capsule bounded, incremental, protected critical evidence, prior/post gaps and after-restart handling; no payload | INTEGRATION/DEVELOPER BT12/13 | OPEN: Flight Recorder/Time Capsule не подтверждены |
| R8-004-12 | Incident Intelligence groups by evidence, distinct occurrences counted, root cause status and cross-build evidence traceable | FIXTURE+INTEGRATION BT12 | OPEN: incident correlation не подтверждена |
| R8-004-13 | Diagnostic Coverage Monitor detects own missing source/drop/gap/failure, coverage denominators explicit; controlled capture goal 100% | INTEGRATION/DEVELOPER BT12/13 | PARTIAL: 12 PARTIAL source labels, self-failure tests неизвестны |
| R8-004-14 | Recovery Intelligence uses separate stats and only verified actions, no unlimited restarts; crash-free/MTBF/MTTR/overhead etc correctly scoped | INTEGRATION/DEVELOPER BT12/13 | OPEN: recovery stats/overhead не подтверждены |
| R8-004-15 | Reliability Center and R7 session operations, actual health/errors/unknown/filters, 3 diagnostic levels, no protected data deleted | DEVELOPER/MANUAL BT11/12 | PARTIAL: sessions/export, full Reliability Center не доказан |
| R8-005-01 | Real action registry/runner integration, capability guard, stable versioned IDs, sandbox guard; unknown actions rejected, unsupported BLOCKED | INTEGRATION BT01/01B/16 | PARTIAL: registry 10/13, guard tested, реальные adapters неполны |
| R8-005-02 | BT03 real external adapter, BT02 actual monitor/route, manual comparison; no fixture/localhost presented as external | LIVE/MANUAL BT02/03 | BLOCKED: external/monitor unavailable |
| R8-005-03 | BT04/05/06 real bounded cycle, original untouched, creation navigation regression distinct from actual research, no confirmed-result fabrication | INTEGRATION/LIVE/DEVELOPER BT04/05/06 | BLOCKED: full lifecycle not exposed; navigation FAIL separately |
| R8-005-04 | BT-D01/02/03: original safe IDs+hash, redaction mapping, detailed decisions/attempts, available sanitized exception evidence | INTEGRATION BT01/12/16 | PARTIAL: alias mapping missing, timeline and stacks incomplete |
| R8-005-05 | BT-D04/05/06: correct traffic scopes, pre/post protection proof, actual device/route/context or null+reason | INTEGRATION/DEVELOPER BT03/11/16 | PARTIAL: scope/route/isolation incomplete |
| R8-005-06 | All 12 reliability groups in §3.5, isolated controlled faults + real Android developer tests, assertions fail negative control | FIXTURE+INTEGRATION/DEVELOPER BT12/13/16 | OPEN: full reliability group tests absent |
| R8-005-07 | Incident Replay/Automatic Regression Tracking: stable defect/test IDs, safe replay, no arbitrary code, fail→fix→pass evidence and factory regression collection | INTEGRATION/DEVELOPER BT12/16 | PARTIAL: one reset-marker regression and adaptive report step; incident replay unknown |
| R8-005-08 | BT01/01B originals, all R6/R7 group coverage, long endurance ≥85m10s when available, no mock PASS; external missing explicitly BLOCKED | INTEGRATION/LIVE/DEVELOPER BT01–16 | PARTIAL: BT16 fixture/integration passed; endurance/live outstanding |
| R8-006-01 | 17 built-in groups plus differential/reliability/NAE subgroups, no manual file import necessary; actual availability/blocked reason | INTEGRATION/MANUAL BT11/16 | PARTIAL: factory library reported; 17 group coverage unknown |
| R8-006-02 | Factory/My/Favorites, search, pins/collections/versioning, imported scenario persistence, old report immutable | INTEGRATION/DEVELOPER BT11 | OPEN: Favorites/collections/history/versioning not proven |
| R8-006-03 | Multi-selection queue and budgets/dependencies/cancel, smart recommendations no autostart, quick retest preserves historical attempts | INTEGRATION BT12/16 | PARTIAL: adaptive added step; queue/retest UX not proven |
| R8-007-01 | Real isolation at 1→2→4→8 only after one-worker gate; actual independent native processes/state/sockets/results, no recursion | INTEGRATION/LIVE BT14 | BLOCKED: only local single confirmed |
| R8-007-02 | Fixed N creates N ready workers with enough workload, no adaptive shrinking, failed worker repair, explicit idle/final one-worker verification | INTEGRATION/LIVE BT14 | BLOCKED: 2/4/8 explicitly gated per Codex |
| R8-007-03 | Invalid level/resource pressure safe block/pause; requested/admitted/active explicit, no silent fallback; Adaptive behavior preserved | INTEGRATION/MANUAL BT14 | PARTIAL: gate reported; full behavior not verified |
| R8-007-04 | Matched scaling metrics valid probes/min and confirmed candidates/time + CPU/PSS/thermal, safe cleanup, no linear speedup claim | LIVE/DEVELOPER BT13/14 | BLOCKED: matched scaling evidence absent |
| R8-008-01 | AM-01/02/03/04: contextual evidence gate, reconstruct original expression, import provenance, protected store | FIXTURE+INTEGRATION BT07 | PARTIAL: Memory counters and rollback; provenance/validation/reconstruction not proven |
| R8-008-02 | AM-05/06/07/09: parameter/interactions/negative/regression evidence, correct context, no invalid-as-negative | INTEGRATION BT07/15 | OPEN: parameter/interaction/negative/regression knowledge not proven |
| R8-008-03 | AM-08/10: cross-network hypotheses only, verified metrics and manual QoE separate, no score transfer | INTEGRATION/LIVE/MANUAL BT07/15 | OPEN: transfer and QoE learning not proven |
| R8-008-04 | AM-11/12: levels L0–L3, eligibility distinct, independent evidence promotion/aging, reimport no weight gain | FIXTURE+INTEGRATION BT07 | OPEN: L0–L3 and aging not proven |
| R8-008-05 | Protected Memory migration/reset/cleanup/benchmark isolation and no late resurrection; negative write control | INTEGRATION/DEVELOPER BT07/11/16 | PARTIAL: scratch/rollback and counters; protected integrity not proven |
| R8-009-01 | AE-01/02/03 knowledge-guided generation, compatible mutation, trace/seed/version/exploration; actual valid knowledge | INTEGRATION/LIVE BT04/05/06 | BLOCKED: Cognitive Evolution open; production tract not proven |
| R8-009-02 | AE-04/05/06 paired sensitivity, reversible search adaptation, simplification only after confirmation | INTEGRATION/LIVE BT05/15 | OPEN: sensitivity/search/simplification not proven |
| R8-009-03 | AE-07/08/09 multi-objective, stagnation, independent confirmation and honest no-improvement/invalid distinction | INTEGRATION/LIVE BT04/05/06 | BLOCKED: independent confirmation/live not proven |
| R8-009-04 | Normal N.A.E. unlimited if neither goal/time, user settings retained, pause/stop/resume/reset, original protected, no auto apply | INTEGRATION/DEVELOPER BT04/06/12 | OPEN: ordinary lifecycle and frozen state not proven |
| R8-010-01 | IE-01/02 actual versioned `.nek` migration and external evidence importer with validated real schema, unsupported file detailed reason | INTEGRATION BT07 | OPEN: real historical JSON sample/schema missing; import incomplete |
| R8-010-02 | IE-03/04/05/06 preview, dedup/merge/conflict/error/validation, no corruption, no double weighting | FIXTURE+INTEGRATION BT07 | OPEN: preview/merge/error/validation not proven |
| R8-010-03 | IE-07/08/09 selective exchange, quarantine, snapshot/atomic rollback, cancelled/kill/low disk/import invalid cases | INTEGRATION/DEVELOPER BT07/11/12 | PARTIAL: rollback fixture/integration only, full exchange not proven |
| R8-011-01 | UI-01/02/03/04/05 actual Memory dashboard/explorer/operator/parameter/quality, real counters or unknown | DEVELOPER/MANUAL BT07/11 | OPEN: Memory Center analytics not proven |
| R8-011-02 | UI-06/07/08 history, measured efficiency only, search/filters/management/backup/reset protection | DEVELOPER/MANUAL BT07/15 | OPEN: history/efficiency/manage not proven |
| R8-012-01 | NAE-BT-01/02: empty vs frozen learned isolated copy, matched budgets/seeds/context/versions, repeated runs, no leakage | INTEGRATION/LIVE BT15 | BLOCKED: matched learned vs cold live absent |
| R8-012-02 | NAE-BT-03/04: cross-network hypothesis transfer vs local, measured time/probes/quality/resources with comparable budgets | LIVE BT15 | BLOCKED: cross-network live comparison absent |
| R8-012-03 | NAE-BT-05/06: invalid/duplicate/legacy knowledge excluded, long-term learning with provenance and no test pollution | INTEGRATION/LIVE BT07/15 | OPEN: invalid knowledge fixture scoring only; full tests not proven |
| R8-013-01 | Brand inventory, ByeByeDPI Engine→N.A.E., own strings/code renamed; required licensing/compatibility exceptions documented | DEVELOPER BT11/16 | RECONCILE: actual brand inventory absent |
| R8-013-02 | Update over 1830 with same applicationId/signature, higher versionCode; preserved strategies/Memory/history/settings/checkpoints; ABI/schema compatibility | DEVELOPER/MANUAL BT11/16 | PARTIAL: Codex reports same package/signature; counters preserved; actual full migration proof absent |
| R8-014-01 | Official language terminology, actual native-backed registry of supported arguments/semantics/compatibility; parity and unknown tested | FIXTURE+INTEGRATION BT04/06/16 | PARTIAL: registry 50 options PARSER_SYNTAX, core parity/semantics not proven |
| R8-014-02 | Parser/validator/reference/editor highlighting/autocomplete/formatter: round-trip and semantic preservation, explicit action/undo and legacy | INTEGRATION/DEVELOPER BT01/11/16 | PARTIAL: reference reported/parser fixture pass; editor/round-trip not proven |
| R8-015-01 | One click default Full archive includes all 12 available source categories, no required manual settings or separate exports; share/save | INTEGRATION/MANUAL BT11/16 | PARTIAL: ZIP works, all sources PARTIAL, one-click workflow user export exists |
| R8-015-02 | UD-02/03/04/05/06: shared collectors/timeline/summary/incident/read-only live snapshot, same IDs, per-source watermarks and missing reason | INTEGRATION BT12/16 | PARTIAL: timeline/summary; stale snapshot, unknown incident root cause |
| R8-015-03 | UD-07/09/10/11/12 and Smart Export: identity/diff/dedup/coverage/priority/history/protection, base reference, no data falsification | INTEGRATION BT11/16 | PARTIAL: report ID/gaps; diff/coverage/history/priority not proven |
| R8-015-04 | UD-08 privacy negative tests + ZIP manifest/hash/size/CRC/safe paths, cancelled/low disk/partial collector; no secret/raw traffic/full user DB by default | INTEGRATION/DEVELOPER BT11/12/16 | PARTIAL: hashes validated; privacy negatives/partial faults not proven |
| R8-015-05 | Export while active run/VPN, no stop/restart/state mutation, bounded background I/O and measured overhead; crash report accessible after restart independently of Creation | INTEGRATION/DEVELOPER/MANUAL BT12/13/16 | OPEN: live export overhead and no mutation not proven |
| R8-VIS-01 | R5/R6/R7 visuals preserved, R8 new states validated actual APK on tablet/phone, light/dark/system, RU/EN, landscape/portrait, no overflow/state loss | DEVELOPER/MANUAL BT16 | FAIL_OBSERVED: actual navigation crash; host renders not physical visual acceptance |
| R8-REL-01 | All previous R6/R7 criteria reconciled, R8 matrix actual per-row evidence, physical/automated tests separate, no open P0 declared accepted | DEVELOPER/LIVE/MANUAL BT16 | OPEN: individual matrix missing, open P0, no acceptance |

## 6. Передача Codex и артефакты

Выполни этапы, не ограничивайся планом. На каждом этапе actual code audit, reproduce, fix, tests, commit, evidence, updated R9_PROGRESS/RESUME и original ID mapping. Обязательный Completion Gate §0.1: ≥80% реализации по основному и полному реестрам, цель ≥99%; продолжать все выполнимые работы, P0 и G6 не заменяются процентами. Построчная матрица: implementation status и evidence status отдельно, exact source paths/commit, testId/version/level, actual results, raw refs, reason and next action для PARTIAL/BLOCKED/FAIL. Не смешивать observed test count с coverage или acceptance. При недоступном physical input не выдавать fake PASS. Сохранять existing schemas/versioned migrations, original evidence files and history. Итог: подписанная APK выше установленной 1831 (если HEAD/устройство не новее), same package/signature доказательства, SHA-256/commit/version, реальные capabilities, совместимые сценарии, developer/physical reports, symbols/mapping, updated matrix, list of residual blockers. Попросить владельца только о конкретном недостающем физическом тесте, не повторять доказанные падения на старой версии. Известные P0 не объявлять закрытыми без доказательств. Приоритеты владельца имеют преимущество перед расширением функциональности.

### Краткий запрос для запуска

«Продолжай NetEvolve в текущем репозитории по NetEvolve_R9_Consolidated.md и приложенным доказательствам. Сначала R9-G0/G1/G2: устрани реальные причины вылетов обеих точек входа и все воспроизводимые нарушения интерфейса и жизненного цикла. Проверь миграцию с сохранёнными данными и обеспечь полноценную диагностику. После стабилизации выполни G3–G6, завершив все оставшиеся требования R8 и предыдущих раундов по исходным ID. Не подменяй реальные проверки fixtures, не скрывай BLOCKED и не ослабляй защиту. Работай с checkpoint и матрицей, соблюдай §0.1: минимум 80% реализации, цель 99–100%, не останавливайся на минимуме при наличии выполнимых задач. Отдельно подтверждай P0 и фактическую приёмку. При реальном лимите сохрани точку продолжения того же R9, не выдавай промежуточный результат за финальный. Подготовь APK и отчёт с доказательствами.»

## 7. Реестр доказательств R9

Оригиналы включены в отдельный пакет передачи Codex; не переписывать и не менять их задним числом. Внешние исходники, APK и официальный построчный отчёт Codex 1831 отсутствуют. Видео и скриншоты содержат пользовательский интерфейс; передавать только в рабочий контекст разработки по решению владельца. Никакой автоматической отправки. ZIP integrity проверена в текущем сеансе; это не выполнение тестов. Исходный R8 сохранён побайтно в конце этого файла.

| Файл | Bytes | SHA-256 |
|---|---:|---|
| `NetEvolve_R8_Consolidated.md` | 805449 | `f2a9e06f3e6f999089d7c6c82dda475028bb6be74ff80603b68ff19fbb31a36e` |
| `NetEvolve_R8_CODEX_PROMPT.md` | 7871 | `3181eb1afe91906105591dc7e7c3153028db8595a906de4b7dd178f917bbb266` |
| `NetEvolve_Full_Diagnostics.zip` | 17580 | `d958a3ac978a9556a1690e8ec159531c4f88371321eec743e043ebde0b9d5cde` |
| `NetEvolve_Full_Diagnostics (1).zip` | 22614 | `a3e3d80c34c612cd327a025e23b0bb1990fce6d67b0b0b8e9bbb0d797acc23a2` |
| `NetEvolve_Benchmark_1831_33520217-21dd-406d-92d7-71591ebea379.zip` | 22079 | `cd871013edd24415f8ad7f8b1bc750471edf5401c4088588ce6b886c6c6b166e` |
| `BT16_1831_Diagnostic_Regression.netest` | 10595 | `970773bb6bff99131db9e6cdf406d3ec7b0bb338b7c8b2ac0812398620780b73` |
| `SVID_20261208_095308_1.mp4` | 4878871 | `522199de73f47008b9f15cdb973207eb1cd00c812c276a4eb533841870aacbe2` |
| `Screenshot_20261208_093033_com.android.chrome.webp` | 200296 | `0454ee7e8887570008c8dce1a0bfd81447da1f1866ecf0a2ee6b94a7ce65fff7` |
| `Screenshot_20261208_084055.webp` | 46734 | `8aa3594fdcb62723e33949ee8b09ccf395ea248f679cbd80db03525a8457d15e` |
| `NetEvolve_UI_Reference_R5.html` | 1395293 | `472d17624ef15f90c624ad178e16bd83b5921010fc5ca5003af06d8e35ffdcaa` |
| `NetEvolve_App_Benchmark_R6.html` | 75565 | `1f9ef88f90a081ff6b79fa45fda272fac1c7ecd084fa5d327130f5fa8aa7c554` |
| `NetEvolve_UI_Addendum_R7.html` | 85812 | `5a496623f085ec1c9ca5fe2624dbb4cbc4490d33e07d7e1cafd07b9ad118d241` |
| `ByeByeDPI_Work_2026-12-05.md` | 48864 | `349c570d69c010eb8566705116657ef54235f1ee941a24d031aaf8a6a4eace2a` |

## 8. Состояние раунда и источники

R9 открыт, данный файл — рабочая консолидация, не заявление о закрытии раунда или выполнении кода. При последующем закрытии заменить активный `NetEvolve_R8_Consolidated.md` этим файлом (если новых правок не будет; исторический оригинал сохраняется), остальные четыре источника оставить неизменными. Не менять источники автоматически. Evidence ZIP предназначен для Codex, не обязательный постоянный источник. Все цифры 1831 — observed report / verified archive / user observation с обозначенными ограничениями, а не новый запуск. Введённые R9 IDs, gate names и smoke matrix — инженерная детализация поручения владельца; не новые несвязанные функции.

---

# Приложение — исходный NetEvolve_R8_Consolidated.md v1.5.0 (полностью неизменённый)

SHA-256: `f2a9e06f3e6f999089d7c6c82dda475028bb6be74ff80603b68ff19fbb31a36e`

# NetEvolve — единая база знаний и ТЗ R8

**Версия базы 1.5.0 · 08.12.2026 · R8: сбор требований закрыт владельцем.**  
**R8 — Reliability & Cognitive Evolution** (рабочее название раунда). Реализация и приёмка впереди. Последняя наблюдаемая сборка: R7.1 / 1830. Документ является единым заданием Codex на завершение незакрытых обязательств и реализацию R8, а также обновлением базы знаний проекта. Не является отчётом об исправлениях.

## 0. Как использовать этот файл

1. Передать Codex этот файл в существующем рабочем репозитории NetEvolve. Использовать текущий HEAD и сохранённый прогресс; не начинать разработку заново. Сначала сверить APK, ветку, подпись, версии компонентов, фактическую матрицу R6–R7.1, изменения пользователя и уже реализованные функции. Не удалять или откатывать чужие изменения. Не считать 1830 обязательно актуальным HEAD.
2. Разделы 1–9 ниже — актуальный норматив R8. Прежняя база v1.4.1 в конце файла сохранена побайтно; её требования R1–R7.1 действуют, кроме явно уточнённых здесь мест. Исходные идентификаторы критериев, история и доказательства сохраняются. R8 закрыт только для сбора требований, не для разработки или приёмки.
3. Реализовать все 15 направлений R8, 44 позиции Cognitive Evolution и согласованные дополнения. Пересечения объединять в существующих компонентах, а не создавать новые дубли. Не включать отложенные функции (резервный маршрут, универсальный обход белых списков, автоматическую смену рабочей стратегии, произвольные тестовые команды) без нового согласования.
4. Главные приоритеты: стабильность всего приложения, доказанная работа N.A.E. в реальной сети и сохранение утверждённого дизайна. Первый локальный P0-блокер — вылет при открытии «Создание стратегий» (INC-R8-CREATE-ENTRY, §2.5/§3.4); исправление экрана не должно ожидать внешней сетевой приёмки. Работать этапами с контрольными точками и независимыми тестами. В случае BLOCKED продолжать независимые задачи, не обходить защитные условия. Не повышать production parallelism до доказанной изоляции и работоспособности одного исполнителя. Не объявлять весь раунд готовым по числу unit-тестов.
5. Владелец принял предложенные дополнения и завершил сбор правок. В рамках консолидации прежние зарегистрированные предложения включены в требования, если ранее не были явно отложены; конкретные реализации, численные бюджеты, названия внутренних классов, схемы и макеты ниже являются инженерной детализацией, которую необходимо сверить с кодом и обосновать. Приоритеты исходных 44 позиций не изменены. Допускается безопасная поэтапная реализация, но не удаление обязательств. При противоречии — документировать и не ослаблять защиту данных или валидность.

### Источники и комплектность

- Этот файл заменяет активную базу `NetEvolve_Project_Knowledge (3).md` v1.4.1. Сохранить неизменными `NetEvolve_UI_Reference_R5.html`, `NetEvolve_App_Benchmark_R6.html`, `NetEvolve_UI_Addendum_R7.html`, `ByeByeDPI_Work_2026-12-05.md`. Исторические названия исходников не являются остаточным брендингом приложения.
- R8-требования интегрируют `NAE_Cognitive_Evolution_Proposals(1).md` (44 позиции), `NetEvolve_R8_Allowlist_Diagnostics_Amendment.md` (A–E, 11 критериев), семь доменов из `NetEvolve_YouTube_Morphe_additions.txt` и согласованные сообщения раунда. Оба исходных текста включены в приложения A/B; их исторический статус «предложения» переопределён текущим разделом 0, отложенные идеи остаются отложенными.
- Raw ZIP-отчёты, APK, репозиторий и HTML-эталоны не превращены в текстовую имитацию. В разделе 8 есть реестр файлов и SHA-256, для воспроизведения приложить оригиналы при необходимости. Этот файл — единственный новый выдаваемый документ, не новый APK и не ZIP-пакет. Старые R4–R7.1 пакеты хранить как историю, не удалять. Источники и код автоматически не изменялись.

## 1. Реестр закрытого раунда

| ID | Направление | Приоритет | Связь с прежними требованиями |
|---|---|---|---|
| NE-R8-001 | YouTube & Morphe Domain Catalog | P1 | R4-003, R5-005, R5-003 |
| NE-R8-002 | Strategy Quick Picker | P1 | R5-002, библиотека и тест стратегий |
| NE-R8-003 | Adaptive Network Validation | P0 | R7-001, INC-R6-0533, INC-R7.1-0609 |
| NE-R8-004 | Research Lifecycle Integrity / NetEvolve Reliability & Diagnostics | P0 | R7-001/004, LC/CD/RL/EI |
| NE-R8-005 | App Benchmark: Live Testing | P0 | R6-001, R7-005, BT-D01–06 |
| NE-R8-006 | Benchmark Library | P1 | R6-001, BT01–16, NAE-BT |
| NE-R8-007 | Fixed Worker Mode | P0/P1 | R7-002/003 |
| NE-R8-008 | Adaptive Memory: Cognitive Knowledge | P0/P1 | R4-007, R5-007, AM-01–12 |
| NE-R8-009 | N.A.E.: Cognitive Evolution | P0/P1 | R4-007, R5-006, AE-01–09 |
| NE-R8-010 | Knowledge Exchange V2 | P0/P1 | R5-007, IE-01–09 |
| NE-R8-011 | Adaptive Memory Center | P1/P2 | R5-007, UI-01–08 |
| NE-R8-012 | Cognitive Evolution Benchmark | P0/P1 | BT07/15/16, NAE-BT-01–06 |
| NE-R8-013 | NetEvolve Identity | P1 | Ребрендинг с сохранением совместимости |
| NE-R8-014 | N.A.E. Language | P1 | Парсер, справочник, Language Registry |
| NE-R8-015 | Unified Diagnostic Export | P0 | R7-004/005, R8-004, UD-01–12 |

Принятые восемь последних дополнений: Incident Intelligence, Diagnostic Time Capsule, Smart Diagnostic Export, Diagnostic Coverage Monitor (P0), Incident Replay, Recovery Intelligence, N.A.E. Language Registry, Automatic Regression Tracking (P1). Они распределены внутри 15 направлений. Номер следующей самостоятельной правки уже относится к следующему раунду; R8 не открывать заново без решения владельца.

## 2. Baseline 1830 и доказательства

### 2.1 Сборка и статус

- Codex сообщил о сборке `1.8.2-netevolve-r7.1` versionCode 1830; диагностика называет `1.8.2-netevolve-r7.1-debug`. Commit `b07d5c4fc3430be43dba3abd476e57c24e921387`, APK SHA-256 `4af5d6b43e85770c662f026c47d1ab0f4903e266fb9ee9485893630c35ec42db`, core `ba53229`, scoring 2, memory 1, registry 1.1.0, schema 1. Эти значения подтверждены совпадением реестра и отчётов; байты APK и сертификат независимо не проверены. Совпадение ID приложения и сертификата с 1829 — сообщение Codex. Установка обновления без потери данных требует отдельной приёмки.
- По скриншоту сообщения Codex: 96 автоматизированных тестов и нативные проверки Linux, 9 из 61 критерия R7 подтверждены (до последующих физических тестов), R7.1 частично реализован; матрица конкретных 9 критериев недоступна. Последний норматив R6 — 62 исходных критерия (14/62 подтверждено ранее по сообщению Codex), R7 — 61, R4/R5 — 162 исторических записи. Не суммировать эти числа как уникальные задачи. Сверить individual status из репозитория.
- Физическое устройство HUAWEI DBY2-L09, API 31, arm64-v8a, Wi-Fi. Фактический маршрут внешнего измерения не подтверждён (`NO_ROUTE_ATTESTATION`), оператор в самих отчётах не указан; ASARTA — ранее заданный пользовательский контекст, не доказательство маршрута. VPN/исследование остановлены на снимках Benchmark. Сохранить разделение ASARTA и T2.

### 2.2 INC-R7.1-0609: внешний контроль и завершение

Research run `4a1dbb08-fbf4-4db6-bf9f-8d79c1fc0501`, session `56a4c0c4-a83c-4e67-b447-85079c227570`, 2026-12-08 03:08:48.266–03:09:14.751 UTC, 26.485 с, 14 событий. Не новый длительный исследовательский прогон: остановка на CONTROL, 0 проверенных кандидатов.

| Показатель | Попытка 0 | Попытка 1 |
|---|---:|---:|
| PID | 14304 | 14487 |
| Локальная readiness-проба | 1/1 | 1/1 |
| CONTROL planned/completed | 58/58 | 58/58 |
| SOCKS REP=0 | 50 | 50 |
| SOCKS REP=4 (host unreachable) | 6 | 6 |
| Без кода ответа, SOCKS_CONNECT | 2 | 2 |
| Проба №30 | 3004 мс | 3002 мс |
| Проба №57 | 3003 мс | 3006 мс |
| Решение | STOP_WORKER_BEFORE_RETRY | STOP_RESEARCH |
| Cleanup workerStopped | true | true |

116 контрольных проб + 2 локальные readiness-пробы. REP=0 не означает TLS/HTTP/payload PASS; REP=4 не доказывает сломанный SOCKS. Два повторяющихся no-reply ≈3 с — наблюдение, вероятный тайм-аут, причина неизвестна. Отсутствует target mapping, 56 probe records omitted в каждом пакете; одинаковые номера не доказывают одинаковые домены без сверки порядка. Новый worker после backoff, повтор не помог; `checkpointSaved=true` зарегистрировано, восстановление не доказано. Итог INFRASTRUCTURE. Закрытая сессия сохраняет `researchRunning=true`, общая сводка false, `research_probes=0` (возможное исключение control из счётчика; семантика не объяснена). Нужны end-state и типизированные счётчики.

В журнале отчёта (3) — 2 FATAL/IllegalStateException записи, в (4) — 8, добавлено 6. Времена устройства: 06:09:14.831, 06:09:18.989, 07:57:21.880, 07:57:27.645, 07:57:39.035, 08:11:14.373, 08:11:19.362, 08:13:10.870. При условном UTC+3 первая запись близка к закрытию сессии (≈80 мс), причинная связь не доказана. Обычная сессия закрывалась PROCESS_RESTARTED. Буфер `UNATTRIBUTED_HISTORICAL_BUFFER`, нет стеков, сообщений, PID/сессии/сборки отдельных ошибок; это восемь записей, не доказанные восемь аварий NetEvolve и не одна первопричина. Старый research session в обоих общих отчётах идентичен; не повторять учёт 116 проб. Проверить реальные причины в коде и на устройстве. Не ставить диагноз по совпадению времени, не утверждать загрязнение Memory без доказательств.

### 2.3 App Benchmark 1830: физические отчёты

| Сценарий | ID запуска | PASS | BLOCKED | FAIL | Время monotonic |
|---|---|---:|---:|---:|---:|
| BT12 + BT03 local | 9282050a-9e8a-47c1-8079-def3603cd4b3 | 7 | 0 | 0 | 1643 мс |
| BT01 Foundation | d0acd6c2-3700-406c-b6d8-1d430de1f988 | 9 | 0 | 0 | 2191 мс |
| BT01B Guard | 05b812df-bd50-470b-a0a0-78eac67ae241 | 1 | 2 | 0 | 381 мс |
| Всего | 3 запуска | 17 | 2 ожидаемых | 0 | — |

19/19 ожидаемых исходов, не 19 функциональных PASS и не приёмка 19 уникальных критериев. BT01B: `VERIFIED_ACTIVE_ROUTE_REQUIRED`, `PREREQUISITE_NOT_PASSED`, независимый report PASS. Когда мониторинг появится, guard должен использовать действительно невыполненную предпосылку или изолированный отказ, а не ожидать устаревший BLOCKED.

BT12 fixture `engine.verify_recovery` v1:

| fixtureId | attempts | recoveries | reserved | scored | lastInvalid | outcome |
|---|---:|---:|---:|---:|---:|---|
| clear-12 | 1 | 0 | 12 | 12 | 0 | MANUAL_COMPLETE |
| single-12 | 2 | 1 | 24 | 12 | 1 | MANUAL_COMPLETE |
| persistent-12 | 2 | 1 | 24 | 0 | 1 | SOCKS_BATCH |
| route-loss-12 | 1 | 0 | 12 | 0 | 0 | NETWORK_CHANGED |

Четыре FIXTURE, не реальные faults. BT03 `engine.verify_listener` local-control — одна реальная loopback HTTP 200, отдельный процесс, endpoint observed request; 496 мс шаг, 28 мс HTTP. BT01 повтор: 555 мс шаг, 21 мс HTTP. BT01 1829 — 595 мс/27 мс. Это локальная связность, не live route. BT01 scoring 9/15 successes, 2/5 stable, 4/5 available, P50/P95 50/90 мс, не данные оператора. CPU 3098→2867 мс, Java heap 15635056→10253696 байт, PSS 181006→162740 KiB, monotonic 2281→2191 мс: единичные измерения, не доказательство устойчивого ускорения.

BT-D01: BT01/BT01B оригинальные bytes/IDs сохранены (`ORIGINAL_UTF8_V1`), BT12+BT03 снова `R6_POSITIONAL_ALIAS_V1` (step-1…7); исходный hash сохранён, выяснить фактическую политику редактирования и mapping. BT-D02 timeline неглубокий, recovery decision events отсутствуют в Benchmark. BT-D03 очищенные стеки не подтверждены. BT-D04 local HTTP payload RX152 TX87 bytes, wire counter unavailable; не смешивать. BT-D05 scratch isolation не доказывает сохранность всех рабочих данных. BT-D06 device snapshot добавлен, context/route остаются неполными. Все шесть исходных требований сохраняются.

Registry 1830: 13 actions, 10 supported (9 автоматических, 1 manual). Новый `engine.verify_recovery` FIXTURE с четырьмя enum выше, no probes. Остальные: `scoring.verify_fixture` (scoring-mixed-01/invalid-01), `whitelist.verify_fixture` (whitelist-clear-01), `benchmark.verify_isolation`, `benchmark.verify_report`, `memory.verify_rollback`, `dns.verify_statistics`, `engine.verify_parser`, `engine.verify_listener` (local-control, max1 probe/8192 bytes), `manual.morphe_observe` (durationSeconds 1..900, collectMonitor boolean). Unavailable: `monitor.verify_route` VERIFIED_ACTIVE_ROUTE_REQUIRED; `monitor.collect` ISOLATED_MONITOR_ADAPTER_UNAVAILABLE; `dns.verify_doq` DOQ_TRANSPORT_UNAVAILABLE. Не выдумывать action ID для будущих тестов; объявлять реальные реализации и schemas. Проверки полного N.A.E., внешнего пути, обучения, масштабирования остаются не подтверждены. Регрессия 1830 исчерпала почти все автоматические возможности; повтор без изменений не требуется.

### 2.4 Импорт памяти и белые списки

Документ Cognitive Evolution сообщает скриншот 06:45: 72 observations, 57 strategies, 1 context, 0 imported, 98 КБ, «Операция с памятью не завершена». Это сообщение источника, не самостоятельно проверенный скриншот и не доказательство валидности записей. Сам `NAE_Research_Evidence_R1.json` не предоставлен. Если импортировался этот файл, он описан как исследовательский JSON, не нативный `.nek`; нельзя делать прямой импорт без проверки. Не утверждать, что ошибка Memory вызвала IllegalStateException. Старый whitelist 360/360 + «Тест не завершён» — отдельный дефект разделения execution/verdict, R5-008 остаётся. Реальный allowlist T2 пока не наблюдён документально; не обещать универсальный обход.

### 2.5 INC-R8-CREATE-ENTRY — вылет при открытии «Создание стратегий» (P0)

**Новое уточнение владельца при закрытии R8, 08.12.2026:** последние вылеты из диагностического отчёта (4) связаны с разделом «Создание стратегий»: при нажатии на этот раздел приложение сразу вылетает. Это пользовательское наблюдение, приложен скриншот точки входа. Существенно: речь о переходе на экран, до явного запуска нового исследования. Не требовать повторного вылета от пользователя ради подтверждения уже сообщённого симптома. Сборка по контексту — 1830; отдельно зафиксировать фактическую версию при developer reproduction. Точное состояние VPN, Memory, checkpoint, конкретный класс/строка и соответствие каждому из восьми FATAL записей не установлены. Новая информация локализует сценарий, но не устанавливает причину IllegalStateException и не доказывает, что все восемь записей относятся к одной ошибке. Не объединять автоматически с INC-R7.1-0609 (внешний контроль).

**Impact:** блокирует доступ к базовой функции создания стратегий даже без начала сетевых измерений. Поэтому P0, первый этап разработки, независимо от устранения внешнего SOCKS, масштабирования и реализации обучения. Уточнение не создаёт шестнадцатую правку: R8-004/005/009/015, BT06/BT12/BT16. Нормативные действия и критерии ниже.

## 3. Нормативные требования R8 (15 направлений)

### 3.1 NE-R8-001 — YouTube & Morphe Domain Catalog (P1)

Добавить в заводской список YouTube семь точных имён, с дедупликацией относительно реально существующего каталога. Не менять прежние пользовательские списки, сохранённые версии каталогов, историю, frozen run. Расширить все общие потребители каталога (ручной тест, создание/улучшение, мониторинг, аналитика, Benchmark) через единый источник, миграция по устойчивому ID, не имени. Ожидание исходного заводского списка 22→29 ресурсов, при 3 повторах 87 проб; если уже есть совпадения — фактический размер и причина, не дублировать. Снимок пользователя уже показывал 29, происхождение этих записей не доказано.

| Домен | Назначение | Категория |
|---|---|---|
| yt4.ggpht.com | региональная подмена URL аватаров/изображений сообщества в Morphe | Images |
| oauth2.googleapis.com | OAuth | Доп. функции / авторизация |
| returnyoutubedislikeapi.com | Return YouTube Dislike | Доп. функции |
| sponsor.ajay.app | SponsorBlock и DeArrow branding | Доп. функции |
| dearrow-thumb.ajay.app | DeArrow thumbnails | Доп. функции |
| raw.githubusercontent.com | AiSList и changelog | Служебные |
| api.aisloplist.com | отправка предложений AiSList | Служебные |

Историческая проверка исходников MorpheApp/morphe-patches, main commit `49488bb3cdfca4b87a72edac553f19eec1c5bf82` (по предыдущему исследованию, не повторная проверка текущего HEAD): `BypassImageRegionRestrictionsPatch.java`, `OAuth2Routes.java`, `ReturnYouTubeDislikeRoutes.java`, `Settings.java`, `DeArrowBrandingRequest.java`, `AiSListRequester.java`, `AiSListSubmitRequest.java`, `PatchesUpdateNoticePatch.java`. Patch redirect `yt3|lh[3-6]|play-lh` на `yt4.ggpht.com` относится к avatar/community images, не обычным i.ytimg.com previews. Фактические запросы установленной сборки Morphe неизвестны. `lh3–6.googleusercontent.com`, `play-lh.googleusercontent.com` и соответствующие ggpht варианты — кандидаты после подтверждения использования, не обязательные новые домены. Не добавлять сайт разработчика без необходимости. Не выполнять вход, голосование, отправку данных или другие изменяющие операции ради проб; использовать зарегистрированный безопасный метод. Отдельная категория необязательных сервисов: доступность extras не должна завышать/занижать подтверждённую работу core playback, video, images; показать per-category и отдельно полный каталог. Версионировать scoring/profile; старые 22 targets не пересчитывать по новой схеме без raw данных. Исторический S14.39 и превью не считать исправленными лишь по расширению каталога.

### 3.2 NE-R8-002 — Strategy Quick Picker (P1)

На экране тестирования стратегий рядом с заголовком поля ввода — кнопка «Из библиотеки» / From library. Переиспользовать общую библиотеку, folders/pins/recent и поиск по названию/аргументам. Поддержать выбор нескольких стратегий из разных папок, предварительный выбор и подтверждение «Добавить» (по умолчанию) или «Заменить» (явно), исключение точных дублей при добавлении без потери введённого текста. Один аргументный набор на строку согласно действующему формату, кавычки/пробелы/порядок сохраняются. Не автозапускать тест, VPN, не применять стратегию на главной, не менять domains/profile. Пересчитать план стратегий/ресурсов/проб; пустой/невалидный ввод объяснить. В улучшении стратегии использовать тот же picker в single-select режиме. Если есть stopped run, его checkpoint и frozen input не меняются при редактировании нового draft; «Продолжить» использует исходный план. Сохранить UI state при back/rotation и RU/EN. В узком режиме диалог/лист, в широком адаптивная область в рамках текущей дизайн-системы. Не создавать вторую библиотеку или копии стратегий.

### 3.3 NE-R8-003 — Adaptive Network Validation (P0)

INC-R6-0533 (исторический 1/12), INC-R7.1-0609, D07–D09/D12. Исправить фактический внешний измерительный тракт, не повышать порог ошибок без установления причины. Одно центральное Evidence Gate для Scoring/Memory, не альтернативная формула. Воспроизвести 0/12, 1/12, persistent, route loss на реальных production handlers в изоляции; отдельно найти соответствие проб №30/57 целям, методам, последовательности, worker, timeout. Проверить сроки/места тайм-аутов и guard. Разделять raw observation, классификацию, гипотезу, подтверждённую причину.

- **Preflight:** spawn/readiness, TCP listener, SOCKS greeting/auth если применимо, CONNECT reply/timeout/malformed, DNS/TCP/TLS/HTTP/payload, cancel/cleanup, фактический маршрут и контекст. Сначала один worker, local control, затем внешний согласованный контроль с доказанной доступностью в текущей среде. Не требовать доступности всех ресурсов. Если контроль недоступен/неизвестен, статус unknown/BLOCKED/infra reason по доказательствам, не автоматически поломка исполнителя. Не начинать поиск без валидного тракта и исходной оценки. Не обходить Android permissions, не рекурсировать через VPN, не отключать чужой VPN.
- **Стадии и идентичность:** run/session/process/worker instance/attempt/probe/candidate/resourceId, method, phase, sequence, catalog version, build/core/language/scoring versions, timeout/deadline, timestamp UTC + monotonic, context/route attestation, stage, raw response/error code, latency, validity reason, outcome, retries/cleanup. Контрольные, исследовательские, повторные, не начатые и отменённые пробы отдельно; счётчики planned/attempted/completed/valid/success/failure/invalid/pending/retries с понятными знаменателями. Baseline/provisional/confirmed отдельно. Null/unknown не 0. REP=4 host unreachable и CONNECT timeout без REP не объявлять одинаковой protocol violation.
- **Adaptive Timeout:** измерять latency distribution и выбирать ограниченный policy по контрольным результатам; фиксировать версии/фактические параметры, одинаковые условия сравнения фаз, смена policy — новый context. Не подгонять timeout под победителя; per-request deadlines и bounded retry не вводят глобального лимита обычного N.A.E.
- **Endpoint Health Monitor, Control Health History, Failure Correlation, Target Validation, Independent Control:** зарегистрированные безопасные независимые контроли, история доступности, проверка пригодности целей и обнаружение повторяющихся сбоев по endpoint/stage/worker. Не путать временную недоступность цели и infrastructure failure. Нет доверенного контроля — нет заключения о причинах. 
- **Context Drift Detection:** изменение сети/маршрута/фактических аргументов/политики замеров прекращает сравнимый этап, отделяет новый context. После подтверждённой остановки/cleanup, bounded recovery/backoff, local+external controls, новая попытка; не дописывать неполный старый batch. Отдельный incident/cause, без поздних событий и двойного учёта. Невалидные измерения не входят в scoring и learning. Сохранить valid checkpoint/history/original.
- **Deep Response Validation:** на собственном/разрешённом тестовом HTTPS endpoint зарегистрировать объекты (предложено 4 и 64 КиБ, это не пороги фильтра) и фиксированные versioned length/SHA-256; корректная TLS-проверка, полный потоковый ответ, length/hash, исключение неявного cache, явно определить сжатие/redirect policy. HTTP 200 с обрезанным или подменённым содержимым, незаявленным redirect, ошибкой сертификата или hash mismatch не PASS. Не сохранять body или пользовательский трафик. Не применять фиксированный hash к произвольному динамическому контенту. Нет разрешённого сервера — внешний объект BLOCKED, использовать только изолированные fixtures/developer controls, не выдумывать адрес.
- **Differential Strategy Testing (совместно R8-005/006):** один и тот же verified network/context/catalog/targets/method/DNS/transport/budget, actual baseline без локальной стратегии и candidate с выбранной стратегией. Не подменять Т2 фазу Wi-Fi сравнением; Wi-Fi лишь дополнительный контроль доступности сервиса, при tether/unknown отметить. Отдельные повторные сессии, по возможности сбалансированный порядок фаз, не считать повторы внутри сессии независимыми. На каждой паре показать fail→pass, pass→pass, pass→fail, fail→fail, invalid/excluded и причину. Нулевой знаменатель — unknown. Доступность, stability, latency, resource/QoE отдельно, регрессии критичных целей не скрывать агрегатом. Paired Evidence — связь фаз через IDs, full raw evidence. Manual Morphe: launch, устойчивое воспроизведение, превью отдельно; 4K/качество только реальная наблюдаемая метрика или manual, не вывод из HTTP/байтов.
- **Result card:** три независимых поля: execution (завершено/прервано/не запущено), сетевой вердикт существующего классификатора (признаки есть/нет, технически недоступен), эффект стратегии (помогла в прогоне/улучшение не подтверждено/хуже/сравнение недоступно); повторное подтверждение отдельно. Объяснение проблемной стадии, пары/знаменатели, direct evidence links. Не заменять R5-008 классификатор одним объектом, не создавать третий сетевой класс. При 360/360 execution корректен даже если verdict unknown; сохранить действующие группы A32/B33/C55, пороги и независимые проверки прежнего норматива. Partial Retest прикрепляет новую уточняющую пробу к исходному отчёту, не переписывает результат и не делает пару автоматически валидной. Evidence Traceability до конкретных измерений. Benchmark не пишет в рабочую Memory даже валидные наблюдения. Полевая диагностика не обещает универсальную работоспособность или обход: если сеть не пропускает пакеты к адресу/транспорту, локальная обработка не создаёт маршрут. Резервный маршрут отложен.

### 3.4 NE-R8-004 — NetEvolve Reliability & Diagnostics (P0)

Включает Research Lifecycle Integrity, Crash Diagnostics V2, Flight Recorder, Reliability Center, Incident Intelligence, Diagnostic Time Capsule, Diagnostic Coverage Monitor и Recovery Intelligence. Одна инфраструктура событий/сессий из R7-004, общие collectors для R8-015, без параллельных журналов. Охват всего приложения: Kotlin/Java, native, VPN/SOCKS, network, N.A.E., worker, memory, UI, DB/file, background/service/permission, OS signals, unknown. Не обещать распознавание всех реальных ошибок; явно описывать unavailable/partial и missing reason. Стабильность обеспечивается корректным состоянием и устранением причин, не поглощением исключений.

**LC — lifecycle:**

| ID | Механизм | Обязательное поведение |
|---|---|---|
| LC-01 | Lifecycle State Machine | единый источник состояния; explicit Idle/Preflight/Running/Recovering/Pausing/Paused/Stopping/terminal, reason и epoch; UI, service, summary, checkpoint согласованы |
| LC-02 | Atomic State Transition | сериализация переходов и инварианты, единый terminal commit, durable state до/после cleanup с phase labels |
| LC-03 | Idempotent Cleanup | повтор stop/close/cancel безопасен, ресурсы освобождает владелец, подтверждение teardown |
| LC-04 | Concurrency Protection | защита совместных start/stop/reset/import/export/rotate/network callbacks; без deadlock, блокировки UI или double release |
| LC-05 | Task Ownership | structured concurrency, run/worker generation ownership, cancel/join на безопасной границе |
| LC-06 | Stale Event Protection | поздние результаты старого run/attempt/worker не меняют новый state, scores, memory |
| LC-07 | Crash Recovery | после restart reconcile actual process/service state, partial journal, checkpoint, no silent autostart VPN |
| LC-08 | Exception Isolation | bounded recovery на границе компонента, критическая ошибка останавливает affected operation, не blanket catch |
| LC-09 | Checkpoint Integrity | version/hash/atomic write, восстановление последней корректной точки, RNG/queue/context/counters, не воскрешать после reset |
| LC-10 | Lifecycle Audit | воспроизведение IllegalStateException, аудит стека/кода, доказанный invariant violation, регрессия |

**CD — crash diagnostics:** CD-01 очищенный полный доступный stack и cause chain; CD-02 message/class/method/line if available; CD-03 build/process/session; CD-04 last operation; CD-05 recovery after crash; CD-06 stack fingerprint grouping (P1); CD-07 N.A.E. state reconciliation; CD-08 история critical errors (P1). Остальные P0. D10/D11/D13 относятся сюда. Сверить crash records со сборкой и процессом, не присваивать legacy buffer текущей версии. Отдельно проверить stop/close session, coroutine cancellation, native process/socket teardown, simultaneous transitions, memory import/export, Android lifecycle. Это гипотезы аудита, не диагноз. 

**Обязательное целевое исправление INC-R8-CREATE-ENTRY (P0).**

1. Найти фактическую точку входа «Создание стратегий» (navigation/Activity/Fragment/Compose или иной реально используемый механизм), восстановить цепочку click → navigation → screen initialization → state/model binding → first render. Сначала воспроизвести на базовом commit/сборке 1830 либо документально эквивалентном baseline; при недоступности отметить BLOCKED. Сверить exact source stack, `IllegalStateException.message`, cause/suppressed и build-specific symbols; не выдумывать класс или строку. Проверить отличия веток «Создание» и «Улучшение», состояние DI/repository, saved instance state, навигацию, lifecycle корутин, восстановление незавершённого исследования, состояние хранилища и форматов, темы/локализацию/форматирование, UI thread. Это гипотезы аудита, не диагноз. Воспроизвести дефект в developer regression до фикса, установить нарушенный инвариант или доказанную причину; сохранить отрицательный контроль и commit исправления.
2. Открытие экрана отделить от запуска N.A.E.: безопасный initial state, создание/подписка модели с корректным lifecycle, работа с диском/БД и тяжёлые вычисления вне main thread, явные loading/empty/error/ready states. Отсутствие сети, неподтверждённый внешний маршрут, недоступная Memory, пустой каталог, отсутствующий или несовместимый checkpoint не должны вызывать краш при навигации. При неисправной зависимости — доступный экран или понятное диагностическое состояние с повтором/возвратом, без fake ready; восстановление/пауза по прежней политике. Не скрывать проблему удалением секции, blanket catch, очисткой пользовательской памяти, сбросом библиотеки или принудительным отключением защит. Вход не запускает исследование, VPN или worker pool сам по себе и не меняет frozen run; запуск только по отдельному явному действию, с обязательным preflight. Уже идущий/остановленный run не повреждается переходом.
3. До перехода и на стадиях initialization записывать лёгкие безопасные breadcrumbs: navigation operation ID, source/target screen ID, build/process/session, relevant state/checkpoint presence и version, dependency readiness, init stages, first render, failure/terminal event. Если процесс умирает — попытаться восстановить доступные собственные exit info/stack и связать с последней операцией, отметить недоступные сведения. Не выполнять тяжёлую диагностику на главном потоке. Экспорт из независимого доступного раздела, даже если создание стратегий заблокировано, с явной ссылкой на incident ID (R8-015). Не выдавать breadcrumb correlation за доказанную причинность.
4. **Приёмка без сети как предпосылки открытия:** cold/warm start; из Лаборатории открыть «Создание стратегий», дождаться доступного UI, вернуться и повторить; проверить экран при выключенном VPN и без сети, при корректной сети, при прежнем stopped checkpoint и доступной/недоступной Memory, с имеющимися migrated пользовательскими данными, на изолированном empty fixture, при повторном/быстром нажатии, back, rotation/recreation, process restoration, обе темы и RU/EN, wide/narrow. Состояние работающего исследования и настройки не изменены; конфигурация/ввод сохраняются. Проверить, что явный Start вызывает корректный preflight или объяснимый отказ, а не аварийное завершение. При недоступном внешнем маршруте live creation остаётся BLOCKED, но navigation regression должна проходить независимо. Воспроизводимая ошибка должна исчезнуть на физическом Huawei; предложенный минимальный smoke — 10 последовательных циклов вход/выход плюс отдельные варианты выше, не статистическая гарантия отсутствия будущих сбоев. Данные не очищать для достижения PASS. Сверить доступные журналы/exit info, actual UI and resource state, hashes защищённых данных с допустимыми изменениями отдельно. Если причина или физическая проверка недоступны, не закрывать инцидент и не заявлять исправление только по отсутствию новой записи.

**RL — надёжность:**

| ID | Механизм | Требование |
|---|---|---|
| RL-01 | Global Error Boundary | обработка ожидаемых ошибок на границах задач; сохранять исходную cause, не suppress fatal corruption/cancellation |
| RL-02 | Component Isolation | ограничивать распространение сбоя, изолировать worker/store/task |
| RL-03 | System Watchdog | heartbeat/progress для UI/worker/jobs, отличать допустимое ожидание, pause и зависание; watchdog не перезапускает бесконечно |
| RL-04 | Resource Governor | общая политика CPU/RAM/PSS/thermal/storage/battery/network, OS signals unavailable → null |
| RL-05 | Resource Leak Detection | учёт принадлежащих процессов/сокетов/файлов/coroutines, after-cleanup invariant, тесты роста ресурсов |
| RL-06 | Circuit Breaker | bounded failures, cooldown, controlled health check, явное degraded state, без обхода защит |
| RL-07 | Adaptive Recovery | только проверенные разрешённые recovery actions, контекст, retry budget/backoff, результат и rollback |
| RL-08 | Safe Mode | после подтверждённого crash loop предложить безопасный запуск без auto-resume проблемных задач; доступ к стратегиям, настройкам, диагностике, backup; явный выход |
| RL-09 | Transactional Protection | атомарные транзакции данных, crash-safe migration, rollback, no destructive recovery |
| RL-10 | Runtime Invariants | дешёвые критические проверки состояния, расширенные по уровню; логические ошибки без exception |
| RL-11 | Startup Integrity Check | согласование хранилищ/версий/незакрытых сессий/ресурсов и состояний с ОС; не блокировать UI тяжёлым I/O |
| RL-12 | Graceful Degradation | недоступный компонент не ломает независимые функции; явная причина, не fake success |

**EI — обнаружение и анализ:**

| ID | Механизм | Требование |
|---|---|---|
| EI-01 | Unified Error Registry | типизированный единый error event schema, stable IDs/version |
| EI-02 | Error Classification | source, stage, severity, recoverability, observed/unknown/cause confidence; сетевой timeout не обязательно critical |
| EI-03 | Error Fingerprinting | нормализованный тип+stack+component/version, count first/last; не объединять разные причины без доказательств |
| EI-04 | Full Stack Capture | очищенные доступные Java/Kotlin frames, causes/suppressed, mapping по сборке |
| EI-05 | Execution Breadcrumbs | ограниченная долговечная хронология перед отказом |
| EI-06 | State Snapshot | существенные state/queue/worker/resource/route facts, timestamps/scope |
| EI-07 | Native Crash Analysis | собственные процессы, доступные signal/tombstone/exit info, symbolication artifacts per build |
| EI-08 | ANR Detection | различать watchdog suspected stall и системный ANR, recovery on next start |
| EI-09 | Silent Failure Detection | противоречивые счётчики, неверные переходы, некорректный scoring, отсутствие прогресса при ожидаемой работе |
| EI-10 | Cross-Component Correlation | build/process/session/run/attempt/worker/operation evidence, не только время |
| EI-11 | Root Cause Candidates | explainable rule-based hypotheses и missing evidence; диагноз только по доказательствам |
| EI-12 | Build Error Tracking | сопоставление известных ошибок между сборками, новое/повторное/не наблюдалось/не проверено |

Android: использовать доступные `ApplicationExitInfo` API30+ и данные native crash API31+ для собственных процессов, с проверкой реальной доступности/retention/OEM. Не заявлять доступ к любым системным логам/чужим процессам. Хранить соответствующие buildId/native symbols и mapping обфускации в developer artifacts, не выдавать сырые секретные дампы. StrictMode в debug/developer tests, проверка main-thread blocking, не отключать защиту для скрытия R4 NetworkOnMainThreadException. Проверить Android min API fallback; OOM/kill могут не позволить записи, ограниченный best-effort last event, восстановление на следующем запуске. Не выполнять тяжёлый I/O/блокирующие locks/выделение больших объектов в crash handler.

**Flight Recorder и Diagnostic Time Capsule (P0).** Bounded ring/event journal, durable incremental записи асинхронно, sequence/UTC/monotonic/process segment, связь операций. При critical trigger зафиксировать защищённый slice до/при/после отказа; предлагаемые интервалы 120 с до и 60 с после, реальные лимиты конфигурируемы и измерены, пропуски/omitted reason. После kill — доступные сведения next start, не выдумывать after. Dedup повторов, сохранить count и first/last; защита critical evidence от TTL до осмысленного retention/export, квоты и явная очистка; не бесконечно удерживать диск. Не хранить пользовательский payload, приватные URL/токены или содержимое других приложений.

**Incident Intelligence (P0).** Стабильный incidentId объединяет связанные error events с raw refs; первичная причина отдельно от вторичных симптомов, статус suspected/confirmed/unknown, причинная связь по ownership/cause/trace, не по времени исключительно. В каждой сборке сохранять идентичность/версию fingerprint и исторические доказательства. Incident Replay (R8-005 P1) — replay безопасных внутренних transitions/fixture responses, не обещание воспроизведения реальной сети; recovery intelligence (P1) — статистика успеха разрешённых действий по error class/context, отдельная от обучающей Memory, без автономного нового кода/изменения стратегии или политик.

**Diagnostic Coverage Monitor (P0).** Реестр обязательных источников, heartbeat/readiness, source/availability, sequence gaps, lost events/queue overflow, dropped reason, last seen, test coverage by event type. Не считать отсутствие журнала доказательством стабильности. Разделять collection coverage и долю пройденных controlled capture tests; реальный неизвестный знаменатель не превращать в процент. Проверять отказ самого recorder/export и деградацию без каскада. Нагрузка ограничена, не блокировать UI/worker.

**Reliability Center UI.** Внутри «Инструменты → Диагностика», без шестой вкладки: здоровье компонентов (actual/unknown), критические записи, уникальные fingerprints/подтверждённые причины отдельно, recoveries, crash-free sessions/uptime with scope; filters severity/build/session/time/component/incident, search, details/cause/stack/source/action/related tests, copy safe details, export, Flight Recorder, self-check, history; Safe Mode и причины ограничений. Использовать существующие Diagnostic Sessions (clear current/archive/selective/new session/snapshots/markers), защищать canonical histories/Memory/active evidence; старые отчёты immutable. Стандартный default + расширенный + исследовательский уровни; критические errors и доступные стеки всегда, более подробные stages/metrics/invariants по уровню. Отсутствие stack явно. RU/EN, доступность и адаптивность.

**Метрики надёжности:** crash-free sessions, MTBF (только наблюдаемое время и определённый отказ), MTTR, Error Capture Coverage (число зарегистрированных предусмотренных fault cases / число исполненных, цель 100% на контролируемых сценариях), Diagnostic Completeness (по обязательным полям с availability), Recovery Success Rate (успешные проверенные восстановления / допущенные попытки), Diagnostic Overhead (сравнимый baseline CPU/PSS/latency/storage/valid probes), Regression Rate (повторные подтверждённые дефекты / проверенные исправленные). Не обещать 100% capture всех реальных отказов, публиковать выборку/причины отсутствия метрики.

### 3.5 NE-R8-005 — App Benchmark: Live Testing (P0)

Завершить R6/R7 benchmark как реальный локальный инструмент проверки, а не набор успешных FIXTURE. Единый Runner/Capability Registry/Test Library/isolated stores/Telemetry/Report; реальные production adapters с независимым oracle. Сохранить протокол `.netest` и guards: strict schema, зарегистрированные действия/параметры/fixtures, версии, prerequisites, safety class, лимиты, явный start, без произвольного кода/команд/URL/path/reflection; no implicit changes VPN/network/production configuration. Для новых действий обновить фактический registry, схемы, help, import validation, effective plan; при отсутствии реализации — BLOCKED с reason. Не придумывать action IDs в этом ТЗ. Benchmark не пишет в рабочую Memory, не удаляет saved strategies, не перезаписывает настройки даже временно; real network changes только по локальному явному согласию и проверяемой изоляции/rollback. Отдельный developer harness для действий, невозможных/небезопасных внутри приложения. Бюджеты Benchmark конечны, не вводить их как скрытые общие ограничения обычного N.A.E.

**Приоритет реализации:** сначала локальный smoke BT06/BT12 по INC-R8-CREATE-ENTRY (click-to-screen, без network gate), затем BT03 внешний one-worker tract и контроль полного HTTPS объекта (R8-003), BT12 реальные controlled faults/lifecycle, BT02 активный мониторинг + manual Morphe и сопоставимость, BT04 полный lifecycle, BT05/06 улучшение/создание, BT07 память, BT13 endurance, BT14 scaling после gate. Differential Strategy Testing — стабильный versioned scenario в App Benchmark, обе фазы и безопасная route attestation, отчёт и 11 критериев из приложения B. Остальные BT08–11/15/16 не отменяются. Повторно пройти BT01/BT01B на новой сборке; не считать прежний PASS автоматически перенесённым. Раздельные FIXTURE, INTEGRATION, LIVE, MANUAL, DEVELOPER; реальный localhost INTEGRATION не LIVE. Не выдавать автоматический результат о 4K без manual/actual client metric.

**BT-D01–06** закрыть по R7: original bytes+IDs если safe; при необходимой redaction отдельный original hash/representation hash и stable mapping, явная политика, не обезличивать безопасные ID без причины; проверить BT12 custom case. Timeline/engine_events/memory_events/diagnostic sessions detail, actual stages, decisions, retries, invariant and omissions. Доступные очищенные стеки, реальные traffic scopes (endpoint payload ≠ wire traffic), доказательство isolation от всех protected production stores/settings, device/network/actual route/context snapshots, unknown reasons. Полная ZIP evidence manifest/checksums; независимый пересчёт raw measurements, assertions, coverage, attempts; не скрывать failed initial attempt итоговым PASS retry.

**Reliability Benchmark** (12 групп, расширение BT12/13/16, не отдельный Runner): Crash Recovery Test; ANR Detection Test; Memory Pressure Test; Storage Failure Test; Resource Leak Test; Concurrency Stress Test; Error Capture Test; Error Classification Test; Safe Mode Test; Diagnostic Overhead Test; Endurance Test; Fault Injection Test. Контролируемые faults в изолированных stores/adapters, реальный Android crash/kill/ANR/lifecycle в developer harness, не на рабочих данных/основном VPN. Проверять повторный start/stop/двойной stop, отмену во время Preflight/recovery, network loss, late result, экран rotation/recreation, process restart, транзакции импорта, отсутствие утечек и двойного учёта. Отдельно fault in diagnostics, lost queue, truncated report, disk full, write failure, cancelled export, stale callbacks, clock jump, resource pressure, fail-safe без бесконечных перезапусков. Negative controls должны доказать способность теста зафиксировать FAIL. Доказательства в изолированном контексте, реальные физические испытания маркируются отдельно. Порог capture 100% предусмотренных исполненных контролируемых fault cases, не 100% всех возможных ошибок. Метрики overhead сравнивать в повторных равных условиях, с обоснованными budgets, не снижать достоверность проб.

**Регрессия входа в создание стратегий (P0):** в BT06/BT12/BT16 добавить стабильный leaf test/criterion для открытия экрана, ожидания первого доступного состояния, back/повторного входа и проверки отсутствия непредусмотренных изменений. Это не подмена теста реального создания стратегии. Реальная навигация/Android lifecycle проверяется инструментальным UI test/developer harness и ручной приёмкой на Huawei; внутренний App Benchmark может проверять state/controller через production handler только при изоляции и фактической регистрации действия. Не изобретать action ID и не выдавать fixture за реальный UI PASS. Добавить проверку предыдущего дефекта в «Проверка ранее исправленных ошибок» после доказанного воспроизведения/фикса. Отдельно fault injection missing dependency, malformed/stale checkpoint, concurrent transition на изолированных копиях. Сохранить результат при аварии и восстановить диагностику после next start. Код исправления, тест до/после и physical evidence связать с INC-R8-CREATE-ENTRY.

**Incident Replay (P1):** из incident capsule подготовить replay только безопасных internal states/transitions, recorded non-sensitive outcomes или fixtures, версия N.A.E. Language, exact/normalized args/hash (если privacy safe), worker config/context, seed/order, state changes, reason; явно фиксировать gaps. Offline deterministic replay не доказывает live сетевое поведение. Не исполнять произвольный код из diagnostic archive. **Automatic Regression Tracking (P1):** каждому установленному/исправленному дефекту stable defect/criterion/test IDs, reproduction case, negative/positive control, commit fix, actual evidence, coverage and status. Встроить подборку «Проверка ранее исправленных ошибок» в библиотеку, не автогенерировать непроверенный executable из журнала. Если тест ещё не реализован или физическое воспроизведение недоступно — TODO/BLOCKED. Не объявлять root cause resolved только по отсутствию новой записи.

### 3.6 NE-R8-006 — Benchmark Library (P1; доступность и безопасность P0)

В App Benchmark встроить библиотеку «Заводские / Мои / Избранное»; все стандартные 17 групп (BT01, BT01B, BT02–BT16) доступны из коробки без внешнего импорта. Добавить Differential Strategy Testing, Reliability/Regression collection и NAE-BT-01–06 как совместимые подгруппы/сценарии существующих BT, без дублирования смыслов и без вымышленных action IDs. Для невыполнимых групп карточка с missing action/prerequisite и честным BLOCKED, без запуска заглушки как PASS. Стандартные группы:

| Группа | Цель |
|---|---|
| BT01 | Foundation / базовая регрессия |
| BT01B | Capability Guard |
| BT02 | Практическая достоверность Scoring, baseline vs actual monitor |
| BT03 | Local + external isolated SOCKS и route validation |
| BT04 | Целостность полного цикла N.A.E. |
| BT05 | Улучшение сохранённой стратегии |
| BT06 | Создание стратегии |
| BT07 | Adaptive Memory / безопасный import, learning, rollback |
| BT08 | Мониторинг и аналитика |
| BT09 | DNS и transport support |
| BT10 | Белые списки, execution/verdict, paired evidence |
| BT11 | Библиотека, миграция, защищённые данные |
| BT12 | Стабильность, faults, lifecycle, recovery |
| BT13 | Производительность, overhead, endurance |
| BT14 | Изоляция и масштабирование исполнителей |
| BT15 | Эффективность накопленного опыта |
| BT16 | Комплексная регрессия |

Search by ID/title/purpose, category/availability/evidence filters, details with revision, prerequisites, expected time/budget (оценка, не гарантия), previous result only matched revision/context. Выбрать один/несколько; последовательная очередь, preview, finite budget sum, per-run consent for impactful live actions, stop/pause/dependency handling; итоговый комплексный отчёт с отдельными run IDs и результатами, без смешивания contexts. Повторно используемые imported `.netest` хранить в «Мои» после schema validation; optional export/import сохраняются, factory immutable/versioned, copy/edit user scenario separate. Stable scenarioId/stepId/version, при обновлении не перезаписывать historical original bytes/results; actual capabilities govern availability. Все шесть прежних modes (quick/standard/full/load/regression/custom) сохраняются, не путать profile с библиотекой.

Принятые расширения: Benchmark Favorites (pins), Benchmark Collections (пользовательские наборы с порядком), Benchmark Versioning (ревизии и сопоставление), Smart Benchmark Selection (объяснимая рекомендация по incident/defect, без автозапуска), Quick Retest (выбор failed cases с dependencies, новый отчёт, не перезапись), Benchmark Queue (последовательный scheduler, stop/skip semantics). Сохранить choices/scroll при rotation, RU/EN, wide/narrow. Один источник scenario catalog, не создавать отдельную библиотеку каждой функции. Неподдерживаемые тесты видны, но не имитируют реализацию. Заводской пакет валидируется на сборке по действующему registry.

### 3.7 NE-R8-007 — Fixed Worker Mode (P0/P1)

Ручной режим означает **фиксированный пул**, а не верхний предел. В настройках создания/улучшения — «Исполнители»: Adaptive (автоматически меняет число в пределах max) и Fixed (requested N), значения 1/2/4/8 согласно R7; сохранять и отображать selected mode, requested/max, admitted/ready/active/busy/idle, cap reason и фактическую очередь. Например, Fixed 4 создаёт ровно четыре независимых исполнителя при доказанной изоляции и достаточных ресурсах; каждый получает свою задачу, при отказе — bounded repair/replacement до 4, не работает скрытно постоянно втроём. Допустим временный idle при отсутствии задач, preflight/readiness и teardown, финальное независимое подтверждение одним worker; эти состояния явно обозначаются и не считаются нарушением фиксированного режима. При недостатке ресурсов, перегреве, недоказанной изоляции или критическом сбое безопасная пауза/остановка и ясная причина, пользователь может явно выбрать меньший уровень/Adaptive; не молчаливое downgrade и не отключение hard safeguards. В Adaptive сохраняются прежние hysteresis, scaling/load balancing/health/concurrency/resource policies; safety guards общие для обоих режимов. Динамическая смена режима/числа только на безопасной границе либо для следующего run с preview, без повреждения frozen plan/checkpoint; точная UX политика — инженерная деталь.

BT14: сначала доказать один production worker external+endurance, потом 2→4→8 local isolation → live на допущенных уровнях. Изоляция реальных native states/process/socket/port/args/queue/results, actual route no VPN recursion, cleanup/cancel, fault of one worker не загрязняет других, bounded global inflight probes отдельно от workers. Fixed 1/2/4/8: фактически создано N, workload достаточен, no ordinary adaptive shrinking, replace failed worker, safe block unavailable; Adaptive: реальные изменения на подтверждённых уровнях, cooldown, resource protection. При невозможности доказательства production cap остаётся 1 (или меньший доказанный уровень), без fake PASS. Сравнение одинакового бюджета/context/profile, valid probes/min, confirmed candidate throughput, latency, CPU/PSS/thermal, queue/retry/invalid, не обещать линейное ускорение. Сохраняются восемь механизмов R7-002 и RU «Исполнители» / EN Workers.

### 3.8 NE-R8-008 — Adaptive Memory: Cognitive Knowledge (P0/P1)

Расширить существующее защищённое хранилище R5-007, не создавать параллельную обучающую БД. Сохранять девять типов знаний и все прежние гарантии изоляции, приватности, provenance, backup/atomic migration/reset double consent. 12 позиций AM (приоритеты исходного реестра):

| ID | Механизм | P | Требование |
|---|---|---|---|
| AM-01 | Contextual Memory | P0 | context по оператору, типу подключения, route, target/service/catalog/profile, versions, времени и условиям; не объединять ASARTA/T2 |
| AM-02 | Evidence Validation | P0 | общий Evidence Gate, происхождение, valid/complete/comparable; invalid не учит и не является negative knowledge |
| AM-03 | Strategy Reconstruction | P0 | raw args, lossless parse/normalized representation, hash, language/core version, lineage; восстановить оригинал; canonicalization не меняет семантику |
| AM-04 | Historical Knowledge | P0 | импорт прежних исследований, provenance и raw references, неполное только hypothesis/quarantine, не переписывать исходники |
| AM-05 | Parameter Memory | P1 | оценки аргументов/значений с context, sample size, uncertainty, evidence; correlation ≠ causation |
| AM-06 | Interaction Memory | P1 | наблюдаемые совместимости/взаимодействия, paired ablation и проверка конфликтов |
| AM-07 | Negative Knowledge | P1 | валидные подтверждённые неудачи, scope/aging; не путать infra/cancel/unknown с плохой стратегией |
| AM-08 | Cross-Network Learning | P1 | перенос только hypotheses, local validation перед confirmed, не переносить score |
| AM-09 | Regression Memory | P1 | traceable parent/child mutations, доказанные ухудшения при comparable context |
| AM-10 | Performance Learning | P1 | отдельно валидные network metrics, observed QoE (manual/real measurement), resource/performance; не делать вывод о видео по HTTP |
| AM-11 | Knowledge Confidence | P0 | уровни L0–L3, evidence-based promotion/demotion, контекст, причины, независимые подтверждения |
| AM-12 | Knowledge Aging | P1 | recency/compatibility и план повторной проверки; снижение актуальности, не удаление защищённой истории |

L3 Confirmed — воспроизводимые доказательства в конкретном контексте, можно приоритизировать; L2 Observed — валидное наблюдение, допускается предварительное ранжирование без объявления confirmed; L1 Hypothesis — исторические, cross-network, неполные данные только для гипотез/проверки; L0 Invalid/Unverified — не участвует в автоматическом обучении/ранжировании, доступно для диагностики и карантина. Статус validity и уровень confidence хранить отдельно, «непроверено» не то же что «невалидно». L0 не продвигать без валидного нового evidence; repeated import/dedup/retry того же наблюдения не независимое подтверждение. Контекст/время/версия, происхождение, sample count, reasons, independent session, links/IDs; confidence не превращать в необоснованный процент вероятности. Изменение языка/ядра/catalog/score policy вызывает проверку совместимости, aging, revalidation; старые значения не перезаписывать. Локальные подтверждённые знания защищены от general cleanup/TTL, benchmark, reset research, migration failure; собственный explicit reset с двойным подтверждением, backup, запретом stale write/resurrection; OS uninstall/clear storage не предотвращается приложением.

Evidence Gate (R8-003) применяет проверяемые eligibility reasons до scoring/learning; invalid/unknown/route drift/cancel/fixture никогда не становится отрицательным опытом. Valid field observations store context, date, versions, raw/paired evidence and confirmation status; записи из App Benchmark только в isolated memory. Влияние знания на выбор mutation объяснять evidence references и весом/политикой, не causal claim о пользе без BT15/NAE-BT comparison. Исторический score в названии стратегии — label, не новое измерение.

### 3.9 NE-R8-009 — N.A.E.: Cognitive Evolution (P0/P1)

Развить действующий R4-007 hybrid evolutionary/local/diversity search, layered testing, elite archive, genealogy, feedback, mutation operator weights и R5/R7 transparency, а не переписывать всё ядро. Девять позиций AE:

| ID | Механизм | P | Требование |
|---|---|---|---|
| AE-01 | Intelligent Mutation | P1 | выбрать совместимые mutation operators с учётом валидных знаний, сохранить exploration и trace |
| AE-02 | Adaptive Mutation Rate | P1 | менять intensity по результативности/стагнации, bounded policy, reason, seed/version |
| AE-03 | Knowledge-Guided Generation | P1 | семена из совместимых исторических знаний/гипотез, локальное подтверждение, не смешивать contexts |
| AE-04 | Parameter Sensitivity | P1 | контролируемые paired changes/ablation, uncertainty, interaction confounding, не делать вывод о параметре по одному тесту |
| AE-05 | Adaptive Search Space | P1 | обратимое сужение/расширение пространства валидных выражений, exploration/retest, не исключать навсегда по слабому evidence |
| AE-06 | Strategy Simplification | P1 | удаление лишних аргументов лишь при независимом сопоставимом подтверждении, preserve original and regression guards |
| AE-07 | Multi-Objective Optimization | P1 | stability, availability, latency P50/P95, critical category, QoE and resource/complexity separately, versioned scoring, no hidden metric switch |
| AE-08 | Stagnation Recovery | P1 | diversity/reserve/second chance, change direction, safe pause if invalid; distinguish no improvement from infra failure |
| AE-09 | Independent Confirmation | P0 | separate comparable sessions, one isolated worker final check, baseline/control, no fake confirmed |

Открытие экрана «Создание стратегий» обязательно проходит целевой P0-контракт §3.4 до запуска pipeline. Не смешивать готовность UI и готовность сети/N.A.E.

Pipeline: parser/validator+language registry → preflight/external baseline → generation/mutation with lineage → adaptive successive filtering and independent retest → Scoring (validity first) → best provisional vs confirmed → eligible field observation into Memory → next generation. Пользователь выбирает source strategy/target list/profile, может добавить кандидата без изменения исходника. Time/goal optional, OR semantics, ∞ если оба выключены; не вводить скрытые глобальные caps ordinary N.A.E.; per-probe timeouts, resource and safety guards остаются. Pause/stop/resume preserve actual queue, RNG, context, evidence; Reset explicitly clears current run not library/Memory/history. Не применять лучшую стратегию автоматически. Нельзя обещать достижение 90/100% или улучшение в каждом запуске. Разрешить независимую разработку offline алгоритмов/fixtures, но production learning/generation не считать пригодными до валидного внешнего тракта. UI сохраняет actual progress, baseline, confirmed/provisional, generations/candidates, probes/worker, dedup/reserve, reasons and genealogy, no fabricated flat graph or 0 for unknown. Не считать снижение числа probes само по себе пользой (quality and cost controlled).

### 3.10 NE-R8-010 — Knowledge Exchange V2 (P0/P1)

Расширить `.nek` в существующей системе R5-007, не смешивать raw evidence JSON и рабочий формат. 9 позиций IE:

| ID | Механизм | P | Требование |
|---|---|---|---|
| IE-01 | Extended NEK Format | P0 | versioned data-only format с новыми types/confidence/provenance, совместимый reader/migration, сохранить старые bytes/backup |
| IE-02 | Research Evidence Import | P0 | отдельный валидатор/адаптер historical research JSON, включая NAE Research Evidence R1 после получения реального schema/sample |
| IE-03 | Import Preview | P1 | новые/дубли/конфликты/невалидные/несовместимые/quarantine counts и dry run, no write |
| IE-04 | Smart Merge | P0 | idempotent provenance-aware merge, exact/semantic identity с version/context, conflicts preserve, не увеличивать вес дубля |
| IE-05 | Import Validation | P0 | version/schema/size/entry count/path/hash/type/semantic evidence, limits, no code, fail closed |
| IE-06 | Detailed Error Reporting | P0 | human-readable RU/EN stage/cause/failing record/safe details, evidence in diagnostic report; устранить generic «Операция с памятью не завершена» |
| IE-07 | Selective Import / Export | P1 | выбор context/operator/strategy/type/confidence, actual selected contents, safe references |
| IE-08 | Knowledge Quarantine | P0 | внешние/сомнительные L0/L1 изолированы до local validation, no automatic learning |
| IE-09 | Safe Rollback | P0 | transaction/backup, отмена импорта и rollback защищённых данных, crash recovery |

Проверить реальную ошибку из §2.4: reproduce with exact source format and parser; `NAE_Research_Evidence_R1.json` пока отсутствует, конкретная совместимость BLOCKED до получения. Не генерировать поддельный `.nek`, не подменять доказательства. Исходные исторические исследования из `ByeByeDPI_Work_2026-12-05.md` служат provenance, а не автоматически признанным обучающим набором. R5 snapshots, rollback, provenance, compression, cross-network hypotheses, privacy filter, atomic import inspector сохраняются. Merge default, selective/restore/replace только явные операции, замена double consent и backup; при недостатке места safe failure. Обратная совместимость reader и migration: если старый формат не может представить новые знания без потерь, явно ограничить legacy export, не выдавать его за полный backup. Preview и validation до writes, staged transaction, checksum, safe rollback after cancellation/kill; проверка reimport/no duplicate learning, conflicts, malformed ZIP/path traversal/oversize/unknown fields/version. Изолированные тестовые копии, canonical local observations не меняются. Записать paired field evidence lineage и validity; не менять exchange format только ради первого сквозного paired benchmark (версия IE внедряется отдельной миграцией).

### 3.11 NE-R8-011 — Adaptive Memory Center (P1/P2)

Развить существующий Tools → Adaptive Memory, не новый основной tab. Все старые операции import/export/snapshot/reset/history сохранены. 8 позиций UI:

| ID | Механизм | P | Требование |
|---|---|---|---|
| UI-01 | Memory Dashboard | P1 | фактические counters observations/strategies/contexts/imported/size, protection/health; no fake totals |
| UI-02 | Knowledge Explorer | P1 | detail по знаниям, type/context/level/provenance/evidence/version, search |
| UI-03 | Operator Analytics | P1 | ASARTA/T2/другие отдельно, context filter, не смешивать оценки |
| UI-04 | Parameter Analytics | P1 | sensitivity, combinations, failures/regressions, sample counts/uncertainty |
| UI-05 | Knowledge Quality | P1 | L0–L3 distribution with denominators/unknown, reasons and quarantine |
| UI-06 | Learning History | P2 | timeline import/validation/promotion/aging/rollback, stable history |
| UI-07 | Memory Efficiency | P1 | matched benchmark effect: time/probes to confirmed goal/quality/resources; no invented savings |
| UI-08 | Knowledge Management | P1 | search, filters, inspect, request revalidation, safe management/backup; protected reset explicit |

Макет: заголовок «Интеллектуальная память» (Adaptive Memory Center), protected storage card, обзор 4 KPI (наблюдения, стратегии, контексты, размер), imported count/details; sections Обзор / Знания / Аналитика / История; context selector Все сети/ASARTA/T2/actual; quality distribution L3–L0, efficiency null until evidence; knowledge explorer девять типов R5; analytics sensitivity/combinations/regression/hypotheses; history evidence links; управление Импорт/Экспорт/Резервные копии/Карантин, reset behind confirmation. Наблюдавшиеся 72/57/1/98 КБ — исторический snapshot, не default runtime values. RU/EN и обе темы, tablet split/list-detail and phone stacked; no fabricated demo values. Не загромождать основную навигацию.

### 3.12 NE-R8-012 — Cognitive Evolution Benchmark (P0/P1)

Шесть исходных `BT-01`–`BT-06` из Cognitive Evolution — локальные IDs; в App Benchmark использовать `NAE-BT-01`–`NAE-BT-06`, чтобы не перепутать с BT01–16. Интегрировать в BT07/15/16 и заводскую библиотеку:

| Исходный ID | ID подгруппы | Механизм | P |
|---|---|---|---|
| BT-01 | NAE-BT-01 | Cold Start Test | P0 |
| BT-02 | NAE-BT-02 | Learned Memory Test | P0 |
| BT-03 | NAE-BT-03 | Cross-Network Test | P1 |
| BT-04 | NAE-BT-04 | Learning Efficiency Test | P1 |
| BT-05 | NAE-BT-05 | Invalid Knowledge Test | P0 |
| BT-06 | NAE-BT-06 | Long-Term Learning Test | P1 |

Cold Start = empty isolated Memory, Learned = frozen proven/specified copy with provenance, same algorithm/version, seed set, initial candidate/goal, context, target catalog, workers, timeout, time/probe/resource budget and scoring. Repeated paired/interleaved runs, separate ASARTA/T2, independent confirmation/holdout of targets or sessions (avoid leakage), report successes + runs where goal not reached, time/probes to confirmed comparable result, quality at matched budget, valid probes/resource cost, uncertainty/sample count. Не сравнивать разные цели/версии/условия как эффект памяти, не требовать искусственной победы Learned. Cross-Network only hypothesis transfer vs local-only matched; require local validation, no transfer score. Invalid test feeds malformed/invalid/route-unverified/cancelled/duplicate/legacy records and checks learning eligibility and no protected changes. Long-term repeated sessions, measure actual learning/aging/retest, no data pollution from fixtures. Recovery statistics separate from cognitive knowledge. No live/prod-memory writes from benchmark; use isolated copies and preserve working store. No fake PASS when external route or benchmark action unavailable. Learned may show no benefit or regression; report honestly and adjust implementation only by evidence.

### 3.13 NE-R8-013 — NetEvolve Identity (P1)

Завершить ребрендинг **собственного** кода, UI, resources, documentation, help, diagnostics, user-facing export names. Маппинг: `ByeByeDPI` → `NetEvolve`; `ByeDPI` → `NetEvolve`; **`ByeByeDPI Engine` → `N.A.E.`** (поправка владельца: Engine уже в аббревиатуре); `ByeByeDPI Strategy` → `N.A.E. Strategy`. Производные собственные имена классов/модулей/строк — смысловой refactor, не глобальная механическая замена. Не использовать «N.A.E. Engine». Расширенное название NetEvolve Adaptive Engine допустимо при первой расшифровке; далее N.A.E.

Исключения обязательны: package/applicationId `io.github.romanvht.byedpi.lab` и signing lineage для update compatibility; license/copyright/upstream attribution, external dependency names, third-party source, native ABI/JNI/reflection/manifest/storage keys/protocol/schema IDs/path если изменение ломает миграцию; historical original files/records, user-saved strings. Не удалять атрибуцию и не скрывать происхождение. Инвентаризировать совпадения case-insensitive including variants, classify OWN_RENAME / COMPATIBILITY / THIRD_PARTY / HISTORY, документировать причины оставшихся. Безопасный rename с migration/aliases только при необходимости и тесте; protected data, update over 1830, schema IDs and exported artifacts compatible. Не менять core backend ради branding. Версия APK > последней реально установленной, package/signature same; чистая и upgrade installation separately, пользовательские стратегии/Memory/folders/history/settings/checkpoints сохраняются. Отчёт о поиске до/после и исключениях; цель не «0 совпадений» любой ценой.

### 3.14 NE-R8-014 — N.A.E. Language (P1; correctness P0)

Официальная терминология:

- **NetEvolve** — приложение и платформа.
- **N.A.E.** — NetEvolve Adaptive Engine, интеллектуальное исследовательское ядро.
- **N.A.E. Language / язык N.A.E.** — предметно-ориентированный язык (DSL) описания сетевых стратегий: поддерживаемые аргументы, параметры, модификаторы, синтаксис, грамматика, семантика, правила взаимодействия, порядок, зависимости/конфликты, ограничения и совместимость.
- **N.A.E. Strategy** — выражение/стратегия на языке N.A.E. Термин не меняет существующий синтаксис и не означает изобретение нового несовместимого языка. Например `-d1 -s6+s -s15+s -s20+s -s30+s` — историческая стратегия, не новая рекомендация или измерение.

**N.A.E. Language Registry** (принятое дополнение): единый machine-readable versioned metadata source, проверяемый against actual native core/CLI grammar, не выдумывать поддержку неизвестных аргументов. Argument ID, aliases, grammar/arity/range/unit/default/semantics, modifiers, grouping/order/dependency/conflict, core compatibility, source refs/verification, version; unknown/unsupported explicit. Parser/Validator/Editor/Memory/Generator/Reference используют общие данные и согласованные test vectors; native actual semantics authoritative, registry drift CI/test fail. Не смешивать grammar correctness и effectiveness. Не автоматически отбрасывать валидную legacy strategy из-за новой мета-схемы; preserve raw, warn/compat review.

Согласованные дополнения: N.A.E. Language Reference (offline RU/EN searchable help, actual supported args, examples, compatibility/risk, context links); N.A.E. Parser (lossless structural parse), N.A.E. Validator (errors with positions and compatible alternatives, no auto apply), N.A.E. Compatibility Matrix (known conflicts/dependencies and unknown), N.A.E. Language Version (versioned grammar/core compatibility), N.A.E. Syntax Highlighting (positions and accessibility), N.A.E. Autocomplete (valid context-based suggestions, optional; do not overwrite existing text), N.A.E. Formatter (явное действие, lossless semantic preservation, preview/undo; не переставлять order-sensitive args, preserve original when uncertain). Всё переиспользует R4 guide/R7 parser, общий UI input on main/lab/picker; not new independent DSL compiler or backend. Проверить quotes, groups, negative values, relative modifiers, whitespace, order, legacy unknown/error cases, round-trip preservation, semantic equivalence, actual native acceptance and mutation validation. Изменения языка документировать отдельной version, no silent migration of strategy meaning.

### 3.15 NE-R8-015 — Unified Diagnostic Export (P0)

Главное пользовательское требование: **одна основная кнопка «Собрать полный отчёт» в верхней части «Инструменты → Диагностика»**, без обязательного выбора фильтров/подразделов/нескольких ZIP. Default Full, все доступные сведения (в рамках прозрачных retention/size limits), автоматически формируется один structured ZIP, Android SAF/share для сохранения/отправки по явному действию. Не требовать остановки VPN/research/restart, не запускать дополнительное сетевое тестирование. Отчёт не равен резервной копии всей Adaptive Memory и не содержит payload/секреты. Privacy filtering и понятный состав отчёта, необязательный preview/advanced settings; стандартный системный выбор получателя остаётся действием пользователя. Доступны текущий session, build, последний час/24ч/7д, all available; Quick summary/errors/snapshot, Full default, Differential changes since prior report. Diff несёт baseReportId/hash, scope/cursors/gaps; если base missing или incompatible — объяснить и предложить полный, не выдать недостоверный diff.

| ID | Механизм | Требование |
|---|---|---|
| UD-01 | One-Click Export | единая кнопка и один архив без ручного сбора 12 источников |
| UD-02 | Unified Data Collector | registered collectors, переиспользование существующих stores/telemetry |
| UD-03 | Unified Timeline | build/process/session/run/operation/worker/probe IDs и time/sequence, legacy unknown separate |
| UD-04 | AI-Ready Report | локально сформированный ANALYSIS.md из facts/rules, не облачный ИИ, evidence refs/unknown |
| UD-05 | Incident Correlation | unified incident summaries and root-cause confidence |
| UD-06 | Live Snapshot | consistent snapshot with per-source timestamp/watermark, short locks/read-only, no stop/restart |
| UD-07 | Incremental Export | differential export by stable IDs/cursors/base report, dedup |
| UD-08 | Privacy Filter | allowlisted fields, redact unsafe values/stack/messages/config/URLs; export only own data |
| UD-09 | Completeness Check | status each source, gaps, count, reason, integrity validation |
| UD-10 | Diagnostic Compression | streaming compression, dedup with reference/count, no silent critical data loss |
| UD-11 | Report History | immutable reports, unique identity, optional pin/share/delete protected with clear scope |
| UD-12 | Crash Evidence Protection | bounded critical capsules retention, survive restart if possible, don't delete before export silently |

**12 категорий:** N.A.E. generations/candidates/decisions/stops; Adaptive Memory counts/types/confidence/operations/selected evidence/import errors; Scoring raw eligible measures/calculations/exclusions; Workers health/queue/recovery/performance; VPN/SOCKS lifecycle/route/errors; network resource/stage/probe results; DNS; allowlist groups/verification; App Benchmark registry/scenarios/effective plans/results/evidence; Reliability errors/stack/native/ANR/Flight Recorder; performance CPU/PSS/heap/thermal/storage; storage/config versions/safe settings. Build/device/context facts separate. No payload, tokens, credentials, IMSI, SSID, private IP, unnecessary exact location, other apps content. User strategies/URLs may contain sensitive text: sanitize fields, preserve identity via hashes/aliases and explicitly report redaction; never include entire database by default. Local-only, no automatic upload/cloud/root/PC requirement. Keep raw originals internally where allowed, no copying private logs wholesale.

**Smart Diagnostic Export (принято):** Report Identity (reportId/version/base/capture time/build scope), Evidence Deduplication (stable eventId/identity vs repeated occurrences, keep first/last/count and original refs, do not erase real distinct events), Diagnostic Coverage (each source complete/partial/unavailable/not-applicable/truncated, counts/missingReason), Automatic Incident Summary (per incident factual timeline/source/confidence/recovery), Build Comparison (only comparable scope/availability, unknown old attribution separate), Consistent Snapshot (read-only transactional per-source snapshots/watermarks, explicit cross-source drift, no claim of global atomicity if not possible), Priority Export (critical evidence first within budgets, manifest omitted bytes/counts and reason, no silent drop), Export Integrity (CRC/SHA manifest, schema, paths, sizes, counts, no ZIP traversal, temp+atomic finalize; verify before expose). Collector failures handled per source, partial archive with clear status instead of failure of all. Export cancellation/low disk/IO error no truncated archive represented complete. Use bounded background I/O, no main-thread locks/heavy memory, avoid influencing probes; measure overhead with BT13. Protected Memory and canonical histories not changed. Report History uses same R7 sessions policy, explicit retention/quota and safe cleanup; reports immutable and no overwrite on selective re-export. Evidence IDs stable across repeated exports, correlation preserves sequence after process restart.

**Логическая структура ZIP** (переиспользовать R6/R7 report files, не плодить дубли):

```text
NetEvolve_Full_Diagnostics_<reportId>.zip
  ANALYSIS.md             # главный вход: факты, аномалии, причины/гипотезы/unknown, ссылки на записи
  manifest.json           # schema, report ID, build scope, source statuses, gaps, files, hashes
  build.json
  device.json
  timeline.jsonl          # unified timeline, original event refs, clock/sequence scope
  nae/
  memory/
  scoring/
  workers/
  network/
  dns/
  allowlist/
  benchmarks/
  reliability/            # errors.jsonl, stacktraces.txt, native_crashes.jsonl, process_exit.jsonl,
                          # flight_recorder.jsonl, state_snapshots.jsonl, recovery_events.jsonl,
                          # incident_summary.md (или versioned equivalents)
  performance/            # resource_metrics.csv
  storage/
  configuration/
  SHA256SUMS.txt
```

Допустимы эквивалентные versioned paths с mapping; существующие summary.json, manifest, scenario, evidence, raw measurements, report.html сохраняются в собственном benchmark ZIP; Unified export включает/ссылается на нужные записи по stable IDs, не искажает исходные отчёты. `ANALYSIS.md`: идентификация версии, время/охват, active/last runs, known incidents vs unknown, symptom/observed cause/hypothesis, capture gaps, failed prerequisites, validity, last operations, recovery attempts/outcomes, source pointers (`path`, record ID), сравнение с прошлым если base available. Никаких вымышленных root causes/процентов и инструкций, исполняющих код. Не нужен внешний ИИ для генерации сводки; локальные детерминированные правила и шаблон. Машиночитаемые raw данные остаются первичными. Один отчёт должен давать разработчику достаточно сведений для анализа, но неполноту ОС/контекста честно отмечать.

Включать отдельно INC-R8-CREATE-ENTRY, последние navigation/initialization breadcrumbs, доступные crash evidence/exit info и missing reason; кнопка остаётся доступной из независимого раздела после перезапуска, без повторного входа в неисправный экран.

**UI:** upper Diagnostic Center card «Комплексный отчёт» / Full diagnostic report, primary full export button, optional period/advanced profile and composition expandable, progress/cancel/error/partial status, output file/share, privacy explanation, history, links Diagnostic Sessions/Reliability Center/Settings. Full default, no compulsory parameter selection; preserve system theme, RU/EN, tablet/mobile/landscape, accessibility. После кнопки сбор → согласование → локальные проверки/summary → privacy → ZIP/checksums → standard share/save. Не блокировать user interface и текущие исследования; при недоступном источнике остальные доступны. Нажатие повторно не запускает конфликтующий сбор; выбранная политика queue/cancel явна.

## 4. Единые архитектурные контракты и разграничение пересечений

| Существующая подсистема | Расширения R8 | Единый источник / запрет дублей |
|---|---|---|
| Production probe / route / scoring | R8-003/005, AM-02, paired/full response | один evidence schema, gate, versioned Scoring; validity ≠ success ≠ confidence |
| N.A.E. lifecycle / workers | R8-004/007/009 | state owner, independent workers, actual route, one scheduler/resource governor; Fixed vs Adaptive policy |
| Diagnostic Sessions R7 | R8-004/015 | event store, stable IDs, incident, recorder, collectors, reliability UI; no duplicate journal |
| App Benchmark R6/R7 | R8-005/006/012 | registry/runner/fixtures/isolated store/coverage/replay, one scenario library |
| Adaptive Memory R5 | R8-008/010/011 | protected DB and transactions, evidence/provenance/confidence, one exchange and UI |
| Existing parser / guide | R8-014 | one language registry, native compatibility tests, no semantics changes from rename |
| Strategy / domain library | R8-001/002 | shared store/frozen run snapshots; migration by stable ID |

Общие контракты: actual build/core/scoring/memory/language/registry/schema versions, event IDs, process segment/epoch, run/attempt/worker/probe/context/incident/report IDs; UTC + monotonic sequence, provenance, scope, validity and missing reason. Дедупликация по identity, а не времени/типу alone. Исходный event immutable, new classification links; unknown not 0; no silent changes denominator. На уровне UI различать requested/admitted/active workers, execution vs outcome, observed vs confirmed, estimate vs measured. Объединение диагностических ошибок не превращается в объединение оценок разных сетей. Не допускать shared mutable state между изолированными test/prod repositories. Все схемы версионировать и покрыть migrations/round-trip/negative controls. Native backend authoritative for actual arguments; license and package preserved. No root/ADB/PC/cloud required for ordinary app features. Developer tests may use instrumentation/PC, explicitly label. Diagnostics/Benchmark must not silently change VPN/network, active strategy or protected stores. 

## 5. Визуальный контракт R8

Базовые R5/R6/R7 HTML — норматив для существующих экранов. R8 расширяет только затронутые области. Пять основных вкладок (Главная, Лаборатория, DNS, Белые списки, Инструменты), логотип N/orbital, существующие светлая/тёмная palettes and system theme, типографика, отступы, cards and controls. Не заменять на новый произвольный дизайн; новые макеты из обсуждения являются смысловым референсом, не независимо отрендеренными пиксельными эталонами. Wide/tablet layout reuse current split (R6 ~39/61, DNS ~31/69; где применимо), phone narrow single column/collapsed controls, landscape/portrait, safe insets/keyboard/scroll. RU/EN localization incl help/errors/report, native state/back/rotation, touch targets, TalkBack and contrast. Сохранить данные и draft при navigation. Не выводить simulated numbers как runtime. 

| Экран | Новые элементы / состояния |
|---|---|
| Тест стратегий / улучшение | «Из библиотеки» в заголовке ввода, picker folders/pins/search, multi-add/replace или single select; план/счётчики, stopped run frozen |
| App Benchmark | Factory/My/Favorites, search, collection/queue, details/revision/preconditions/available or blocked, preview/start, history, retest |
| Создание/улучшение N.A.E. | Безопасное открытие, loading/empty/error/ready и recovery state; Adaptive/Fixed, number 1/2/4/8, requested/admitted/ready/busy/idle, health/reason, safety block; result and stage transparency |
| Парный / allowlist результат | три независимых поля execution/verdict/effect, фазы side by side, counts/pairs/exclusions, failed stage, confidence/confirmation, partial retest |
| Adaptive Memory | protected dashboard, context filters, overview/knowledge/analytics/history, L0–L3, import preview/quarantine/backup/management |
| Диагностика | primary full report card/button, optional period/profile/composition, progress/share/partial, history, Diagnostic Sessions |
| Reliability Center | component health, critical records/incident count/unknown, error filters/details/stack/cause, Flight Recorder, safe mode, self-check |
| Справочник/редактор языка | N.A.E. Language terminology, help, parser/validator errors, compatible suggestions, formatting preview/undo |

Проверить dark/light/system across phone/tablet both orientations and RU/EN; empty/loading/unknown/failure/disabled/partial/live/stopped/import/export states. Отдельные скриншоты actual APK, сопоставление с HTML и rationale изменений; HTML/demo не заменяет Android acceptance. 


## 6. Порядок реализации и контрольные ворота

Один консолидированный запрос Codex; разделить выполнение на проверяемые этапы и коммиты. Не пересоздавать проект, не начинать с косметики, не объявлять закрытие всех предыдущих требований автоматически. На каждом этапе: actual source audit → reproduce/negative control → fix → positive regression → evidence → update progress/resume. Не ждать внешнего устройства для независимых безопасных задач. При BLOCKED записать точную причину, missing input, owner/next step. Ворота применяются к зависимым production-функциям; разработку независимых offline компонентов можно вести параллельно.

| Ворота | Порядок и обязательный результат |
|---|---|
| G0 — baseline | Сверить actual HEAD, сохранённый прогресс, версии, APK/signature/package, реальные матрицы R4–R7.1 и состояние всех R8 направлений. Восстановить 62/61 критерий и 162 historical records без потери IDs; отметить фактически реализованное и непроверенное. Подготовить безопасный baseline на 1830 и отдельные тестовые копии. |
| G1 — P0 UI/reliability | Первым воспроизвести и исправить INC-R8-CREATE-ENTRY, открыть экран независимо от сети, проверить init/back/rotation/restart/migration; захватить доступные стеки и operation breadcrumbs; устранить доказанные lifecycle bugs, согласовать terminal state, cleanup и crash recovery, добавить регрессию. Не объединять все IllegalStateException в один диагноз. |
| G2 — P0 измерения | Один worker, local + authorized external control, причинная классификация №30/57, evidence gate, корректные счётчики/route and context, full response validation, bounded recovery. Независимый парный сценарий, live status and reports. Недоступный сервер/сеть → BLOCKED, не mock PASS. |
| G3 — P0/P1 базовый N.A.E. | Реальные BT04/05/06 с одним worker; confirmed candidate / no improvement / invalid отдельно. BT12 fault/lifecycle, BT13 физический one-worker endurance не менее 85 мин 10 с по R7.1 при согласованном конечном бюджете. Обычный N.A.E. остаётся без скрытого общего лимита. |
| G4 — scaling | После G2/G3 доказать 2→4→8, Fixed N и Adaptive policies, реальные isolation+live+cleanup, resource guard. При недоказанном уровне оставить production cap безопасным, показать причину, не скрывать downgrade. |
| G5 — memory/language | Сохранить/мигрировать protected Memory, L0–L3, provenance, `.nek`/evidence importer, registry actual native semantics. Invalid knowledge tests, transaction/rollback, data protection. Не обучать production на невалидных данных. |
| G6 — cognitive | Реальная N.A.E. evolution, independent confirmation, matched NAE-BT experiments, report actual benefit or no benefit. Не заявлять рост эффективности по синтетике или историческим ярлыкам. |
| G7 — независимые UX/export | Параллельно G1–G6: каталог, picker, встроенные сценарии, Reliability/Memory Center, единый отчёт, справочник, бренд; общие контракты и защита данных обязательны. Полноценный экспорт из всех available sources и regression library. |
| G8 — release/acceptance | BT01/BT01B/BT02–16 + NAE-BT и reliability regressions, negative controls, actual APK/physical tests, RU/EN и обе темы/ориентации, миграция/подпись, независимая проверка ZIP/metrics/coverage. Не считать раунд принятым при P0 FAIL/BLOCKED или недоказанном обязательстве. |

## 7. Матрица приёмки R8

Статус всех строк ниже при закрытии сбора требований: **TODO / RECONCILE_FROM_REPO**. Они не являются результатами испытаний. Формат evidence level — FIXTURE / INTEGRATION / LIVE / MANUAL / DEVELOPER, возможны несколько независимых уровней; тесты production handlers в изоляции обязательны там, где это предусмотрено. PASS только по точному критерию, FAIL при нарушении, BLOCKED при недоступной предпосылке, SKIPPED/ABORTED явно и не как PASS. Исторические критерии R4–R7.1 остаются, новые строки связываются с ними вместо дублирования реализации. Подробные исходные 44 IDs и 11 критериев allowlist в приложениях A/B нормативны, даже если объединены в одну строку ниже. Новые IDs — идентификаторы критериев, **не runtime action IDs**.

| ID | Проверяемый критерий | Evidence / программа |
|---|---|---|
| R8-001-01 | Семь exact Morphe domains по §3.1 добавлены/дедуплицированы, 22→29 при отсутствии совпадений; actual factory migration, user lists/history/frozen run неизменны | INTEGRATION BT11 |
| R8-001-02 | Категории extras отдельно от core score, catalog version, безопасные методы без логина/голосования/отправки; все потребители используют общий список, 29×3=87 при выбранных 29 | INTEGRATION BT02/04/11 |
| R8-002-01 | Picker из поля ввода: folders/pins/search, multi-add/replace с явным выбором, duplicate handling, single choice в improve; не запускает VPN/тест | DEVELOPER/MANUAL BT11 |
| R8-002-02 | Draft/selection/probe plan корректны; stopped checkpoint resume uses frozen config, сохранение при back/rotation | INTEGRATION/DEVELOPER BT04/11/12 |
| R8-003-01 | Один worker local/external control, actual route and endpoint validation; отсутствующий control не обвиняет worker, не допускает поиск/обучение/0% | INTEGRATION/LIVE BT03 |
| R8-003-02 | №30/57 и все пробы однозначно связаны с target/stage/worker/order; различаются timeout/REP/route/destination; причина или явное unresolved | DEVELOPER/LIVE BT03/12 |
| R8-003-03 | 0/12, 1/12, persistent и route loss: bounded recovery, fresh attempt, no stale/double count, valid checkpoint, actual decisions | FIXTURE+INTEGRATION BT12 |
| R8-003-04 | Полный контрольный объект: TLS/length/hash, cache/redirect/compression; HTTP200 truncated/wrong hash не PASS, own/authorized server | INTEGRATION/LIVE BT03 |
| R8-003-05 | Matched pairs baseline/candidate, actual routes, same policy/context/catalog, invalid/excluded separate; denominator zero unknown | INTEGRATION/LIVE BT03/10 |
| R8-003-06 | Independent repeat, regressions per resource, availability/latency/stability separate; no claim of general allowlist bypass | LIVE/MANUAL BT02/10 |
| R8-003-07 | Execution/verdict/effect independent; 360/360 with unknown verdict handled; partial retest immutable links; all 11 appendix B criteria | FIXTURE+INTEGRATION/LIVE BT10 |
| R8-003-08 | Morphe video/preview observations separate, 4K only observed; context drift invalidates affected pairs; no learning from tests | MANUAL/INTEGRATION BT02/10 |
| R8-004-01 | INC-R8-CREATE-ENTRY reproduction and actual root cause/invariant evidence, source fix, negative→positive regression; unknown stays open | DEVELOPER BT06/12 |
| R8-004-02 | Actual Huawei: open Creation before Start, first usable UI, repeated/back/cold/warm, no VPN/network prerequisite for rendering, no crash or unintended start | MANUAL/DEVELOPER BT06/12 |
| R8-004-03 | Creation screen with migrated data, checkpoint, missing dependency, concurrent taps, rotation/process restoration, both themes/RU EN; safe state/retry, data preserved | INTEGRATION/DEVELOPER/MANUAL BT06/11/12 |
| R8-004-04 | LC-01–06 atomic owner/state transitions, stop/close idempotence, stale rejection, concurrency, no stuck tasks/sockets/processes | INTEGRATION/DEVELOPER BT12 |
| R8-004-05 | LC-07–10 recovery/checkpoint, actual process state reconciliation, controlled failures, no auto apply/autostart VPN, no blanket exception suppression | INTEGRATION/DEVELOPER BT12 |
| R8-004-06 | CD-01–08: sanitized available stack/cause/message/build/process/operation, crash recovery, fingerprint, history; legacy records unknown | DEVELOPER/MANUAL BT12 |
| R8-004-07 | RL-01–03/06–08/12: isolation, bounded watchdog/breaker/recovery, safe mode, graceful degradation, independent access to diagnostics | INTEGRATION/DEVELOPER BT12 |
| R8-004-08 | RL-04/05/09–11 resource/ownership/transaction/invariants/startup, no leak/corruption or main-thread blocking | INTEGRATION/DEVELOPER BT12/13 |
| R8-004-09 | EI-01–06 structured classification, fingerprint, stack and breadcrumbs/snapshot with correlated IDs, not inferred cause from time | INTEGRATION/DEVELOPER BT12 |
| R8-004-10 | EI-07–12 native/system exit/ANR/logical errors/correlation/hypotheses/build tracking; available OS evidence vs unavailable, correct symbol mapping | DEVELOPER BT12/16 |
| R8-004-11 | Flight Recorder/Time Capsule bounded, incremental, protected critical evidence, prior/post gaps and after-restart handling; no payload | INTEGRATION/DEVELOPER BT12/13 |
| R8-004-12 | Incident Intelligence groups by evidence, distinct occurrences counted, root cause status and cross-build evidence traceable | FIXTURE+INTEGRATION BT12 |
| R8-004-13 | Diagnostic Coverage Monitor detects own missing source/drop/gap/failure, coverage denominators explicit; controlled capture goal 100% | INTEGRATION/DEVELOPER BT12/13 |
| R8-004-14 | Recovery Intelligence uses separate stats and only verified actions, no unlimited restarts; crash-free/MTBF/MTTR/overhead etc correctly scoped | INTEGRATION/DEVELOPER BT12/13 |
| R8-004-15 | Reliability Center and R7 session operations, actual health/errors/unknown/filters, 3 diagnostic levels, no protected data deleted | DEVELOPER/MANUAL BT11/12 |
| R8-005-01 | Real action registry/runner integration, capability guard, stable versioned IDs, sandbox guard; unknown actions rejected, unsupported BLOCKED | INTEGRATION BT01/01B/16 |
| R8-005-02 | BT03 real external adapter, BT02 actual monitor/route, manual comparison; no fixture/localhost presented as external | LIVE/MANUAL BT02/03 |
| R8-005-03 | BT04/05/06 real bounded cycle, original untouched, creation navigation regression distinct from actual research, no confirmed-result fabrication | INTEGRATION/LIVE/DEVELOPER BT04/05/06 |
| R8-005-04 | BT-D01/02/03: original safe IDs+hash, redaction mapping, detailed decisions/attempts, available sanitized exception evidence | INTEGRATION BT01/12/16 |
| R8-005-05 | BT-D04/05/06: correct traffic scopes, pre/post protection proof, actual device/route/context or null+reason | INTEGRATION/DEVELOPER BT03/11/16 |
| R8-005-06 | All 12 reliability groups in §3.5, isolated controlled faults + real Android developer tests, assertions fail negative control | FIXTURE+INTEGRATION/DEVELOPER BT12/13/16 |
| R8-005-07 | Incident Replay/Automatic Regression Tracking: stable defect/test IDs, safe replay, no arbitrary code, fail→fix→pass evidence and factory regression collection | INTEGRATION/DEVELOPER BT12/16 |
| R8-005-08 | BT01/01B originals, all R6/R7 group coverage, long endurance ≥85m10s when available, no mock PASS; external missing explicitly BLOCKED | INTEGRATION/LIVE/DEVELOPER BT01–16 |
| R8-006-01 | 17 built-in groups plus differential/reliability/NAE subgroups, no manual file import necessary; actual availability/blocked reason | INTEGRATION/MANUAL BT11/16 |
| R8-006-02 | Factory/My/Favorites, search, pins/collections/versioning, imported scenario persistence, old report immutable | INTEGRATION/DEVELOPER BT11 |
| R8-006-03 | Multi-selection queue and budgets/dependencies/cancel, smart recommendations no autostart, quick retest preserves historical attempts | INTEGRATION BT12/16 |
| R8-007-01 | Real isolation at 1→2→4→8 only after one-worker gate; actual independent native processes/state/sockets/results, no recursion | INTEGRATION/LIVE BT14 |
| R8-007-02 | Fixed N creates N ready workers with enough workload, no adaptive shrinking, failed worker repair, explicit idle/final one-worker verification | INTEGRATION/LIVE BT14 |
| R8-007-03 | Invalid level/resource pressure safe block/pause; requested/admitted/active explicit, no silent fallback; Adaptive behavior preserved | INTEGRATION/MANUAL BT14 |
| R8-007-04 | Matched scaling metrics valid probes/min and confirmed candidates/time + CPU/PSS/thermal, safe cleanup, no linear speedup claim | LIVE/DEVELOPER BT13/14 |
| R8-008-01 | AM-01/02/03/04: contextual evidence gate, reconstruct original expression, import provenance, protected store | FIXTURE+INTEGRATION BT07 |
| R8-008-02 | AM-05/06/07/09: parameter/interactions/negative/regression evidence, correct context, no invalid-as-negative | INTEGRATION BT07/15 |
| R8-008-03 | AM-08/10: cross-network hypotheses only, verified metrics and manual QoE separate, no score transfer | INTEGRATION/LIVE/MANUAL BT07/15 |
| R8-008-04 | AM-11/12: levels L0–L3, eligibility distinct, independent evidence promotion/aging, reimport no weight gain | FIXTURE+INTEGRATION BT07 |
| R8-008-05 | Protected Memory migration/reset/cleanup/benchmark isolation and no late resurrection; negative write control | INTEGRATION/DEVELOPER BT07/11/16 |
| R8-009-01 | AE-01/02/03 knowledge-guided generation, compatible mutation, trace/seed/version/exploration; actual valid knowledge | INTEGRATION/LIVE BT04/05/06 |
| R8-009-02 | AE-04/05/06 paired sensitivity, reversible search adaptation, simplification only after confirmation | INTEGRATION/LIVE BT05/15 |
| R8-009-03 | AE-07/08/09 multi-objective, stagnation, independent confirmation and honest no-improvement/invalid distinction | INTEGRATION/LIVE BT04/05/06 |
| R8-009-04 | Normal N.A.E. unlimited if neither goal/time, user settings retained, pause/stop/resume/reset, original protected, no auto apply | INTEGRATION/DEVELOPER BT04/06/12 |
| R8-010-01 | IE-01/02 actual versioned `.nek` migration and external evidence importer with validated real schema, unsupported file detailed reason | INTEGRATION BT07 |
| R8-010-02 | IE-03/04/05/06 preview, dedup/merge/conflict/error/validation, no corruption, no double weighting | FIXTURE+INTEGRATION BT07 |
| R8-010-03 | IE-07/08/09 selective exchange, quarantine, snapshot/atomic rollback, cancelled/kill/low disk/import invalid cases | INTEGRATION/DEVELOPER BT07/11/12 |
| R8-011-01 | UI-01/02/03/04/05 actual Memory dashboard/explorer/operator/parameter/quality, real counters or unknown | DEVELOPER/MANUAL BT07/11 |
| R8-011-02 | UI-06/07/08 history, measured efficiency only, search/filters/management/backup/reset protection | DEVELOPER/MANUAL BT07/15 |
| R8-012-01 | NAE-BT-01/02: empty vs frozen learned isolated copy, matched budgets/seeds/context/versions, repeated runs, no leakage | INTEGRATION/LIVE BT15 |
| R8-012-02 | NAE-BT-03/04: cross-network hypothesis transfer vs local, measured time/probes/quality/resources with comparable budgets | LIVE BT15 |
| R8-012-03 | NAE-BT-05/06: invalid/duplicate/legacy knowledge excluded, long-term learning with provenance and no test pollution | INTEGRATION/LIVE BT07/15 |
| R8-013-01 | Brand inventory, ByeByeDPI Engine→N.A.E., own strings/code renamed; required licensing/compatibility exceptions documented | DEVELOPER BT11/16 |
| R8-013-02 | Update over 1830 with same applicationId/signature, higher versionCode; preserved strategies/Memory/history/settings/checkpoints; ABI/schema compatibility | DEVELOPER/MANUAL BT11/16 |
| R8-014-01 | Official language terminology, actual native-backed registry of supported arguments/semantics/compatibility; parity and unknown tested | FIXTURE+INTEGRATION BT04/06/16 |
| R8-014-02 | Parser/validator/reference/editor highlighting/autocomplete/formatter: round-trip and semantic preservation, explicit action/undo and legacy | INTEGRATION/DEVELOPER BT01/11/16 |
| R8-015-01 | One click default Full archive includes all 12 available source categories, no required manual settings or separate exports; share/save | INTEGRATION/MANUAL BT11/16 |
| R8-015-02 | UD-02/03/04/05/06: shared collectors/timeline/summary/incident/read-only live snapshot, same IDs, per-source watermarks and missing reason | INTEGRATION BT12/16 |
| R8-015-03 | UD-07/09/10/11/12 and Smart Export: identity/diff/dedup/coverage/priority/history/protection, base reference, no data falsification | INTEGRATION BT11/16 |
| R8-015-04 | UD-08 privacy negative tests + ZIP manifest/hash/size/CRC/safe paths, cancelled/low disk/partial collector; no secret/raw traffic/full user DB by default | INTEGRATION/DEVELOPER BT11/12/16 |
| R8-015-05 | Export while active run/VPN, no stop/restart/state mutation, bounded background I/O and measured overhead; crash report accessible after restart independently of Creation | INTEGRATION/DEVELOPER/MANUAL BT12/13/16 |
| R8-VIS-01 | R5/R6/R7 visuals preserved, R8 new states validated actual APK on tablet/phone, light/dark/system, RU/EN, landscape/portrait, no overflow/state loss | DEVELOPER/MANUAL BT16 |
| R8-REL-01 | All previous R6/R7 criteria reconciled, R8 matrix actual per-row evidence, physical/automated tests separate, no open P0 declared accepted | DEVELOPER/LIVE/MANUAL BT16 |

### 7.1 Требования к итоговому ответу Codex и артефактам разработки

В репозитории сохранить актуальные `R8_PROGRESS.md`, `R8_RESUME.md`, матрицу R8 с исходными IDs, mapping к R6/R7, incident ledger, test registry/coverage, migration/compatibility note и результаты измерений/negative controls. Пути согласовать с существующей структурой проекта, не создавать конкурирующие файлы прогресса. Для каждого этапа указать actual commit, files, change rationale, commands and results, tests PASS/FAIL/BLOCKED/SKIPPED/ABORTED, evidence links, known limitations и следующее действие. Если достигнут лимит среды, durable checkpoint, не обещать продолжение без нового запуска. Сохранить незакрытые обязательства и чётко отделить реальные исправления от проектных предложений/заглушек.

На выходе: новая подписанная APK с versionCode выше фактически установленной, versionName и commit/core/language/scoring/memory/registry/schema versions, SHA-256, доказательство same applicationId/signing lineage и upgrade, actual capability registry export, заводские сценарии и обновлённый traceability ledger, автоматические и физические отчёты, actual screenshots UI, developer symbol/mapping artifacts без секретов, release notes. Если APK/устройство/сервер/сеть отсутствуют — явно указать, что не подтверждено и какие именно входы нужны. Не имитировать реальные отчёты. Не отправлять отдельные промежуточные промпты владельцу по каждой правке; продолжать общий план. Источники проекта обновляет владелец, не Codex без явного задания.

## 8. Реестр доказательств и исходных документов

Ниже — SHA-256 реально доступных файлов на момент консолидации. ZIP CRC и внутренние SHA256SUMS (если присутствуют) проверены при сборке этого документа; это проверка целостности, не независимый запуск приложения. Оригиналы не изменялись. Для воспроизведения Codex при необходимости получает соответствующие оригиналы из истории проекта; текстовое описание не подменяет raw evidence. Скриншот точки входа и пояснение владельца из текущего диалога зафиксированы в §2.5, отдельные байты нового изображения в контейнере недоступны, поэтому его хэш не выдумывается.

| Файл | Байты | SHA-256 | Проверка |
|---|---:|---|---|
| `NetEvolve_Project_Knowledge (3).md` | 624168 | `98579c6479fdaf8cd3b914cba594aa8f8412b7cc2d681c8bd9bea4d4cc0cf5ce` | SHA-256 |
| `NAE_Cognitive_Evolution_Proposals(1).md` | 14332 | `df40e1256800bb4b69a4e4e53e34fd39507220cf5c1be0ab06ef5e7ffb3a22f0` | SHA-256 |
| `NetEvolve_R8_Allowlist_Diagnostics_Amendment.md` | 25459 | `27d6444a6e4c6d55d2e08b4212b0cd34ac88b59a3b4a6f6a2ce3544218dd99b1` | SHA-256 |
| `NetEvolve_YouTube_Morphe_additions.txt` | 149 | `2fe2eb6ed8d276b84686564a7e48697bbdfad9f5fc9748f0185b4af071ad9f62` | SHA-256 |
| `NetEvolve_R7_1_Amendment.md` | 15115 | `9d07c5138d04b2c2c268331bf93f38e720e0381c4cf195c3941c6bf3e613b6f9` | SHA-256 |
| `NetEvolve_R7_1_Package.zip` | 6839115 | `9c2d29619deba1f1d980e933ef545a17082ab38bf3d5986d5fae2c49ea3dc092` | CRC OK; SHA 34/34 |
| `NetEvolve_UI_Reference_R5.html` | 1395293 | `472d17624ef15f90c624ad178e16bd83b5921010fc5ca5003af06d8e35ffdcaa` | SHA-256 |
| `NetEvolve_App_Benchmark_R6.html` | 75565 | `1f9ef88f90a081ff6b79fa45fda272fac1c7ecd084fa5d327130f5fa8aa7c554` | SHA-256 |
| `NetEvolve_UI_Addendum_R7.html` | 85812 | `5a496623f085ec1c9ca5fe2624dbb4cbc4490d33e07d7e1cafd07b9ad118d241` | SHA-256 |
| `ByeByeDPI_Work_2026-12-05.md` | 48864 | `349c570d69c010eb8566705116657ef54235f1ee941a24d031aaf8a6a4eace2a` | SHA-256 |
| `NetEvolve-capabilities-1829.json` | 6775 | `582acbc4a0982a65d16fc98d56e5ad61f86c991481bd8b5210c9b20c759fc342` | SHA-256 |
| `NetEvolve-capabilities-1830.json` | 7528 | `01aeb3438e16abeffab66899164f49700878d131afc39738a01859bbf2639345` | SHA-256 |
| `BT01_1829_Foundation.netest` | 2485 | `2efac40cbc4f3a08374e82d751aad432877c86b44111ae37d35bcead601f9528` | SHA-256 |
| `BT01B_1829_Capability_Guard.netest` | 1176 | `b3a44cf6083de93f2283842910dc9e46122df7b19c21220abd4e3bbb5cfb4c1b` | SHA-256 |
| `BT12_BT03_1830_Recovery_Local.netest` | 2198 | `fcd7dc6a4a9f613bbd0fbaa862a16a3451a6902e36cbae8f1f14f6a7bdbcd13f` | SHA-256 |
| `Screenshot_20261208_060601_com.android.chrome.webp` | 163104 | `948e3443a6f583b2d49bf8663d1de456b1a67438baa15d49ace7ae4b42817747` | SHA-256 |
| `Screenshot_20261208_060302_io.github.romanvht.byedpi.lab.webp` | 49868 | `06cdbb5e90291dd70e3c1f6c148ff960b58cb5675fec06836b7b7cc1417ada9c` | SHA-256 |
| `NetEvolve_Benchmark_1829_a68aea65-3164-4942-920b-01516a8dcd34.zip` | 7945 | `1c7f7c3201579290b9b3d691598fb658afaa7555d6cf5cf11696ac792fc61c76` | CRC OK; SHA 10/10 |
| `NetEvolve_Benchmark_1829_c7f737d7-b67a-430b-abfc-6da7e8a47419.zip` | 12844 | `1b4a1ce61d88b8f6496c123e28d851271ed5365354646fc93eae5d7ca8fe3b07` | CRC OK; SHA 11/11 |
| `NetEvolve_Benchmark_1830_05b812df-bd50-470b-a0a0-78eac67ae241.zip` | 8836 | `4be0ae9fc3032f90fbc06681506785ef63f696edaf93e7b3338cd207d8383218` | CRC OK; SHA 11/11 |
| `NetEvolve_Benchmark_1830_9282050a-9e8a-47c1-8079-def3603cd4b3.zip` | 11311 | `458d817c3e2e270a4a37447390387e41a4e1a234792a0831ca2839ee7f92d5aa` | CRC OK; SHA 12/12 |
| `NetEvolve_Benchmark_1830_d0acd6c2-3700-406c-b6d8-1d430de1f988.zip` | 13699 | `a02dc655fe468ad321b5bee433fe4d88cedc3d25709422e42e64cfcf07178003` | CRC OK; SHA 12/12 |
| `NetEvolve-session-56a4c0c4-a83c-4e67-b447-85079c227570.zip` | 3081 | `8f46cbecd224d6dc1ce923ce83d535fa7e3077b42ffb5f77b82ecff9ba376683` | CRC OK; SHA 4/4 |
| `NetEvolve-session-b6cd0d26-435e-4585-9840-8001c50ecff8.zip` | 2145 | `dafd578fc26dff906ebdbdb15d97bd209cd7fb9acee2ab05530fefb47c2359e1` | CRC OK; SHA 4/4 |
| `netevolve-diagnostic-report (3).zip` | 3409 | `2a0e9f37e80130c7dacaff5b2acae9b66b12afc486bebd90f03c63cc20343193` | CRC OK; SHA 4/4 |
| `netevolve-diagnostic-report (4).zip` | 3507 | `64d5f1cd9f79ad3dfbb499108fa66bfa99d720e383ca9f2da72eb1f5c00999c5` | CRC OK; SHA 4/4 |


## 9. Закрытие раунда и обновление источников

- **Сбор требований R8 закрыт.** 15 направлений NE-R8-001–015, 44 исходных Cognitive Evolution IDs (16 P0/27 P1/1 P2), A–E и 11 критериев allowlist, LC/CD/RL/EI/UD, восемь последних принятых дополнений, INC-R8-CREATE-ENTRY P0. Последнее уточнение включено в существующие направления. Не считать число подмеханизмов числом независимых задач. Реализация и приёмка впереди.
- **Заменить:** активную базу `NetEvolve_Project_Knowledge (3).md` v1.4.1 этим единым документом v1.5.0. Если прежние v1.3.0/другие версии ещё находятся в активных источниках, убрать их из активного набора только после проверки новой загрузки; исторические оригиналы сохранить вне активного набора. Не удалять архивы/файлы пользователя автоматически.
- **Добавить:** отдельных новых нормативных файлов не требуется; Cognitive Evolution и Allowlist Amendment включены целиком, новый визуальный контракт R8 текстовый. Не выдавать его за новый HTML pixel reference. Сырые диагностические архивы сохранять отдельно в истории для доказательств, не обязательно добавлять их все как постоянные источники.
- **Сохранить:** R5 UI HTML, R6 App Benchmark HTML, R7 UI Addendum HTML, историческое исследование ByeByeDPI. Итоговый активный набор — пять документов: этот файл, `NetEvolve_UI_Reference_R5.html`, `NetEvolve_App_Benchmark_R6.html`, `NetEvolve_UI_Addendum_R7.html`, `ByeByeDPI_Work_2026-12-05.md`.
- **Передать Codex:** этот единственный новый Markdown как ТЗ и base knowledge. Существующие UI HTML и raw evidence оставаться доступными в рабочем репозитории/истории; если их там нет, использовать имеющиеся оригиналы, не создавать ложный эквивалент. Сначала G0/G1; не ждать внешней сети для локального исправления Creation. Новое задание не отменяет незавершённое R6/R7.1.
- Ограничения консолидации: исходный код/APK в этом действии не изменялись и не тестировались, exact current HEAD/индивидуальная матрица Codex отсутствуют; первопричина IllegalStateException и внешнего контроля не установлена; нет `NAE_Research_Evidence_R1.json` и подтверждённого authorized external control server; не подтверждён реальный режим белых списков. Сведения о новом симптоме — пользовательское наблюдение, не stack-level diagnosis. Численные smoke/recorder интервалы и внутренняя архитектура являются инженерной детализацией, не результатами измерения. Статус R8 закрыт для требований, не для приёмки.

---

## Приложение A. Исходный реестр Cognitive Evolution (неизменённый текст)

Исторические формулировки статуса в исходнике переопределены §0; все 44 ID сохранены. Отсутствие реализации не означает отказа от требования.

# N.A.E. — Cognitive Evolution

**NetEvolve Adaptive Engine · Единый реестр предложений по совершенствованию ядра**  
Дата: 08.12.2026 · Статус: предложения к следующему раунду разработки.

## 0. Назначение и ограничения

Цель — повысить эффективность самостоятельного создания, тестирования и совершенствования стратегий за счёт накопления проверенных знаний о закономерностях их эффективности, с учётом предыдущих исследований ASARTA и T2.

Документ объединяет все 44 предложения из согласованного в чате списка правок (перечень ещё не означает утверждение реализации), сохраняет их идентификаторы, приоритеты и модель уровней достоверности. Это не окончательное ТЗ и не изменение действующих требований R7. Перед подготовкой ТЗ необходимо сопоставить предложения с R4–R7, исключить дублирование и выделить расширения существующих функций.

**Приоритеты:** P0 — критические; P1 — функциональные; P2 — дополнительные.

## 1. Adaptive Memory — интеллектуальная память

| ID | Правка | Описание | Приоритет |
|---|---|---|---|
| AM-01 | Contextual Memory | Разделение знаний по операторам, типам подключения и сетевым условиям. | P0 |
| AM-02 | Evidence Validation | Проверка валидности результатов перед сохранением в обучающую память. | P0 |
| AM-03 | Strategy Reconstruction | Хранение исходных аргументов и нормализованного представления стратегии вместе с её хэшем. | P0 |
| AM-04 | Historical Knowledge | Возможность импорта результатов предыдущих исследований, включая ByeByeDPI, с сохранением происхождения данных. | P0 |
| AM-05 | Parameter Memory | Накопление знаний об эффективности отдельных аргументов и их значений. | P1 |
| AM-06 | Interaction Memory | Изучение совместимости и взаимодействия аргументов между собой. | P1 |
| AM-07 | Negative Knowledge | Запоминание подтверждённых неудачных комбинаций для сокращения бесполезных экспериментов. | P1 |
| AM-08 | Cross-Network Learning | Перенос перспективных гипотез между операторами без переноса неподтверждённых оценок. | P1 |
| AM-09 | Regression Memory | Сохранение знаний о мутациях, приводящих к ухудшению результатов. | P1 |
| AM-10 | Performance Learning | Учёт реальной производительности приложений, стабильности соединения и воспроизведения видео. | P1 |
| AM-11 | Knowledge Confidence | Определение уровня достоверности каждого накопленного знания. | P0 |
| AM-12 | Knowledge Aging | Повторная проверка устаревших знаний с учётом изменений сетевой среды. | P1 |

## 2. Adaptive Engine — совершенствование алгоритмов

| ID | Правка | Описание | Приоритет |
|---|---|---|---|
| AE-01 | Intelligent Mutation | Выбор мутаций с учётом накопленного опыта вместо исключительно случайного перебора. | P1 |
| AE-02 | Adaptive Mutation Rate | Динамическое изменение интенсивности мутаций в зависимости от результативности поиска. | P1 |
| AE-03 | Knowledge-Guided Generation | Создание исходных стратегий на основе совместимых исторических знаний. | P1 |
| AE-04 | Parameter Sensitivity | Определение чувствительности результата к изменению отдельных параметров. | P1 |
| AE-05 | Adaptive Search Space | Динамическое сужение и расширение пространства поиска. | P1 |
| AE-06 | Strategy Simplification | Удаление избыточных аргументов без подтверждённой потери эффективности. | P1 |
| AE-07 | Multi-Objective Optimization | Оптимизация по нескольким критериям: стабильность, доступность, задержка, производительность. | P1 |
| AE-08 | Stagnation Recovery | Изменение направления поиска при длительном отсутствии улучшений. | P1 |
| AE-09 | Independent Confirmation | Независимая повторная проверка перспективных стратегий перед признанием результата. | P0 |

## 3. Knowledge Confidence — уровни достоверности

Модель для AM-11; уровни не являются отдельными правками.

| Уровень | Название | Значение |
|---|---|---|
| L3 | Confirmed | Подтверждённые воспроизводимые знания. |
| L2 | Observed | Валидные результаты, требующие подтверждения. |
| L1 | Hypothesis | Исторические знания и перспективные гипотезы. |
| L0 | Invalid / Unverified | Невалидные или непроверенные данные. Не используются для автоматического обучения. |

## 4. Импорт и экспорт интеллектуальной памяти

**Наблюдение:** на скриншоте от 08.12.2026, 06:45 отображаются 72 наблюдения, 57 стратегий, 1 контекст, 0 импортированных записей, 98 КБ и сообщение «Операция с памятью не завершена». Причина ошибки не установлена. Если импортировался ранее подготовленный `NAE_Research_Evidence_R1.json`, этот исследовательский JSON не соответствует действующему формату `.nek` и не предназначен для прямого импорта в текущую сборку.

| ID | Правка | Описание | Приоритет |
|---|---|---|---|
| IE-01 | Extended NEK Format | Расширение формата `.nek` для хранения новых типов знаний с обратной совместимостью. | P0 |
| IE-02 | Research Evidence Import | Поддержка импорта внешних исследовательских данных, включая подготовленную базу NAE Research Evidence R1. | P0 |
| IE-03 | Import Preview | Предварительный анализ импортируемых знаний: новые, повторяющиеся, конфликтующие и невалидные записи. | P1 |
| IE-04 | Smart Merge | Интеллектуальное объединение знаний без дублирования результатов и потери исходных данных. | P0 |
| IE-05 | Import Validation | Проверка структуры, версии, контрольной суммы и достоверности данных. | P0 |
| IE-06 | Detailed Error Reporting | Отображение конкретной причины ошибки импорта вместо общего сообщения о незавершённой операции. | P0 |
| IE-07 | Selective Import / Export | Выбор операторов, стратегий, типов знаний и уровней достоверности. | P1 |
| IE-08 | Knowledge Quarantine | Изолированное хранение сомнительных знаний до их проверки. | P0 |
| IE-09 | Safe Rollback | Отмена импорта без повреждения защищённых локальных наблюдений. | P0 |

## 5. Интерфейс интеллектуальной памяти

Цель — превратить экран операций с файлом памяти в полноценный центр управления накопленными знаниями.

| ID | Правка | Описание | Приоритет |
|---|---|---|---|
| UI-01 | Memory Dashboard | Расширенная аналитическая сводка интеллектуальной памяти. | P1 |
| UI-02 | Knowledge Explorer | Просмотр отдельных накопленных знаний. | P1 |
| UI-03 | Operator Analytics | Раздельная аналитика ASARTA, T2 и других операторов. | P1 |
| UI-04 | Parameter Analytics | Статистика эффективности отдельных аргументов и комбинаций. | P1 |
| UI-05 | Knowledge Quality | Распределение знаний по уровням достоверности. | P1 |
| UI-06 | Learning History | Хронология обучения и изменения накопленных знаний. | P2 |
| UI-07 | Memory Efficiency | Оценка влияния накопленных знаний на результативность исследований при сопоставимых условиях. | P1 |
| UI-08 | Knowledge Management | Поиск, фильтрация, проверка и управление знаниями. | P1 |

## 6. Проверка эффективности N.A.E.

Идентификаторы BT ниже сохранены из исходного списка предложений; это локальные идентификаторы данного реестра, а не переопределение существующих сценариев App Benchmark R6/R7.

| ID | Правка | Описание | Приоритет |
|---|---|---|---|
| BT-01 | Cold Start Test | Исследование с пустой изолированной интеллектуальной памятью. | P0 |
| BT-02 | Learned Memory Test | Исследование с накопленными знаниями при одинаковом бюджете тестирования. | P0 |
| BT-03 | Cross-Network Test | Проверка полезности переноса гипотез между T2 и ASARTA. | P1 |
| BT-04 | Learning Efficiency Test | Измерение сокращения количества экспериментов до достижения сопоставимого результата. | P1 |
| BT-05 | Invalid Knowledge Test | Проверка устойчивости ядра к ошибочным и невалидным данным. | P0 |
| BT-06 | Long-Term Learning Test | Проверка эффективности обучения на последовательных исследовательских сессиях. | P1 |

## 7. Сводка реестра

| Направление | P0 | P1 | P2 | Всего |
|---|---:|---:|---:|---:|
| Adaptive Memory | 5 | 7 | 0 | 12 |
| Adaptive Engine | 1 | 8 | 0 | 9 |
| Импорт и экспорт | 7 | 2 | 0 | 9 |
| Интерфейс памяти | 0 | 7 | 1 | 8 |
| Тестирование | 3 | 3 | 0 | 6 |
| **Итого** | **16** | **27** | **1** | **44** |

## 8. Передача в дальнейшую разработку

- Сохранить действующий норматив R7 и ранее утверждённые требования; данный реестр их не заменяет.
- Перед утверждением следующего раунда провести сверку на пересечение с R4–R7. Не считать все 44 предложения новыми независимыми функциями.
- Не подменять подтверждённые измерения историческими оценками из названий стратегий и не переносить оценки ASARTA на T2 или наоборот.
- Сохранить защищённые локальные наблюдения и исходный `.nek`; не импортировать исследовательский JSON как рабочую память без совместимого проверенного импортера.
- Невалидные измерения не должны обучать N.A.E.; эффект памяти проверять в изолированных сопоставимых экспериментах.

Главный архитектурный принцип: переход от запоминания результатов отдельных стратегий к накоплению знаний о закономерностях их эффективности.

**Примечание:** документ является объединением предложений, а не доказательством их реализации или успешной приёмки. Новых тестов в ходе подготовки документа не проводилось.


---

## Приложение B. Исходное дополнение диагностики белых списков (неизменённый текст)

A–E, 11 критериев и прежние ограничения сохранены; реализация включена в R8-003/004/005/006/008/010. Резервный маршрут отложен; Partial Retest и сравнение сопоставимых сборок включены принятыми дополнениями.

# NetEvolve R8: достоверная диагностика белых списков и проверка стратегий

**Статус:** проект дополнения для согласования. Это один файл с необходимыми правками, а не закрытие R8, не общий промпт Codex и не отчёт о выполненной реализации. Базовые требования R6–R7.1 и открытые позиции R8 сохраняются. Указанные ниже P0/P1 — предлагаемый порядок работы.

## 1. Зачем нужна доработка

NetEvolve должен уметь различить три ситуации:

1. Прямое соединение не проходит, а стратегия воспроизводимо помогает на той же сети.
2. Измерение выполнено корректно, но стратегия не помогла.
3. Сравнение невозможно: сменился маршрут, недоступен контрольный сервер, сломался исполнитель или данных оказалось недостаточно. В этом случае оценка стратегии неизвестна.

В сборке R7.1 / 1830 локальная проверка SOCKS прошла, но внешний контроль прерывался и после пересоздания исполнителя. В журнале не хватало связи отдельных проб с целями; причина сбоя не установлена. Тесты восстановления на заранее заданных данных прошли, но не закрыли внешний инцидент. В более раннем тесте белых списков счётчик дошёл до 360/360, а итоговый экран говорил «Тест не завершён». Эти случаи обосновывают разные правки: первый требует проверки измерительного тракта, второй — отделения статуса выполнения от сетевого вердикта.

**Граница задачи:** если сеть не пропускает пакеты к конкретному адресу или по конкретному транспорту, локальная обработка пакетов сама не создаст новый маршрут. Цель первой поставки — показать, что реально проходит, где заканчивается наблюдение и помогла ли стратегия. Не обещать универсальный обход белых списков России.

## 2. Сопоставление с реестром

| Блок | Куда относится | Что добавляет документ | Приоритет |
|---|---|---|---|
| A. Пригодность измерений | NE-R8-003, NE-R8-004 | Единый допуск к оценке, проверяемая причина отказа и правила восстановления | P0 |
| B. Парный тест | NE-R8-005, NE-R8-006 | Сценарий «без стратегии / со стратегией» в существующем App Benchmark | P0 |
| C. Проверка полного ответа | NE-R8-003, NE-R8-005 | Контроль размера и целостности; практические проверки отдельно | P0 |
| D. Карточка «Что показал тест» | NE-R8-003, NE-R8-005 | Раздельные результаты исполнения, диагностики сети и эффекта стратегии | P1 |
| E. Допуск в Adaptive Memory | NE-R8-008, NE-R8-010 | Правила для новых парных наблюдений без изменения формата обмена на первом этапе | P0; согласовать в существующих позициях |

A–E — обозначения разделов этого документа, не новые номера раунда. Не создавать параллельные сценарии или журналы, если существующие компоненты можно расширить. Подсказка «Проверить только спорный ресурс» и резервное подключение отложены в раздел 8.

## 3. A. Проверить измерительный тракт до начала поиска

**Поведение.** Перед парным или длительным исследованием проверить готовность одного исполнителя, локальный контроль и согласованный внешний контроль. Зафиксировать, какой исполнитель и какой фактический сетевой маршрут обслужили пробу. Внешний контроль выполняется на собственном или разрешённом тестовом ресурсе, который в данной среде служит заведомо доступным контролем. Если доступность такого ресурса неизвестна, отметить ограничение и не обвинять исполнитель. Не требовать доступности всех целей, чтобы признать измерительный тракт исправным: одна цель может не отвечать при рабочей сети и исправном исполнителе.

- Регистрировать по каждой пробе: тип (контрольная / исследовательская / повторная), фазу сравнения, идентификатор ресурса и исполнителя, время, версию сборки, контекст сети, измеренную стадию и итог. Различать готовность исполнителя, DNS, подключение, отказ SOCKS, TLS, ответ приложения и проверку тела. Для отменённых и не начатых проб использовать отдельные состояния.
- Разделять **наблюдение** и **объяснение**. «TCP: тайм-аут» — наблюдение; «вероятная фильтрация на сетевом уровне» — гипотеза, допустимая только с независимыми контролями. Недоступность одного домена или код SOCKS сами по себе не доказывают белый список.
- Если сменились сеть, маршрут или реально активная конфигурация, остановить сравнительный этап и сохранить его как несопоставимый. Если причина временная и исполнитель пересоздаётся, перепроверить локальный и внешний контроли, затем запустить новую сопоставимую попытку. Старый неполный пакет не дописывать новыми пробами.
- При отказе внешнего контроля не запускать автоматический перебор. Показать, что помешало проверке, и сохранить доступную диагностику. Ограничения повторов в App Benchmark относятся к его сценарию и не вводят скрытый общий лимит обычного N.A.E.
- При остановке, потере сети или повторном отказе журнал и UI должны согласованно показывать конечное состояние. Не обрабатывать поздние результаты закрытого запуска. Сохранять пригодные результаты и состояние для восстановления; не удалять рабочие стратегии, пользовательские данные или Adaptive Memory.

**Критерий:** локальная готовность при неудачном внешнем контроле не даёт статуса успешного тракта. Приложение не начинает поиск, не присваивает стратегии 0% и не записывает невалидное наблюдение как отрицательный опыт.

## 4. B. Парное сравнение «без стратегии / со стратегией»

**Сценарий в App Benchmark:** две фазы на одной сети и с одинаковыми целями, методами проверки, бюджетом времени, правилами DNS и транспортом. В первой фазе локальная стратегия не применяется; во второй применяется одна выбранная стратегия. Записывать фактический режим, а не только название переключателя. Если маршруты нельзя подтвердить или изолировать от рабочего подключения, не показывать сравнение как валидное. Не менять активную стратегию, настройки VPN или сеть пользователя автоматически.

1. Добавить сценарий в существующий App Benchmark; включение в заводскую библиотеку увязать с NE-R8-006. У сценария стабильные ID и версия, чтобы сравнивать его между сборками.
2. На обеих фазах проверять одну и ту же версию каталога. Измерять каждый ресурс на обеих фазах или явно показать, почему пара отсутствует.
3. Wi‑Fi использовать как дополнительный контроль работоспособности сервиса, но не как замену фазе «без стратегии» на Т2. Убедиться, что Wi‑Fi не использует ту же мобильную сеть, например через раздачу с телефона; если тип внешнего доступа неизвестен, пометить это в отчёте.
4. Показать раздельно: «не проходило → прошло», «прошло → прошло», «прошло → перестало проходить», «не проходило в обоих режимах» и исключённые пары с причинами. Для каждого показателя показывать числитель и знаменатель, а сравнимость подтверждать для пары, а не для каждой фазы по отдельности. Для категории с нулём пригодных пар не вычислять процент. Сводка не должна скрывать ухудшение отдельной цели или обязательной части сервиса.
5. Первый успешный прогон считать наблюдением. Для полевого подтверждения повторить его отдельной сессией в сопоставимых условиях; по возможности изменить порядок фаз, чтобы не принять восстановление сети со временем за эффект стратегии. Повторы запросов в одном прогоне не считать независимыми сессиями.

**Критерий:** если оператор, тип подключения или фактический маршрут изменились в середине прогона, отчёт остаётся доступен, но автоматический вывод о пользе стратегии не выдаётся.

## 5. C. Подтверждать загрузку, а не только соединение

**Контрольный HTTPS-объект.** Добавить небольшой статический файл на собственном или согласованном сервере. Его ожидаемая длина и SHA‑256 фиксируются в версии сценария. Для первой версии достаточно короткого объекта и более длинного, например 4 и 64 КиБ на том же сервере. Это объёмы тестовых объектов, а не предполагаемые пороги фильтра. Успех требует корректной проверки TLS и получения полного тела с ожидаемой длиной и контрольной суммой. Страница блокировки, неожиданный редирект, укороченный ответ и несовпадение хеша — отдельные результаты, даже при HTTP 200.

- Фиксировать результат каждой стадии и только агрегированные сведения о загруженном объекте. Контрольный объект проверять потоково; не сохранять его тело в отчёте. Исключить неявный результат из кэша и задокументировать, как валидируется длина при сжатии. Незаявленная смена адресата делает результат несопоставимым.
- Если сам тестовый сервер не отвечает и это подтверждается независимым контрольным путём, поставить статус «контроль недоступен», а не «стратегия не работает». Не отключать проверку сертификатов ради прохождения теста.
- Для внешних сервисов не сводить весь опыт к одной пробе. Для Morphe предусмотреть отдельное ручное наблюдение: запуск видео, устойчивое воспроизведение и загрузка превью. Записать, что именно проверил пользователь. Отсутствие наблюдения = «не проверено», а не PASS. Не перехватывать содержимое трафика приложения ради подтверждения.

**Критерий:** тестовый сервер, вернувший HTTP 200 с обрезанным или подменённым содержимым, не даёт PASS. Полный правильный ответ подтверждает только конкретную цель и маршрут, а не работу всего сервиса или всей сети.

## 6. D–E. Объяснять результат и защищать память

**Карточка результата.** Вверху показать отдельно:

- **Исполнение:** завершено, прервано или не запущено.
- **Сетевой вывод для текущей сессии:** признаков белых списков нет, признаки подтверждены либо вывод недоступен с причиной. «Вывод недоступен» — техническое состояние, не третий классификационный класс. Существующий классификатор не заменять результатом одного контрольного объекта.
- **Эффект стратегии:** помогла в конкретном сценарии, улучшение не подтверждено, стало хуже либо сравнение недоступно. Указывать, прошла ли отдельная повторная сессия.

Ниже показать две фазы рядом, пригодные пары и исключения, проблемную стадию и короткое практическое объяснение. Пример: «Замеры завершены. На Т2 сравнение недоступно: внешний контроль не подтвердил готовность тракта. Работа стратегии не оценена». Не писать «Сеть заблокирована» только из-за тайм-аута.

**Adaptive Memory.** Тестовые и синтетические данные остаются изолированными. Невалидные, отменённые, несопоставимые и неподтверждённые по маршруту измерения доступны для диагностики, но не влияют на обучение. Валидное полевое сравнение сохраняет контекст, дату, версии, происхождение и статус подтверждения; повторный импорт не повышает вес той же записи. Результат с Т2 не становится доказанным знанием об ASARTA, и наоборот. Состояние «неизвестно» не подменять нулём.

**Экспорт.** Использовать текущий ZIP-отчёт. Добавить машиночитаемые результаты фаз и понятную сводку без содержимого трафика, токенов, IMSI, SSID, частных IP, избыточной точной геолокации и иных персональных идентификаторов. Экспорт и отправка только по действию пользователя. Достаточно ссылок на диагностические записи через безопасные идентификаторы внутри отчёта.

## 7. Минимальная матрица приёмки

| Проверка | Какой результат считается правильным |
|---|---|
| Обе фазы получают полный проверенный ответ | «Улучшение не подтверждено» по доступности; обе фазы прошли |
| Контроль исправен; на той же сети цель не проходит напрямую, но полный ответ проходит со стратегией | «Помогла в этом прогоне»; отметка подтверждения появляется только после независимого повтора |
| Со стратегией перестаёт работать цель, доступная напрямую | «Стало хуже» для этой цели; успешные показатели других целей не скрывают регрессию |
| Локальная проверка проходит, внешний контроль нет | Поиск не запускается; эффективность не оценена; в обучении нет нового наблюдения |
| Внешний контроль работает, одна цель тайм-аутится | Тайм-аут привязан к цели и стадии; весь тракт не объявлен неисправным |
| HTTP 200 без полного тела, с неверным хешем, страницей блокировки или неожиданным редиректом | PASS не выдаётся; причина видна в карточке и экспорте |
| Потеря сети, смена маршрута или отмена между фазами | Нет итоговой оценки, нет двойного учёта, отчёт открывается с причиной и частичными данными |
| Проверка Morphe: видео работает, превью не загружаются | Два раздельных результата; полной работоспособности сервиса не заявлено |
| Повторный запуск после отказа | Новый запуск не наследует неподтверждённые пробы; предыдущая сессия корректно закрыта |
| Диагностический отчёт экспортирован | Версия APK, ID сценария и стадии доступны; персональные данные и тело ответов не записаны |
| Реальный режим белых списков не удалось наблюдать | Полевой критерий BLOCKED; синтетические проверки остаются отмеченными отдельно |

## 8. Порядок внедрения и идеи на потом

1. **Сначала P0: замер и завершение.** Один исполнитель, один разрешённый контрольный сервер, понятная причина ошибки. Воспроизвести на контролируемых данных незавершение, отмену и повтор; отдельно проверить внешний тракт на физическом устройстве.
2. **Затем P0: один сквозной парный сценарий.** Добавить проверку полного ответа и изоляцию данных. На MatePad провести первую сопоставимую проверку. Если для Т2 сейчас нет подтверждённого режима ограничений, проверить сценарий в штатной сети, но полевой статус оставить BLOCKED.
3. **После этого P1: карточка, повтор и подсказки.** Добавить «Повторить только спорную цель» без перезапуска всего исследования. Уточняющая проба прикрепляется к исходному отчёту и не переписывает результат полного прогона.
4. **Отдельно на согласование:** сравнение сборок по одному сценарию и пользовательский резервный маршрут. Резервный маршрут не часть первого выпуска: он должен проверяться отдельно, требовать явного выбора пользователя и никогда не выдаваться за успех N.A.E. Расширение поиска, фиксированный пул и выгоду обучения оценивать после воспроизводимой работы одного исполнителя.

**Порог готовности первого изменения:** один отчёт с MatePad однозначно различает «стратегия помогла», «не помогла» и «не удалось проверить». Если это различие нельзя восстановить из отчёта без догадок, правка не принята.

## Источники проекта

- [Единая база NetEvolve](https://chatgpt.com/library?file_id=libfile_c16aa50ac98c819185d2845f4b6b4a5e&account_id=personal)
- [Уточнение R7.1](https://chatgpt.com/library?file_id=libfile_473bf401dd488191806b5d6d793a670c&account_id=personal)
- [Диагностика внешнего тракта на 1830](https://chatgpt.com/c/6b170dbc-8330-83ea-8a94-0f77dbc2281d?messageId=1fba9737-08ea-49f5-8491-7c4f194600bc)
- [Разграничение результатов полевых и контрольных испытаний 1830](https://chatgpt.com/c/6b170dbc-8330-83ea-8a94-0f77dbc2281d?messageId=4aef6714-8c56-4214-8553-793746acee3d)
- [Правки NE-R8-003–005](https://chatgpt.com/c/6b170dbc-8330-83ea-8a94-0f77dbc2281d?messageId=a7800306-473d-4185-b54b-ddceb497d984)
- [Полевой пилот по различию TCP-доступности и реальной передачи данных](https://github.com/vadim-tolmachev/allowlist-probe)


---

## Приложение C. Полная прежняя единая база v1.4.1 (побайтно сохранённая)

SHA-256 оригинала: `98579c6479fdaf8cd3b914cba594aa8f8412b7cc2d681c8bd9bea4d4cc0cf5ce`. Исторические статусы и заголовки внутри читаются с учётом нормативного среза R8. Ниже оригинальный файл без изменений.

# NetEvolve — единая база знаний проекта

**Версия 1.4.1 · 08.12.2026 · R7: сбор требований завершён, объединённый пакет завершения R6 и R7 подготовлен.**

Последняя наблюдаемая сборка 1829 (R6), commit и hash из фактического реестра, не обязательно актуальный HEAD. R6 реализован частично, 14/62 подтверждено по сообщению Codex; 42 в работе, 6 блокированы, индивидуальные статусы сверить в репозитории. BT01 9/9 PASS по шагам и BT01B 1 PASS + 2 ожидаемых BLOCKED. Автоматический live мониторинг недоступен. Не считать весь Engine исправным. Пять утверждённых R7 требований и BT-D01–06 включены ниже. R7 закрыт только для текущего сбора требований, реализация и приёмка впереди; новые самостоятельные правки — в следующем согласованном раунде. ТЗ по отдельным промежуточным правкам не создавать без прямого запроса.

Раздел L имеет приоритет в затронутых областях; R1–R6 и прежние переопределения сохраняются. R6 original 62 критериев, R4/R5 162 исторические записи (до supersession) и 61 R7 критерий (55 исходных + 6 уточнений) в пакете. Не смешивать coverage и pass rate. Диагностическая очистка никогда не удаляет интеллектуальную память и рабочие данные. Не вводить скрытые общие ограничения обычного Engine. Два главных приоритета — Adaptive Engine и дизайн. Источники: неизменённые R5 HTML и R6 App Benchmark HTML, новый R7 HTML как дополнение, ByeByeDPI_Work_2026-12-05.md. Владелец заменяет этот файл в проекте и добавляет R7 HTML; источники не меняются автоматически. После каждого раунда явно перечислять Заменить / Добавить / Удалить / Сохранить и итоговый состав.

Ниже — норматив R7, baseline, протокольные дополнения, визуальный контракт, затем побайтно сохранённая v1.3.0. SHA256 исходной v1.3.0: 0d8b91f0408651bd67658b9f1ba45eff5c56708b9518296a9c8ab278f3011f85. Исторические заголовки внутри читать с учётом этого среза.

**Ревизия R7.1:** добавлено наблюдение INC-R6-0533, обязательное уточнение существующих правок; не новый раунд. При уже начатой реализации продолжить с актуального checkpoint.

## L. Нормативный срез R7

# NetEvolve R7 — Infrastructure & Intelligence

**Дата среза: 08.12.2026. Сбор требований R7 закрывается по поручению пользователя подготовить единое ТЗ. Реализация и приёмка впереди.**

**Ревизия R7.1 (08.12.2026, после наблюдения 05:33): обязательное уточнение INC-R6-0533; сохраняет пять правок R7.**

## 0. Область и нормативность
Один запрос Codex, один последовательный план, два сохраняемых контура требований: завершение NE-R6-001 (все незакрытые обязательства) и пять утверждённых NE-R7-001–005. Не начинать новый проект, не переписывать исправные подсистемы ради редизайна. R1–R5 и R6 действуют в полном объёме с прежними переопределениями. R7 уточняет только указанные области; не делает все неутверждённые предложения R5 обязательными. R5/R6 визуальные эталоны действуют для неизменённых областей; R7 — дополнение. Два главных приоритета: доказанная работа Adaptive Engine и соответствие дизайну. Не допускать потери пользовательских данных или загрязнения Adaptive Memory. Не вводить скрытые глобальные лимиты обычного Engine; ограничения сценария относятся только к Benchmark.

Источники: неизменённый `history/NetEvolve_R6_Package.zip` (внутри полный R5, R4 и исходные артефакты), `NetEvolve_Project_Knowledge.md` v1.4.1, `requirements/BASELINE_1829.md`, оригиналы сценариев и отчётов в `evidence/`, `requirements/ACCEPTANCE_MATRIX_R7.tsv`, `requirements/R6_EVIDENCE_LEDGER.tsv`, `protocol/R7_EXTENSION.md`, `reference/VISUAL_CONTRACT_R7.md`, HTML R7. Распаковать вложенные архивы, прочитать исходный контракт и матрицы, не ограничиваться кратким промптом. При противоречии применять более новое явно утверждённое положение. Реализационные названия операций, пороги и детали ниже — инженерный контракт, не утверждение существующих API; изменения документировать и тестировать совместимость.

## 1. Baseline и статус
Наблюдаемая сборка 1829 (1.8.2-netevolve-r6), core ba53229, scoring 2, memory 1, registry 1.0.0. Commit из экспорта f2a885115c4a7d8a9ba0275045ce67db1e708a23, APK SHA-256 f4db88f9064f8c1e4170960824483e572b3f02c972b28d7b77b6b2212b417aa3. Codex сообщает 91 автоматизированный тест, Robolectric 8/8 и 4/4, negative control FAIL, 14/62 критериев подтверждены, 42 в работе, 6 заблокированы. Это агрегат из скриншота, не индивидуальная проверенная матрица. Получить актуальный HEAD, рабочее дерево, настоящие файлы R6_PROGRESS/RESUME и матрицу из репозитория; сверить с оригиналом и доказательствами, не обнулять подтверждённое, не присваивать произвольным 14 строкам PASS. 1829 — последняя наблюдаемая, не обязательно HEAD. Не уничтожать локальные изменения, не force push. Проверить package/signature/versionCode/ABI и безопасное обновление с сохранением данных; новый versionCode выше фактического установленного.

BT01 физический HUAWEI DBY2-L09 API31: 9/9 PASS по шагам; математический golden 40/80/60%, P50/P95 50/90 ms, invalid null, локальный SOCKS HTTP200 27 ms отдельный процесс. BT01B: 1 PASS, 2 BLOCKED — ожидаемая реакция guard; это не три функциональных PASS. Два одинаковых реестра (пользователь получил второй после включения VPN): 9/12 supported, из них 8 automatic action types и 1 manual; BT01 содержит 9 шагов за счёт двух fixtures scoring. `monitor.verify_route` и `monitor.collect` недоступны, DoQ недоступен. Полный внешний тракт, реальные стратегии, память в production, нагрузка, параллельность не подтверждены. Результаты архивов и их ограничения в BASELINE. Не повторять дорогостоящие прежние исследования без причины; повтор BT01/BT01B на новой сборке обоснован изменением кода. BT01B при новой поддержке маршрута должен проверять guard на реально недоступном prerequisite/изолированной fault fixture, а не требовать устаревшего BLOCKED при доступной операции.

Новый baseline: INC-R6-0533 (R6-debug, 57 стратегий, 2146 проб, INFRASTRUCTURE). Подробные доказательства и обязательный контракт: `requirements/INC_R6_0533.md`. Локальный BT01 не закрывает этот дефект.

## 2. NE-R7-004 — Diagnostic Sessions (P1; изоляция данных P0)
Одна общая инфраструктура событий для обычного приложения, исследований и App Benchmark. Использовать текущую подсистему диагностики R4-001 и journal R6; не плодить независимые несогласованные журналы. Стабильные eventId, sessionId, runId/stepId/attemptId/probeId/workerId/candidateId/contextId где применимо; версия build/core/scoring/memory/catalog, UTC и monotonic (segment при restart). Версию события фиксировать при записи, не при экспорте. Legacy без достоверной версии хранить отдельным разделом «неизвестная/историческая сборка», не присваивать текущую. Автоматический rollover при смене сборки. Не считать старые ошибки новыми.

UI Инструменты → Диагностические отчёты: сохранить Сводка, Журнал, Экспорт полного отчёта, добавить управление сессиями. Текущая сессия, реальное число записей/ошибок, размер, начало, build; «Начать чистую сессию» архивирует старую без удаления, атомарно переключает writer. «Завершить» фиксирует итог; новый запуск/изменение сети отмечается контекстом, при долгом испытании сегментировать не смешивая. Снимок до/после: версия, route/selected/active config, профиль, текущая исследовательская сессия, ресурсы, безопасные счётчики; неизвестное null+reason. Маркер пользователя (например, «превью не загружаются») с timestamp, контекстом, optional sanitized text; не интерпретировать как автоматический факт. Automatic Session: для каждого run App Benchmark отдельный sessionId, связанный с runId, concurrent обычные события разделять по происхождению, не присваивать всё времени теста. Переключение сессии не останавливает VPN/исследование; in-flight события привязывать к исходной операции, закрытие дожидается допустимой границы или явно отмечает pending/late events. Продолжение после перезапуска, durable journal, последовательность, частичный отчёт и отсутствие дублирования.

Категории очистки: общий журнал; исключения/вылеты; диагностические сетевые измерения; Engine; Scoring; журнал операций Memory; performance; VPN/SOCKS. Индивидуальная кнопка, чекбоксы, «Очистить выбранное», «Очистить всё» (явно текущая сессия), выбор архивных сессий/периода и отдельная подтверждаемая очистка всех незакреплённых диагностических сессий. Предпросмотр категории/объём/период/число и список защищённого, подтверждение, отмена без изменений. Не удалять реальные результаты исследований, библиотеку, настройки, доменные списки, Adaptive Memory, рабочие snapshots/checkpoint, активные доказательства Benchmark, закреплённые отчёты. Не изменять уже сформированные отчёты, их хэши и историю; удаление целого сохранённого отчёта только отдельным механизмом R6 History. Активную/зависимую запись защитить; если очистка невозможна — объяснить, предложить новую сессию. Разделить диагностические копии/ссылки и авторитетные измерения; если данные являются единственным доказательством — сохранить их или исключить из очистки. Удаление атомарное/проверяемое, race с writer/TTL/export/restart, не восстанавливать удалённые записи поздним callback. В отчёте метаданные очистки: scope, categories, time, counts, unavailable/truncated reason; отсутствие записи не доказательство отсутствия ошибки. Не удалять автоматически по команде импортированного сценария.

Восемь утверждённых механизмов: Build Isolation, Session ID, Diagnostic Snapshot, Event Markers, Selective Export (категория/модуль/сессия/период; полный экспорт текущей сессии default, архив отдельно), Diagnostic Levels (обычный/подробный/исследовательский; достаточное evidence независимо от уровня, privacy/quotas обязательны; overhead фиксировать), Session Comparison (сопоставимые build/context/metric definitions, новые/исчезнувшие ошибки, unknown отдельно), Automatic Session. Full/compact ZIP, share через Android SAF/системный диалог, preview/redaction, хэши. Data Manager регулирует retention/size незакреплённой диагностики; активное/защищённое не удаляется. Не записывать payload трафика, токены, персональные IP/SSID/BSSID и личные данные. Сетевой контекст — тип, operator alias, route verified, локальный псевдоним, профили/версии. Хранить очищенные стеки при наличии, отдельно reason недоступности; не собирать чужой logcat и не обещать системные crash/ANR стеки. Справочник/context help, RU/EN, обе темы/ориентации.

## 3. NE-R7-005 — App Benchmark: доказательства и коррекция BT-D01–06 (P0/P1)
BT-D01: сохранить оригинальные безопасные scenarioId/revision/stepId/action/version/leaf testId, связи и исходный hash в manifest, summary, plan, results, timeline, CSV, evidence. Не заменять стабильные ID номером шага или хэшем сценария; runId/attemptId — отдельны. Внешние ID могут содержать приватную информацию: preview/redaction и отказ от небезопасного экспорта без явного выбора; при необходимости отдельное маркированное стабильное отображение original→alias (без раскрытия чувствительного оригинала), mapping/hash и корректное сравнение; не переписывать исходный файл. Если файл не содержит sensitive, экспортировать точные исходные байты, effective plan отдельно; изменение бюджета не повод подменять scenario. Исторический 1829 alias mapping восстановить только при наличии исходника и доказуемом соответствии action/version/params/order/dependencies; не исправлять архив задним числом.
BT-D02: подробные структурированные события Engine/Scoring/Memory, route/worker/probe, решение, причина, исходные счётчики, checkpoint, dependency, budgets, assertion evidence. Не только start/end; единая correlation схема §2. Важные шаги сохраняются инкрементально, sequence/gaps/truncation явно, bounded quotas; не создавать гигантские логи без необходимости. Не выдавать fixture за LIVE.
BT-D03: очищенные стеки при доступности; тип, message, cause, stack frames, thread, build, session, test, источник; отсутствие исключений vs отсутствие доступа различать. Privacy tests на синтетических секретах, не raw stacks, не требовать опасных разрешений. При отсутствии исключений честно EMPTY/NO_EXCEPTIONS_OBSERVED, а не fake stack. Отчёт после падения с ограничениями ОС, ApplicationExitInfo при доступности (уже R6), partial.
BT-D04: учёт фактических bytes локального loopback и внешнего трафика раздельно, TX/RX и scope/source/units, отдельно payload vs wire; 1829 evidence содержит 241 bytes на endpoint и 84 inspected response bytes, но performance traffic null NO_NETWORK_ACTIONS при реальной loopback пробе. Не суммировать эти два разных показателя в wire total. Согласовать counters/причины и бюджет всех реальных сетевых действий; null если нет счётчика; не писать NO_NETWORK_ACTIONS при выполненной пробе. Учитывать worker processes, retries, DNS, warmup согласно объявленному scope.
BT-D05 P0: независимое доказательство неизменности рабочих данных. Private scratch write/read/delete не доказывает неизменность production. Проверка реальных production handlers через изолированные зависимости и write-target guard, локальные pre/post hashes/versioned counts для защищённых таблиц/файлов (не экспортировать личный DB), результат сравнения + reason для допустимых внешних изменений, отрицательные тесты запрета записи, отмена/сбой/low disk/concurrent updates. Тестовые знания никогда не попадают в рабочую Memory. Не удалять реальные данные с последующим восстановлением. Не выдавать PASS полной изоляции по одному sentinel.
BT-D06: manifest/summary содержат модель, Android/API, ABI, build+commit+APK SHA (достоверный источник), версия registry/core/scoring/memory, network type/operator alias/context/profile/catalog, VPN selected vs actual verified, timestamps, clocks/metric scopes. UI подтверждает DBY2-L09/API31, в 1829 manifest этих device fields нет. Реально недоступное null+reason; не экспортировать идентификаторы пользователя.

Сохранить BT01 и BT01B оригиналами как регрессию. Схемы R6 остаются нормативными; расширения версионировать без скрытой ломки v1. Внешняя проверка ZIP (checksum, schema, paths, counts, references, original/effective hash, evidence/attempts, dependencies, contexts, no secrets), защита полного отчёта при очистке. Дефекты BT-D01–06 уже утверждены; не дублировать идентичные пункты R6, связывать IDs. Отдельно улучшить UI по R6 эталону: видимость полного плана, лист результатов, expected vs actual, timeline/detail, actual metrics, history, coverage, compare, экспорт. Никаких процентов «готовности приложения» по доле PASS.

## 4. Завершение NE-R6-001 — реальные операции тестирования (P0)
Сохранить полный норматив R6 (62 исходных критерия) и покрытие R4/R5 (162 исходные записи до supersession). Продолжить с реального состояния 1829, а не заново реализовывать runner. Проверить production integration всех восьми automatic action types, MANUAL отдельно. Недоступные action/version известные => BLOCKED, неизвестные reject; capability статический support реализации и динамические prerequisite/readiness различать (не обещать автоматическую работу от флага VPN). Registry — фактический export параметров/версий/leaf IDs/evidence limits/причин; неподдержанное не маскировать. Предлагаемые группы новых действий см. R7_EXTENSION, точные IDs/параметры фиксировать и экспортировать после реализации. Не изобретать фиктивный .netest для новой сборки заранее. UI даёт preview effective budget и изменение (40 MiB в BT01 ограничено 4 MiB), шаги/модули, 6 режимов, stop/pause/resume, SAF/share, history, coverage; не терять уже работающий import/export. Не добавлять произвольные shell/URL/code/intents. При недостающей функции сделать честное BLOCKED и план исправления, а не mock PASS.

Приоритет BT02: доказанный фактический маршрут active monitor, сбор текущих raw probes, manual/isolated/monitor на одинаковой strategy/profile/catalog и network context, Morphe ручное наблюдение отдельно; не подгонять под историческую 99,2%. Не отключать VPN пользователя, не применять новую стратегию без согласия. BT03: контроль внешнего тракта одного executor через production adapter, probe→listener→actual instance→target evidence, direct контроль только если доказан, локальный loopback не доказательство внешнего трафика. Отказ сети отделять от дефекта приложения; инфраструктурное invalid не учится. BT04/05/06: реальный bounded test run Engine creation/improvement, original untouched, complete generations, mutations/dedup/selection/retest/confirmation/checkpoint, no auto apply; no better — допустимо. BT07: Memory learning/protection/merge/dedup/rollback `.nek`, production guard. BT08 мониторинг/аналитика; BT09 реальный DNS transports, DoQ если доступен, иначе долг; BT10 whitelist V2 fixtures + live; BT11 библиотека/Data Manager/guide; BT12 stop/recovery/lifecycle/fault; BT13 performance; BT14 parallel scaling; BT15 empty vs frozen learned test memory; BT16 combined regression. Все группы из R6 остаются, включая 9 механизмов, Developer Test Suite, coverage, privacy, negative controls, actual UI and migrations. Сценарии ограничены ресурсами только в Benchmark; пользовательские ordinary исследования не имеют скрытых общего времени/поколений/числа кандидатов. Полные проверки физического устройства, реальная ASARTA/T2 отдельно; при недоступности сети/устройства предоставить точные сценарии, BLOCKED и следующее действие, не объявлять полную приёмку.

## 5. NE-R7-001 — прозрачность и результативность Adaptive Engine (P0)
Историческое наблюдение R5: 1:15:16, 9 поколений, 47 стратегий, 1740 проб, 1 исполнитель, повторная проверка, цель 90%, без общего времени; после stop в отчёте 1850 проб. Лучший результат «—», кандидатов нет, график горизонтальный, дубликаты/резерв «—». Это не доказательство нулевой эффективности или зависания. 47/75,27 мин ≈37,5 strategies/hour, ≈96 с на стратегию включая общий overhead, не измеренная скорость каждой задачи. Не считать отсутствие улучшения дефектом само по себе. Проверить контроль, real route, validity, selection/confirmation, storage, state rendering. Отдельно проверить прежние ошибки TD-01/02/03 и R5-01/02; старые 9 fatal 07.12 не подтверждают новые сбои.

Обязательные доработки: исходная контрольная стратегия (immutable, текущая валидная оценка/контекст/метрики, если невозможно — reason); лучшая предварительная и лучшая подтверждённая раздельно; валидный 0 != отсутствует; вывод «лучше не найдено» только при достоверной оценке, объяснить отказ/неподтверждение; график с настоящим временем/точками/пробелами, baseline, goal, best confirmed, промежуточный отдельным рядом (не ложный ноль). Реальные counters поколений, candidates generated/unique/tested/confirmed/rejected/invalid/pending, duplicates, reserve/second chance, probes planned/completed/successful/failed/invalid, workers active/requested/allowed и их состояния. Дать определения знаменателей, консистентность, корректный reset/resume, отсутствие double count. Top candidates: provisional vs confirmed, причина отклонения, сравнение исходной/категорий, copy/save существующим безопасным способом; не менять исходную или авто применять. Диагностика решений мутации/отбора/повторного теста/причины завершения, category/scoring validity; реальные события, а не шаблонные тексты. Статистика использования Adaptive Memory: hits, reused context-compatible evidence, external hypotheses, invalid rejected, learning writes, влияние на search сравнивать equal budget с empty/frozen memory, не приписывать hit причинный эффект без эксперимента. Справочник для метрик.

Сохранить R4-007/R5-006: structural parser, compatible mutations, dedup without semantic drift, diversity/elite/archive/second chance, cross-network hypotheses, learning/provenance, independent confirmation, checkpoint seed/RNG, stop conditions time/goal OR, both off unlimited, pause/stop/reset distinctions, safe resource constraints. Успех цели только подтверждённый и валидный. Инфраструктурная ошибка — диагностика/пауза, не обучение. Не превращать неутверждённые R5 optional extras в обязательные сверх утверждённого R7; здесь обязательна прозрачность, а не новый отдельный режим оптимизации. App Benchmark проверяет настоящие production paths на тестовых хранилищах; сравнивает known controls, random/old/Adaptive если доступны, equal time/probes/context, multiple seeds. UI две колонки на планшете, одна на телефоне, обе темы, no fabricated values.

### 5.1. INC-R6-0533 — обязательное уточнение P0
1. **Preflight и периодический контроль (P0).** Перед длительным обычным исследованием и bounded Benchmark проверить готовность одного реального исполнителя, локальный контроль и внешний контроль через зарегистрированный безопасный профиль, корреляцию экземпляра/маршрута, измеримость исходной стратегии. При невалидном тракте — ранняя диагностическая пауза/отказ с причиной, без генераций и обучения на invalid. При внешней недоступности отделять ресурс/сеть от инфраструктурного дефекта; не требовать успешности всех целей как условия исправности SOCKS. После restart, смены контекста или подозрения на деградацию повторить необходимые контроли. Не подгонять оценки к 90/99,2%.
2. **Типизация ошибок и политика остановки (P0).** Для каждой пробы фиксировать стадию (spawn/readiness, TCP до listener, SOCKS greeting/auth если применимо, CONNECT и код ответа, внешний DNS/TCP/TLS/HTTP, timeout/cancel/cleanup), результат и источник; неизвестное помечать. Разделить protocol violation, destination failure, network loss, cancellation, stale worker и route unknown. Не записывать содержимое трафика или секреты. Найти фактическую ветку, сформировавшую `1/12`, и объяснить её порог, окно, классификацию и решение. Единичная ошибка не должна необоснованно уничтожать всё исследование; если она указывает на нарушение изоляции или достоверности, немедленная безопасная остановка/пауза допустима. Проверить controlled 1/12, 0/12, повторяющуюся ошибку и потерю маршрута, не выводить правило из одного скриншота.
3. **Восстановление и checkpoint (P0).** При восстанавливаемом сбое изолировать неисправный экземпляр, сохранить валидный checkpoint/очередь/исходную стратегию, ограниченно повторить контроль с backoff, при необходимости пересоздать процесс, исключить поздние callbacks и повторный учёт; после подтверждения тракта безопасное продолжение. При неопределённом/опасном сбое остановить или диагностически приостановить, сохранить данные/причину и предоставить явное действие продолжения/нового запуска. Не создавать бесконечный retry-loop, не скрывать первую ошибку, не применять кандидата автоматически. Глобальный лимит обычного Engine не вводить. Сохранять только валидное совместимое evidence, invalid не снижает оценку стратегии и не обучает Memory; при подозрении на весь контекст пометить затронутый сегмент невалидным, не смешивать его с подтверждённым.
4. **Сверка счётчиков и терминального состояния (P0/P1).** planned/attempted/completed/valid/success/failure/invalid и retries раздельно, проверяемые знаменатели и per-candidate причины; восстановить, если возможно, из журнала, иначе unknown. Исходная оценка отдельно, best provisional/confirmed отдельно; без данных не рисовать значение 0. Итог INFRASTRUCTURE не равен «лучше не найдено». RU/EN сообщение: стадия, группа/объём, действие восстановления и ссылка на подробности; 0 active после stop корректно обозначать, requested/allowed отдельно. Сохранить исходное техническое сообщение в отчёте.
5. **Диагностика терминального сбоя (P0).** До освобождения исполнителя записать durable terminal event с run/session/context/build/core, worker instance, candidate/attempt/probe correlation, окном и счётчиками, классификацией, решением guard/retry/stop, доступными очищенными исключениями и результатом cleanup/checkpoint. Увязать summary, timeline, UI и full ZIP. При недоступности стека/данных — явная причина, не имитировать успешный экспорт. Журнал новой сессии отделить от старых 46 событий. Проверить, что сбой без Java FATAL тоже попадает в отчёт, и что после crash/kill восстановлен частичный журнал либо явно отмечен разрыв; не требовать невозможной записи после внезапного kill.
6. **Продолжительная проверка одного исполнителя (P0).** BT03/04/05/12: сначала быстрое воспроизведение controlled faults и production pipeline, затем ограниченный многопакетный live run и checkpoint recovery; только после успеха — контролируемый длительный прогон на HUAWEI Wi-Fi ASARTA, целевой горизонт не меньше 85 мин 10 с при доступности сети, с заранее утверждёнными budget/stop conditions, периодическими контролями и raw evidence. Продолжительность — ориентир воспроизведения этого наблюдения, не гарантия обнаружения редкого сбоя и не скрытый лимит обычного исследования. Не требовать ровно 57/2146 или достижения цели. Реальные отказы внешних ресурсов допустимы и классифицируются. Доказать валидный исходный контроль, независимость, отсутствие необъяснённого stop, сохранность checkpoint/данных, полноту отчёта. Если сеть/устройство недоступны — BLOCKED с подготовленным совместимым сценарием. До прохождения проверки одного исполнителя не повышать production parallelism. BT01/BT01B regression сохранить. T2 — отдельно.

## 6. NE-R7-002 — Adaptive Worker Scaling (P1; isolation/validity P0)
Причина одного исполнителя в R5 неизвестна; аудит actual scheduler, process support, configuration, core global state, route, readiness, resource policy; показать конкретную причину в UI и логах. Не просто выставить 8 в счётчике. Worker — изолированный executor стратегии, не количество сетевых запросов и не CPU cores. Реальный независимый native state (process isolation при globals), socket/port/lifecycle, queue/result ownership, correlation per probe, запрет VPN recursion/пересечения и загрязнения результатов. Доказать 1 затем 2→4→8, независимые args, control endpoints, cancellation and cleanup, проверка конфликтов с VPN/monitor/DNS/research. Отдельный final confirmation в одном исполнителе и сопоставимом контексте. Если уровень не доказан, не запускать на нём production; явное ограничение, причина и recovery. Не отключать чужой VPN. При system restrictions не обходить Android permissions.

Утверждённые восемь механизмов в одной подсистеме: Adaptive Worker Scaling (динамическая политика), Worker Isolation, Dynamic Load Balancing (очередь без двойной выдачи, backpressure), Worker Health Monitor (heartbeat, timeout/ошибки, quarantined worker, безопасное завершение, ограниченные retries), Adaptive Concurrency (отдельный global in-flight probes budget, per-worker limit, aggregate network contention), Resource Governor (CPU/RAM/thermal/battery/network/available storage, OS signals null если недоступно), Worker Efficiency Tracking (валидные probes/min, confirmed candidate throughput, resource/latency/invalid overhead по worker), Smart Task Scheduler (приоритеты controls, retest, promising candidates, fairness, independent confirmation). Не считать все пробы полезными. Масштабироваться по устойчивому улучшению валидной производительности с сохранением качества измерений, учитывать конкуренцию и нагрев, hysteresis/cooldown и достаточная выборка, чтобы не переключаться каждую секунду. При ухудшении снизить уровень; если валидность потеряна, pause/diagnose, invalid excluded. Числа порогов/cooldown не утверждены отдельно: выбрать и обосновать по измерениям, версионировать. Не обещать 8× или гарантированное ускорение.

Настройки создания/улучшения: «Исполнители», адаптивный/ручной режим; адаптивный max 1/2/4/8, ручной requested 1/2/4/8, actual allowed/active показывать раздельно; manual не обходить safety. Предпочтения учитывать нагрев/сеть/память, обязательные hard safeguards и достоверность всегда действуют. Рекомендуемый default auto с начальным 1 и максимумом 8 только при подтверждённых уровнях (конкретный default — проектная детализация, не молча менять рабочую конфигурацию). Показать reason (например, уровень изоляции не подтверждён), current decision, last change/time, реальные task progress и health. Не скрывать disabled levels. Dynamic change на безопасной границе, не потерять queue/checkpoint/counters. UI reuse R7 reference, RU/EN, context help.

BT14: последовательный локальный контролируемый тест 1/2/4/8, потом live только на уровнях прошедших isolation. Equal target/profile/args/budget, warmup, repeated interleaved controls, separate network contexts, per-worker and aggregate CPU/PSS/network/thermal/validity/P50/P95, valid probes/min and confirmed candidates/time. Не экстраполировать модель 37,5/h как результат; сетевой шум и разные устройства не смешивать. Проверить rollback 8→4→2→1, hung worker, failure/recovery, queue dedup, resource budget and stop; если 2 не доказан — 4/8 BLOCKED, не fake PASS. Пользовательская сеть/рабочая Memory не затронуты. Исправление старой native incompatibility при наличии относится к обязательствам R4/R6; не заменять backend без основания.

## 7. NE-R7-003 — локализация (P2)
В RU пользовательском интерфейсе «Воркеры» заменить на «Исполнители», корректные формы «Исполнитель 1», «2 исполнителя», «8 исполнителей»; в EN Workers/Worker. Все экраны/настройки/справочник/подсказки/пользовательские отчёты, не только текущая карточка. Stable IDs, internal workerId, log schema и API не переименовывать из-за локализации. Справочник: отдельный исполнитель стратегии, изоляция, отличие от concurrency, реальные ограничения. RU/EN, поиск старого термина как alias, context help.

## 8. Этапы, release gates, передача
A. Baseline actual repo/HEAD, existing progress/test matrix, сохранение uncommitted changes, проверка вложенных источников. Переиспользовать рабочие функции 1829. Привязать evidence; checkpoints в docs/R7_PROGRESS.md/R7_RESUME.md, также обновлять R6 status по исходным IDs. 
B. Общая диагностика §2/3: durable events, session/build separation, privacy, IDs, report schema, data guards, safe clear. Gate: tests of redaction, negative controls, cleanup invariants, old/new session export, BT01/BT01B compatibility, no loss; затем checkpoint commit.
C. Расширить R6 Benchmark и telemetry для реальных route/monitor/engine paths. Gate: live route proof или конкретный BLOCKED, external one-worker path tested, raw evidence, invalid gating, actual registry, independent oracle and sandbox. Если внешний контроль недоступен, не блокировать независимые offline группы; не повышать workers в production до доказательства. 
D. Реальный Adaptive Engine + UI §5: control/selection/candidates/counters/learning/stop; BT04–07 and R4/R5 regressions. Gate: подтверждённый production pipeline, baseline/original preserved, no invalid learning. Не требовать искусственного достижения 90% или гарантированного улучшения. 
E. Worker scaling §6 и локализация §7 (после gate INC-R6-0533 одного исполнителя; при BLOCKED разрешены только изолированные developer tests, не повышение production): 1→2→4→8 по доказательствам, isolation и resource controls, UI. Gate: нет ложного PASS higher level, safe fallback. 
F. Полное покрытие R6, все остальные BT и R1–R5 требования, сравнение, тесты fault/replay/watchdog/coverage/history, both themes/devices/orientations/system/RU EN/TalkBack, migrations, developer harness and physical HUAWEI Wi-Fi ASARTA/T2. Visual UI параллельно с этапами. Не делать staging APK с несовместимой подписью. Матрицы R4/R5/R6/R7: TODO/IN_PROGRESS/PASS/FAIL/BLOCKED, evidence links and reasons; старые IDs сохранить, supersession явно. Не приравнивать 62+162+R7 criteria к числу уникальных тестов. При P0 fail или mandatory unverified приёмка не подтверждена; честно partial. Уровни FIXTURE/INTEGRATION/LIVE/MANUAL/DEVELOPER раздельны. Codex не вправе сам объявить владельческую приёмку. 

После каждого этапа конкретный commit, тесты, changed files, доказательства/блокеры, следующий шаг в progress/resume; при лимите оставить проверяемую точку возобновления, не повторять доказанное без причины. Финальная сдача RU: APK actual package/signature/versionCode/versionName/ABI/commit/SHA256, инструкции обновления, actual capabilities JSON, совместимые проверенные `.netest` BT01/BT01B successor и BT02–16 по мере support, reports ZIP с raw evidence, coverage matrix, результаты developer tests, скриншоты визуального контракта, реестр дефектов/ограничений/изменений схем, сохранность данных, next exact step. Не подменять physical device Robolectric/HTML. Если окружение недоступно — BLOCKED и предоставить готовые сценарии для пользователя. R7 не закрывать фактически без испытаний.


---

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


---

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


---

# R7 visual contract — additive
Preserve R5 main reference and R6 App Benchmark reference unchanged. `NetEvolve_UI_Addendum_R7.html` supplements them with four screens: diagnostic sessions/clear, research progress, worker settings, report details. Reuses R6 colors/layout tokens and exact embedded NetEvolve logo. Illustrative counters only; no demo values in APK. Outer controls/tabs are prototype-only, not an additional app navigation. On wide devices use two columns, on narrow one; actual Android dp/rotation determines layout. Keep R5/R6 composition and all real functions. UI in both light/dark, phone/tablet × portrait/landscape (8 states), system theme, RU/EN, accessibility, context help. 

Diagnostic: current session, archive, category counts/size, full/selected export, individual and bulk confirmation, active protection, old build/unknown, start/end snapshot, markers, comparison and levels. Prototype shows clear/current archive and marker interactions, not file export or actual retention. Android also implements archived deletion/preview, all states/errors, real actions described in TZ. Research: baseline/provisional/confirmed, real graph/gaps, counters, worker tasks and decisions, Memory stats, candidate details; no fake 0. Worker settings: auto/manual, requested/allowed/active, limits1/2/4/8, mandatory safety, reason, runtime changes; prototype values are examples. Benchmark details supplement R6 for IDs, actual evidence, context, omissions, comparison. Existing R6 full UI and all 6 profiles remain required. Verify full Android visual contract, screenshots and real interactions; HTML browser tests only check mock presentation.

R7.1 INC-R6-0533: в существующем экране исследования показать preflight/пауза восстановления/окончательная инфраструктурная ошибка, фактическую стадию (или «не установлена»), числитель/знаменатель именно проблемного пакета, безопасное действие восстановления/экспорта, сохранность checkpoint, раздельные valid/invalid; no data не рисовать как 0. В обеих темах и RU/EN. HTML ранее утверждённого дополнения не изменён; эти error states являются текстовым дополнением к визуальному контракту, а не новой навигацией. 


---

## Archived unchanged v1.3.0

# NetEvolve — единая база знаний проекта

**Версия 1.3.0 · 08.12.2026 · R6: сбор требований закрыт, единственная правка NE-R6-001.**

Новый нормативный раздел K: App Benchmark (P0), система загружаемых сценариев, контрольных тестов и доказательных отчётов. Реализация R6 и фактическая приёмка R5 впереди. Текущий подтверждённый код/HEAD/APK неизвестны; не считать исторический APK 1824 текущим. Пользователь явно поручил подготовить ТЗ для Codex. После закрытия R6 новые самостоятельные правки — в следующем согласованном раунде. Не составлять промежуточные промпты без прямого запроса.

Раздел K имеет приоритет только в области App Benchmark. Все R1–R5, их статусы, защищённая Adaptive Memory, отсутствие скрытых лимитов обычного Engine, два главных приоритета и визуальный контракт сохраняются. R6 не объявляет ранее предложенные, но не принятые расширения R5 обязательными. Ниже включены полное ТЗ R6 и контракт протокола, затем побайтно сохранённая база v1.2.0 (исторический статус R5 читать с учётом настоящего заголовка). Отдельно в ZIP R6 хранятся 62 критерия R6, 162 исходные записи R4/R5, 3 схемы JSON, 3 примера .netest, 3 fixtures и HTML-дополнение R6. Сами examples — проектный формат, не совместимость с имеющимся APK. Реальные возможности определяются экспортом registry после разработки. Владелец заменяет этот файл в источниках проекта; не утверждать автоматическое обновление.

Журнал: v1.3.0 — NE-R6-001 закрыт для новых требований; добавлена инфраструктура автоматизированной приёмки, предыдущие требования сохранены. SHA256 неизменённого блока v1.2.0: 29c5f9812f1059eecabfd2985c250b4925af742ad3c79a990ec1f2da4cb298d8

## K. Нормативный срез R6

# NetEvolve — техническое задание шестого раунда

**NE-R6-001 — NetEvolve App Benchmark** · P0 · 08.12.2026  
Сбор требований R6 закрыт по прямому указанию пользователя: это единственная правка раунда. Реализация и приёмка впереди. Не считать R5 реализованным: последняя документально наблюдаемая версия `1.8.2-netevolve-r4-debug`, Android API 31; актуальные HEAD, versionCode и APK установить в репозитории. APK 1824 — историческая R3.

## 0. Назначение, область и источники

В существующем Android-проекте NetEvolve реализовать встроенную систему комплексной функциональной диагностики, регрессионного и нагрузочного тестирования по импортируемым машиночитаемым сценариям. Вкладка «Инструменты» → «Бенчмарк приложения» (App Benchmark). Пользователь получает от ChatGPT файл сценария, импортирует, запускает на своём устройстве, экспортирует результаты и вручную передаёт их ChatGPT для независимого анализа; Codex устраняет дефекты, затем тот же сценарий используется на новой сборке. Не требовать ПК, root, ADB, облака, аккаунта, API ИИ или постоянного подключения для основных встроенных проверок. Не добавлять шестую вкладку. Не делать из приложения удалённо управляемый исполнитель произвольного кода.

Источники: `history/NetEvolve_R5_Package.zip` неизменён (в нём R4, R3/R4/R5 HTML, матрицы, дефекты, контракты, скрины, реестр исследований). `NetEvolve_Project_Knowledge.md` v1.3.0 дополняет v1.2.0. Нормативная сила R1–R5 сохраняется; явно заменённые положения брать из R5 PROPOSALS_AND_SUPERSESSION. Не превращать неутверждённые предложения R5 в обязательные. R6 добавляет инфраструктуру проверки, не заменяет Adaptive Engine/Scoring/Memory, не меняет заводские параметры, формулы, каталоги, рабочие функции или правила маршрутизации. Два главных приоритета прежних раундов сохраняются. Все нижеуказанные технические детали (названия схем, лимиты сценария, форматы отчёта, рекомендуемые профили) — конкретизация концепции R6, подлежит проверке в разработке; не объявлять существующим API. Отклонения от контракта фиксировать и обосновывать, не менять тихо.

## 1. Результат и архитектура

Компоненты (названия логические, адаптировать к существующей архитектуре):
- Benchmark Runner — ограниченный интерпретатор .netest, планировщик, зависимости, состояния, отмена, контрольные точки, watchdog, восстановление, безопасный scheduler с ресурсным арбитром.
- Capability Registry — канонический версионируемый реестр действий, параметров, prerequisites, доступности, связанных критериев и источников доказательства. Из него формируются встроенные профили, валидатор и экспорт возможностей. Не перечислять заглушки как реализованные.
- Test Library — реальные адаптеры production-компонентов, фиксированные контрольные данные, регрессионные тесты, интеграционные и ручные шаги. Не создавать «тестовую» реализацию функции вместо проверки production.
- Benchmark Sandbox — отдельные базы/репозитории, namespace, временные файлы, подменяемые только в тестовом контексте clock/network/fault adapters. Без записи в рабочую Memory и пользовательские данные. Dependency injection/явное разделение хранилищ; не полагаться на флаг интерфейса.
- Benchmark Telemetry — структурированные события, исходные измерения, результаты, performance samples, ошибки и доказательства с runId/testId/attemptId, версиями, монотонным и календарным временем.
- Benchmark Report — атомарный экспорт, проверяемый manifest, история, отчёт HTML/JSON/CSV/JSONL, сравнение сборок и Coverage Tracker.
- Developer Test Suite — отдельные unit/integration/instrumentation/UI/benchmark проверки для Codex/CI; на физическом устройстве встроенный runner там, где это возможно. Не требовать, чтобы обычное приложение само управляло системным UI или завершало себя для теста cold start.

Переиспользовать общую методологию Adaptive Scoring (NE-R5-003) и её версии, но независимые эталонные assertions/fixtures не должны вычислять ожидания тестируемой функцией. App Benchmark не является ещё одним сетевым рейтингом стратегий. Покрытие функций и результаты приёмки — отдельная система.

## 2. Пользовательский поток

1. Открыть «Инструменты» → «Бенчмарк приложения». Определить фактическую версию, сеть, состояние VPN/исследований, поддержку тестовых возможностей. Показать неизвестные поля честно.
2. Выбрать встроенный профиль либо импортировать `.netest` через Android SAF. Кнопка «Экспорт возможностей тестирования» доступна до импорта. Файл описывает конечный план, не текстовое ТЗ и не скрипт. Сохранить исходные байты, SHA-256 и эффективный план (если пользователь сделал выборочный запуск).
3. Предпросмотр: имя, версия схемы, источник (локальный/внешний, не утверждать доверенность по checksum), шаги/модули, зависимости, режимы, лимиты времени/сетевых запросов/трафика/диска, требуемые действия пользователя, влияние на VPN, совместимость и неподдержанные пункты. Не запускать при импорте. Пользователь явно нажимает «Запустить». Влияющие на рабочее соединение действия требуют отдельного осознанного подтверждения; файл не может его предоставить.
4. Preflight: достаточное место, разрешения, поддержка действий, наличие fixtures, пригодность сети/маршрута, отсутствие конфликтов, возможность гарантировать изоляцию и запись отчёта. Не считать отсутствие внешней сети дефектом алгоритма; офлайн проверки должны работать независимо. Если критическая инфраструктура не готова, зависимые тесты BLOCKED; независимые могут выполняться.
5. Последовательно выполнить план с ограниченной конкуренцией внутри поддержанных действий. Отобразить реальные стадии, длительность, число завершённых/запланированных, текущий тест, результат, ресурсную нагрузку, причины паузы/ошибки. Разделить автоматический и ручной этап. Пользователь может уйти со страницы; сохранять состояние и не дублировать запуск. Фоновая работа только через допустимый механизм Android, видимое уведомление там, где требуется; если ОС останавливает процесс, сохранять частичный отчёт.
6. Пауза (безопасная граница; не ложно показывать paused до остановки действий), продолжить, стоп (отмена задач, освобождение сокетов/worker/файлов, восстановление конфигурации). При остановке сохранить всё измеренное. При сбое — аварийная сессия; после следующего запуска восстановление/экспорт/продолжение только после повторного preflight. Незавершённый шаг либо ABORTED, либо повторяется с новым attemptId; не менять историю попыток. Для изменившейся сети открыть новую контекстную секцию или заблокировать зависимые проверки; не смешивать. Не продолжать необратимое действие автоматически.
7. Отчёт: PASS/FAIL/BLOCKED/SKIPPED/ABORTED, перечень дефектов и требований, реальные метрики, детализация, экспорт полного или компактного ZIP и «Поделиться» через системный диалог. История запусков, фильтры по сборке/сети/сценарию, повтор, сравнение. Ничего не отправлять автоматически.

## 3. Сценарий, реестр и безопасность импорта

Обязательный контракт `protocol/PROTOCOL.md`, `scenario.schema.json`, `capabilities.schema.json`, `report.schema.json`. Примеры `.netest` и контрольные fixtures в пакете — спецификация будущего протокола, не утверждение текущей совместимости. Codex реализует валидатор, регистрирует действия и проверяет примеры end-to-end. JSON Schema — структурный слой; второй семантический слой обязателен (реестр параметров, зависимости, лимиты, capability/version, режимы, prerequisites и доказательства). Версию, неизвестные поля и операции проверять до выполнения. Не игнорировать непонятную инструкцию. Отсутствие известной, но недоступной возможности — BLOCKED или отказ запуска с диагностикой в соответствии с контрактом, а не PASS. Не принимать inline code, произвольные shell/URL команд, динамический DEX/JNI, JS/Python, рефлексию из файла, intent/component names, произвольный доступ к файлам/БД, обход разрешений. Только зарегистрированные типизированные операции с локальными ограничениями; входные строки не исполняются. Сценарий не может расширять реестр или снимать ресурсные/приватностные ограничения. Строгий JSON, ограничение размеров, числа шагов/глубины/длины, отказ от duplicate keys, NaN/Infinity, проверка типов/диапазонов/неизвестных ссылок, запрет циклов, bounded retries. Никаких удалённых сценариев без явного импорта.

Capability Registry: кнопка «Экспорт возможностей тестирования» формирует JSON актуальной сборки с каждым действием, версией, схемой параметров, разрешёнными fixture IDs, типом доказательства, prerequisites, режимами, safety class, максимальными ресурсами, статусом supported/unsupported и причиной, ссылкой на requirement/test IDs. Экспортировать реальный реестр, не каталог желаемых функций. Стабильные IDs; при несовместимом изменении version bump. Проверка CI: экспорт схемы соответствует обработчикам и ограничениям; нет orphan actions/дубликатов, неизвестное действие не выполняется; тест обратной совместимости по заявленным версиям. Отчёт включает копию/хэш фактического реестра. ChatGPT составляет сценарии в пределах экспортированных возможностей; новый тип теста требует реализации в Codex, а не нового исполняемого скрипта.

## 4. Режимы и ресурсные ограничения

Быстрый (ориентир 1–3 мин, smoke критических функций); Стандартный (5–15 мин, основные сценарии); Полный (15–60 мин, все доступные автоматические группы + отдельные manual/developer пункты); Нагрузочный (1–8 ч, повторные циклы, leak/ANR/thermal, отдельное подтверждение и доступная остановка); Регрессионный (известные ошибки и ранее проваленные критерии); Выборочный (произвольный поднабор поддержанных шагов и их prerequisites). Встроенные профили versioned, не требуют импорт. Длительности только плановые ориентиры, показать расчёт/верхнюю границу при наличии; не обещать точное ETA. Все режимы разрешают экспорт и историю. Быстрый не может считаться полной приёмкой. Выбор модуля не удаляет prerequisite молча.

Верхние пределы сценария: finite wall-clock budget, timeout на шаг, bounded repetitions/retries, max probes, max traffic, max report/storage; пользователь видит их заранее; реестр может задавать более строгие пределы. Различать запланированные пробы, фактические попытки, DNS/TCP/TLS/HTTP операции, прогрев, bytes; отменить при превышении с диагностикой. Ограничения исключительно внутри App Benchmark; обычный автономный Adaptive Engine по R4/R5 по-прежнему без скрытых глобальных лимитов. Нагрузочный режим не создаёт неограниченный трафик и не меняет системные настройки термоуправления. При перегреве, низком заряде, памяти/диске — видимая пауза/прерывание; фиксировать реальные доступные признаки, не придумывать датчики. Не запускать все live network тесты одновременно (конфликт и загрязнение измерений). Сохранять нагрузку бенчмарка отдельно, учитывать overhead логирования.

## 5. Независимые уровни доказательств

- FIXTURE: детерминированные входы с заранее известными ответами; отдельные golden assertions, включая отрицательные тесты и границы. Не использовать production-формулу для ожидания. Проверять, что намеренно неверное значение/путь действительно FAIL (negative controls).
- INTEGRATION: настоящие компоненты NetEvolve, изолированный тестовый repository, локальная сеть/контролируемый test endpoint, настоящие сокеты/ядро/парсер; записать используемые адаптеры и путь. Отличать fake/mock от production integration. Fixture transport не доказывает live DNS/VPN.
- LIVE: реальный телефон/планшет, проверяемый маршрут, оператор, выбранный профиль и actual active config, отсутствие смены контекста, независимые контрольные пробы. ASARTA/T2 отдельно; при недоступности BLOCKED. Сетевой отказ может быть валидным наблюдением без дефекта ПО; не превращать блокировки провайдера в FAIL вычислительной логики. Сопоставлять ожидание именно с проверяемым инвариантом.
- MANUAL: короткий управляемый шаг с инструкцией, ожидаемым результатом, пользовательским подтверждением/комментарием/артефактом. Не выдавать за автоматический PASS. 4K60 Morphe, превью/буфер/остановки требуют реального наблюдения или разрешённой телеметрии видеоклиента; метаданные трафика не заменяют. Не делать вывод о работе чужих приложений по объёму трафика.
- DEVELOPER: unit/instrumentation/UI Automator/совместимый Macrobenchmark и внешние измерения, cold start, force-stop/upgrade, системный UI, процесс смерти, приёмка по эталонным скриншотам. Использовать фактически поддерживаемые Android/Gradle/API. Отдельные package/process/harness там, где требуется. Обычный APK не должен просить Accessibility для автоматизации всего устройства, root, shell или расширенные разрешения только ради отчёта. Неподдержанные доказательства отмечать BLOCKED. Инструменты разработчика не заменяют реальный HUAWEI.

## 6. Обязательные группы тестов (Test Library)

Реализация покрытия — по `requirements/COVERAGE_BACKLOG.tsv`: 77 исторических критериев R4 + 85 R5, оригиналы сохранены, пересечения/переопределения документировать. Не считать 162 уникальными функциями. Для каждого актуального критерия сопоставить один или несколько стабильных test IDs, требуемые уровни доказательства, fixture/ожидания и фактическую доступность. Если критерий требует 8 визуальных состояний, один screenshot не закрывает его. Для каждого прежнего TD создать воспроизводимый регрессионный тест либо конкретный BLOCKED с причиной. Следующие группы обязательны; полнота не ограничивается примерами сценариев.

### 6.1 Adaptive Scoring, ручной тест и мониторинг
- Формулы R5-003: стабильность = ресурсы со всеми успешными повторами / число ресурсов полного валидного цикла; доступность = хотя бы один успех / число ресурсов; отдельно доля успешных проб; P50/P95 только по успешным запросам, с объявленным методом квантилей, размером выборки и единицами. Прочерк/invalid для отсутствия измерений; не выдавать 0 за invalid. Валидный полный цикл с нулём успехов — 0% стабильность/доступность, задержка null. Отмена/пропуски/инфраструктурные ошибки не учатся. Проверки разной размерности, пустых данных, Double/NaN, округления RU/EN, critical categories, дубли/разные методы и контексты. Golden fixture scoring-mixed-01 (40%, 80%, 60%) и invalid fixture; отдельная проверка quantile convention, не навязывать новую формулу R5.
- Проверить, что все потребители используют единую версию Scoring и совпадают на одинаковой выборке/контексте. Ручной тест (multiline, профили, счётчики, stop/export/history), active monitor, автономный isolated worker: фактические route/core/strategy IDs и контрольные наблюдения. ASARTA S14.39 — контроль, не подгонять под метку 99,2%. Т2 S56.4 — отдельный контроль; не применять автоматически к чужой сети. Сопоставить результаты с Morphe manual (4K, превью, время/сценарий), не считать исторический результат текущим. Повторить TD-R5-01: 3/66 и 5% — историческое наблюдение, не ожидаемый результат.
- Мониторинг: fresh/stale, отключённое соединение, отсутствие данных, смена профиля/сети, фон, интервалы, confirmed deterioration, отсутствие автоматической смены стратегии, 3 кольца, график с настоящим временем/пропусками, категории, per-app только если атрибуция доказана. История/агрегация/TTL/экспорт, не усреднять медианы. Пассива: реальные bytes, единицы и интервал; интенсивность != пропускная способность, не определять видео из TLS.

### 6.2 Adaptive Engine / создание / улучшение
- Реальный structural parser, эквивалентность/дедуп без смены семантики, совместимость native core; проверять invalid args, правильный args round-trip и безопасные границы мутаций, не исполнять произвольный код. Генератор, evolution, diversity, archive/Pareto/second chance, learning, provenance, simplify/retest, feedback, cross-network hypotheses, версии, injection/lineage по R4-007. Инъекция тестовых сценариев не означает добавление в рабочую библиотеку.
- Readiness, реальный listener isolated SOCKS и контролируемый end-to-end проход через один worker; probe ID коррелирует с конкретным экземпляром/командой. Ручной vs автономный контроль с одинаковым профилем. `No probes reached the isolated SOCKS listener` = инфраструктурный BLOCKED/FAIL соответствующего тракта, не плохая стратегия; проверка invalid не обучает Memory. Не масштабировать 2/4/8 до доказанной изоляции одного; проверить total concurrency/нагрузку, разные args и порты/сокеты, отсутствие рекурсивного VPN, graceful teardown, не вмешиваться в пользовательский VPN.
- Улучшение: оригинал неизменён, текущий контроль измерен, сопоставимый кандидат, независимое подтверждение, критическая категория не ухудшена незаметно, честное «лучше не найдено»; не применять победителя автоматически. Создание: отбор и ранжирование, прогресс/реальные счётчики, подтверждённое vs предварительное. Сравнить random/old/Adaptive равным временем и ресурсами (если старый доступен), время до подтверждённого результата, valid probes, false winners, качество и нагрузка; отдельные seeds и test memory (empty/frozen accumulated snapshot), чередование порядков/контролей live, не обещать воспроизводимость внешней сети. Replay на прежних данных только offline evidence.
- 4 сочетания time/goal, OR при обоих; отсутствие скрытого лимита обычного Engine проверяется детерминированным scheduler/часами и контролем configuration, не бесконечным live запуском. Pause/resume/stop/reset (R5-004), checkpoint/seed/RNG/queue/versions, отмена и late callbacks, безопасная остановка/восстановление. Проверять TD-01 TLS cancel в IO/StrictMode, TD-02 формат Double, TD-03 SOCKS, TD-04 преждевременная остановка, TD-05 маршрутизация, TD-06 Android parser. Старые логи не доказывают новые вылеты; нужен текущий build/run ID.

### 6.3 Adaptive Memory / библиотека / Data Manager
- Проверить сохранность 9 типов знаний, provenance, version/context, trust, локальную validation, dedup/идемпотентность, отрицательный опыт vs invalid, feedback отдельно. `.nek` data-only; export/import/merge/selective/restore/replace, snapshot/rollback/atomicity, несовместимый/опасный/повторный пакет, low storage, Privacy Filter, Inspector, compact without loss, блокировка записи при reset, недопустимое воскресание checkpoint. Общая очистка/TTL/cache/history/settings/reset исследования не трогают Memory. Только TEST namespace, fixtures и временные копии; сброс реальной Memory никогда из сценария. Проверять реальные production handlers через изолированные зависимости. Сравнить защищённые инварианты до/после; хэш/счётчики рабочих данных локально с учётом допустимых фоновых изменений, не экспортировать весь пользовательский DB.
- Библиотека: inline папки и стратегии на главной, полное parity, ID, поиск, сортировка, редактирование/перемещение/копирование/описание/закрепление, импорт native v1, round-trip, ошибки формата/размера, без дубликатов, обновление двух представлений, выбор VPN off/on в разрешённых режимах, отсутствие автозапуска и потери scroll/expanded. Тестовые папки не видны обычной библиотеке. Шесть заводских списков, 79 точных записей, имена без Universal, миграция по ID; не подменять отсутствующие точные файлы похожими.
- Data Manager: размеры, TTL, preview/confirm, агрегация с сохранением знаменателей/распределений, WAL/компактификация, low disk, backup/restore, очистка защищённых данных запрещена, очистка тестовых данных и история App Benchmark. Миграция DB/приложения и обновление с сохранением пользовательских данных — DEVELOPER test на копии, не самоустановка APK или очистка production. Проверка справочника и диагностических отчётов, настройки, latency и прочие Tools по R4/R5.

### 6.4 VPN/SOCKS, DNS, белые списки и сеть
- VPN жизненный цикл, активная/выбранная конфигурация, переключение с откатом, один системный VPN, разрешения, per-app только реально доказанные UID/flow, конфликт/смена сети; direct контроль должен быть доказан. Не отключать чужой VPN автоматически; тест системного VPN только с отдельным consent, предварительной проверкой возможности безопасного восстановления; при невозможности BLOCKED. Не считать восстановление успешным без проверки фактического состояния.
- DNS Benchmark: presets, IPv4/IPv6 отдельно от A/AAAA, реальные UDP/TCP/DoT/DoH/DoQ, настройки/категории/резолверы, групповой выбор, progress/stop/reset/history/export, прогрев исключён, четыре KPI, логарифмический scatter и корректные точки/квантили/отдельные failures. Исследовательский профиль 18×5×20=1800 +180 warmup — точные домены из проекта, не выдумывать. Контролируемый ответ и ошибка, реальный транспорт; неподдержанный DoQ BLOCKED, долг остаётся. Не тестировать внешний сервер бесконтрольным потоком.
- Белые списки V2: 120 точных A32/B33/C55, пользовательские отдельно, Wi-Fi/mobile, direct/VPN warning. Fixture 24/24/47 при валидных независимых ответах => отсутствие признаков по утверждённой стартовой эвристике; подтверждённые признаки A>=85%, B<=40%, C<=20% требуют независимого повтора, C>=80% отсутствие при пригодности. Все нули, DNS fail, portal, TLS/cert, 403/404/redirect/5xx, зависимость инфраструктуры, смена маршрута, отмена — не ложный итог. Прогресс отдельно от классификации. Сравнение точных URL и стадий с white-list-test 1.1 при одинаковых условиях; оригинал внешний контроль, не абсолютная истина. Историческая разница 95/120 vs 119/120 и 360/360 не новый замер. Фоновый режим и история по R5. Не утверждать реальное наличие whitelist на основании симуляции.

### 6.5 UI, документация, совместимость и производительность
- Все 5 вкладок, навигация, менеджеры overlay, Smart Laboratory, выбор приложений, темы (system/light/dark), RU/EN, сохранение state при повороте/возврате, доступность TalkBack, ошибки/empty/active/paused. Встроенный runner проверяет доступные модели/состояния и собственные UI-инварианты; внешний instrumentation и скриншоты подтверждают реальное UI. Не выдавать программный вызов ViewModel за проверку жеста/отрисовки. R3/R4/R5 visual acceptance полностью сохраняется; новый раздел — отдельное дополнение `reference/`.
- Справочник, контекстная помощь, актуальные ссылки/переводы, офлайн. Добавить статьи App Benchmark, .netest, fixture, статусы, coverage, измерение ресурсов, приватность, восстановление.
- Производительность: monotonic durations, per-process CPU time/elapsed с объявленной нормировкой, RAM PSS/RSS/heap как разные метрики (доступность/источник), bytes RX/TX с областью измерения, battery/thermal status при доступности, UI frame/jank только при подходящем инструменте, socket/worker/file descriptors при разрешённом доступе, storage. Источники/единицы/частота/overhead/quality в manifest. Не подменять недоступное нулём и не заявлять точное энергопотребление по грубому проценту батареи. Нагрузочный тест: baseline, warmup, интервалы выборки, повтор, after-stop recovery, сравнение тренда/утечек, контролируемая нагрузка. Метрики приложения и целой системы не смешивать. Cold start/process-kill/ANR/global logcat — внешний developer harness или доступные сведения ОС; честные ограничения. При API>=30 при наличии допустимых данных ОС использовать ApplicationExitInfo для своего процесса, не обещать полные стеки native crash/ANR. Сведения о сборке/подписи/ABI и SHA APK брать из фактической сборки, не угадывать.

## 7. Статусы, покрытие и независимая оценка

Индивидуальный testResult: PASS только при выполненном независимом assertion, выполненных prerequisites и достаточном доказательстве; FAIL — выполненная проверка с нарушенным ожиданием; BLOCKED — отсутствует необходимая возможность/условие/артефакт или зависимость; SKIPPED — явно исключено из выбранного плана (с причиной); ABORTED — начато, но отменено/прервано/бюджет исчерпан без вывода. Unknown или internal error не превращать в PASS. Падение тестируемого компонента = FAIL если наблюдение доказывает нарушение; сбой самого runner без доказательства — ABORTED/BLOCKED. Неуспешная попытка сохраняется, даже если повтор прошёл; политика итогов при flaky отражает все попытки, не retry until pass. Повторный запуск — новый runId. Run state отдельно от статуса теста: imported/ready/running/pausing/paused/stopping/completed/aborted/error/interrupted. У каждого шага одна итоговая запись и история попыток; не начатые после stop пометить SKIPPED с причиной, не прошедшими.

Отображать PASS/FAIL/BLOCKED/SKIPPED/ABORTED с числителем и знаменателем; доля PASS от всех запланированных отдельно от PASS/(PASS+FAIL), null если знаменатель ноль; никаких усреднений процентов по модулям. Coverage: актуальные criterion IDs с достаточными доказательствами / все актуальные criterion IDs; отдельно автоматическое, live, manual/developer, пройденные и непроверенные, список superseded. Наличие теста/запуск/покрытие/успешность — разные показатели. Не считать частичную проверку целого требования полной. Один P0 FAIL или непроверенный обязательный P0 означает техническая приёмка не пройдена/не подтверждена, даже при 99%. Полный release gate учитывает все обязательные требования, не только P0. Runner сам не может объявить окончательное принятие приложения пользователем.

## 8. Девять механизмов (в составе NE-R6-001)

1. Regression Suite: стабильные тест IDs, ссылка на TD/criterion, воспроизводимые шаги/ожидания, неизменяемые исходные примеры, добавление regression при исправлении. Сначала TD-01/02/03 и TD-R5-01/02/06/07/09/10, затем все доступные остальные; открытые не скрывать.
2. Automatic Differential Testing: сравнение одинаковых test IDs+versions+effective scenario+fixture/catalog/score/core context, сопоставимость с объяснением, matched/new/missing/changed, PASS→FAIL, FAIL→PASS, blocked transitions, delta absolute/relative только при валидных знаменателях и одинаковых единицах. Не смешивать аппаратные условия или ASARTA/T2. Изменение методики требует отдельной серии/пересчёта по достаточным raw данным. Не сравнивать примеры с фактом. Отчёт baseline id/hash, повторяемые замеры и вариативность; единичный шум сети не объявлять регрессией без подтверждения.
3. Fault Injection: только изолированные adapters/fixtures, разрешённые типы timeout/DNS/TCP/TLS/HTTP/storage failure/corrupt import/cancel/process simulation; снять инъекцию в finally, проверить обычный путь. Нельзя разрывать рабочее соединение, заполнять реальный диск, отключать системную защиту, вызывать реальный crash основного процесса из сценария. Истинный process death/upgrade — внешняя среда.
4. Deterministic Replay: сохранённые допустимые raw measurements + version/seed/clock/config, воспроизводимость алгоритма и независимый oracle, отдельный namespace, никакого обучения production; replay != live.
5. Benchmark Watchdog: heartbeat, отсутствие прогресса, per-step deadline, cancel/join, resource cleanup, классификация причины; bounded recovery. Если worker нельзя остановить, остановить зависимые шаги и показать ошибку, не запускать дубликат; сохранять отчёт. Watchdog не меняет правила обычного Engine.
6. Adaptive Testing: при FAIL/BLOCKED запускать только заранее зарегистрированные диагностические шаги по разрешённому плану и лимитам, с идентификатором parent test, reason и effective plan; не выдумывать действия и не заменять первичный FAIL. Не повторять весь тест без причины; повтор может быть предложен пользователю. Зависимые шаги BLOCKED, независимые продолжаются.
7. Capability Registry: см. §3, versioned schema and actual export.
8. Coverage Tracker: см. §7, traceability всех прежних и новых требований.
9. Benchmark History: хранить неизменяемые завершённые/частичные отчёты, сопоставимые сравнения, открытие, выбор baseline, повтор, экспорт, delete отдельной истории с подтверждением. Политика размера/TTL регулируется Data Manager; активная сессия и помеченные эталонные отчёты защищены от автоматической очистки; при нехватке места безопасно завершить. Интеллектуальная память не относится к Benchmark History.

## 9. Телеметрия и отчёт

См. `protocol/PROTOCOL.md` и schema. Каждое событие содержит runId, event sequence, stepId/attemptId где применимо, wall UTC и elapsed monotonic; версии, scope, source, route/adapter/worker IDs; raw observations, expected/actual, assertion source, reason code, refs доказательств, durations, counts. У сетевых проб — target ID (без секретного URL), метод, стадия, статус/контракт, latency/unit, timeout, фактический маршрут/контекст, retry/fallback, valid/invalid reason. События Engine — поколения, кандидаты, валидные/invalid, решение/причина, очередь, worker, checkpoint, learning write target. Memory — действия/результаты/счётчики/происхождение, без полного дампа личной памяти. Performance — источник, scope, unit, time/sample, missing reason. Не записывать содержимое трафика/тела страниц, credentials, cookies, tokens, личные IP/SSID/BSSID, данные других приложений, идентификаторы устройства/аккаунта. Локальный случайный context alias вместо личных данных; разрешённые оператор/тип сети/модель ОС. Редактирование диагностических логов/stack trace, аргументов с приватными host/list и screenshot preview перед share; по умолчанию исключить чувствительные кадры/файлы. Сценарий с чувствительными строками: копия для share redacted + hash original и flag, локальный original не отправляется. Никакой автоматической отправки.

Запись инкрементальная, durable journal с монотонной последовательностью, транзакции/atomic snapshots на границах шагов, последние незаписанные события могут быть потеряны — фиксировать gap/partial, не обещать сохранение последней строки при hard kill. При старте reconcile незавершённых сессий; отдельные run/attempt IDs, частичный export, resume совместимой версии или новый run. Ошибка записи/квота -> остановка с причиной и best-effort partial export. Файлы отчёта ограничены, compact vs detailed; loss/truncation явно, raw обязательны для независимой проверки утверждения, при отсутствии evidence не PASS. ZIP без произвольных путей, хэши каждого payload, проверяемая структура, manifest/schema version; отчёт HTML статический, экранирование внешних строк, без внешнего JS/ресурсов. Все данные отчёта локально до явной отправки.

## 10. Изоляция, конфликты и восстановление

Обязательный P0. Тестовый runner не получает право писать в рабочую Memory, библиотеку, пользовательские профили, доменные списки, настройки, историю и backup; доступ к production-readonly — только минимальные метаданные/контрольная стратегия с согласием. Тесты разрушительных функций используют синтетические данные или тестовую копию с отдельным ключом хранилища и фактической проверкой пути записи/удаления. Никакой «удалить реальные данные и восстановить из backup». Для live действий, затрагивающих runtime, preflight, mutual exclusion с исследованием/DNS/monitor/VPN, отдельное локальное согласие и snapshot только необходимых настроек. При невозможности изоляции или восстановления — BLOCKED. Не прерывать работающий пользовательский VPN/чужой VPN автоматически; если нужна смена состояния, явно показать влияние, получить подтверждение и доказать восстановление; если ОС требует пользователя — guided step. Restore в finally и durable recovery journal, после process death сверить actual state; при невозможности честно показать требуемое действие. Не затереть изменения пользователя, сделанные во время теста. Проверить отмену, pause, rotation, background, restart, low disk, network change, multiple starts, simultaneous workers; реальные данные и Memory не меняются по инициативе теста. Не менять обычную retention или лимиты Engine. Любой дефект sandbox/data integrity — P0 release blocker.

## 11. Визуальный контракт

Вкладка «Инструменты» — новая карточка App Benchmark с flask/check/activity (не заменяет логотип NetEvolve). Сохранить утверждённый R5 HTML для остальных экранов. Дополнение `reference/NetEvolve_App_Benchmark_R6.html` — реализация согласованного в диалоге концепта (демо-состояния, не proof). Дизайн-система R5: тёмная #0a151c/#152831/#30404a, cyan/emerald; светлая #eaf2ff/#f8fbff/#d2e0eb, teal/gradient; действующие R5 tokens, оригинальный логотип, пять вкладок, скругления/иконки/типографика. Широкая компоновка: слева сценарий, режим, модули, preflight и управление; справа прогресс, результаты, графики/дефекты. Узкая: один столбец, настройки могут сворачиваться, старт/стоп/прогресс доступны. Не ограничивать широкую панель искусственно. Обе темы на телефоне/планшете, обе ориентации, системная тема, RU/EN, TalkBack, без горизонтального overflow. Не размещать demo значения в APK.

Состояния: no scenario/loaded/invalid/incompatible, preview and consent, ready, running/paused/stopping/manual step, finished/partial/error/interrupted recovery, detailed test, history/comparison, settings/capabilities export. Карточка устройства/сети/build/protocol; загрузка файла + кнопка экспорта возможностей; режимы 6; чекбоксы модулей и counts из плана; явный sandbox и budgets, preflight; запуск/пауза/продолжить/стоп, progress/actual counters, current stage, log summary; итоговые counts и критические blockers, детализация expectation vs actual/evidence; экспорт/поделиться/история/сравнение. Смена темы и навигация не прекращают выполнение, повторный запуск исключён. Контекстная помощь R4-009. UI-операции через реальные функции, а не имитацию; внешний HTML проверяет только композицию/демо interaction.

## 12. Приёмка, этапы и комплект сдачи

1. Baseline: установить actual repo/branch/HEAD/version/signature/ABI/build tools, не уничтожить незакоммиченные правки. Прочитать R5/R4 и сопоставить действующие критерии. Проверить существующие тесты; фиксировать их реальный результат. R5 не считать закрытым фактически.
2. Vertical slice P0: registry+schema validation, безопасный sandbox, runner, durable journal, independent fixture Scoring (positive + intentionally failing negative), report ZIP + validation. Доказать, что тест обнаруживает дефект, неподдержанное действие и invalid data, а не просто пишет PASS. Встроенный импорт/экспорт на устройстве.
3. Интеграции P0: реальный one-worker route/Scoring/Memory protection; регрессии TD, safe cancellation/crash recovery. При отсутствии реальной функции — честный FAIL/BLOCKED, не mock PASS. Исправление старого дефекта допустимо как исполнение уже утверждённого R1–R5, отдельный scope log; не расширять R6 новыми пользовательскими правками.
4. Полная библиотека и матрица coverage, DNS/white/monitor/library/data/UI/guide, live and guided tests; сравнение, replay, fault injection, watchdog, adaptive diagnostics, history, performance. UI внедрять параллельно, не в конце.
5. Developer harness + реальный APK, внешняя приёмка. Проверить schema fixtures и mutation tests, malicious/oversize scenario, failure paths, report roundtrip, stop/recovery, сравнение, privacy, обе темы/ориентации. Проверить физический HUAWEI ASARTA и T2 отдельно. Если устройство/сеть недоступны, BLOCKED и готовый файл сценария/точные ручные шаги; не выдавать emulator/HTML за физический результат.

`requirements/ACCEPTANCE_MATRIX_R6.tsv` — обязательные критерии R6; `COVERAGE_BACKLOG.tsv` — прежние 162 записи до учёта supersession, без новых фиктивных PASS. Сохранять исходные ID и evidence. Дополнить actual mapping: requirementId, criterionId, testId/version, level, required artifacts, status, blockers. Отдельные статусы разработки TODO/IN_PROGRESS/PASS/FAIL/BLOCKED не смешивать с test results. Передача владельцу: APK существующего package/signature совместимости с SHA-256/versionCode/versionName/ABI/commit, актуальный экспорт capabilities, реально проверенные built-in и импортируемые `.netest` для быстрого/полного/регрессионного/выборочного/нагрузочного профиля, отчёт с настоящего прогона и raw доказательствами, инструкция RU/EN, coverage mapping, реестр дефектов/ограничений/отклонений, скриншоты 8 сочетаний + system, результаты developer tests. Не объявлять весь App Benchmark завершённым при одном working fixture. Непроверенные требования остаются открытыми.

Документировать `docs/R6_PROGRESS.md` и `docs/R6_RESUME.md` в репозитории после каждого завершённого среза: commit, changed files, тесты/артефакты, незакрытые задачи, конкретный следующий шаг. Не перепроверять доказанное без основания; после исчерпания лимита продолжить с сохранённой точки. Пользовательский цикл после сборки: экспорт capability → сценарий от ChatGPT → импорт → run → ZIP → независимый анализ → targeted regression → новая сборка. Не требовать ручного прохождения всех функций после каждого обновления.


## K.2. Protocol

# NetEvolve Test Protocol — v1, контракт для реализации

Статус: проектный контракт R6, не API текущей сборки. JSON UTF-8, strict parsing; все времена в секундах, bytes — целые байты, задержки в ms, проценты 0..100. Идентификаторы case-sensitive. Версия `1` фиксирует структурный контракт; изменения семантики action — отдельная actionVersion. Неизвестные/несовместимые major отклонять до исполнения. JSON Schema 2020-12 — переносимая спецификация; Android может реализовать эквивалентный валидатор и проверяться теми же fixtures.

## Вход `.netest`

См. `scenario.schema.json`. Обязательны schemaVersion, scenarioId, revision, name, profile, isolation=true, writeToAdaptiveMemory=false, budgets, steps, report. `steps` — упорядоченный DAG: уникальные step IDs, dependsOn только ранее объявленные шаги, отсутствие self/cycles, зависимости считаются удовлетворёнными только PASS. Каждый шаг содержит зарегистрированные action/actionVersion, typed params, timeoutSeconds; необязательные dependsOn. Никаких executable commands, paths или произвольного расширения action registry. `params` валидируется action-specific schema из фактического реестра (в дополнение к общей схеме), с ограничением глубины/длины/размеров и семантики. Fixture ID — локальная зарегистрированная запись; inline произвольные fixtures не принимаются в v1. Ожидания хранятся в версионированном Test Library; сценарий не меняет pass oracle и не объявляет себя валидным. Новый тест с новым oracle требует реализации/ревью. `report` не может отключить evidence, необходимое для PASS. `maxDurationSeconds` измерять с момента старта сессии, включает паузы/ожидания (время активного выполнения отдельно); timeout шага не больше оставшегося бюджета. При исчерпании сессия корректно прерывается. Встроенный runner может использовать меньшие безопасные лимиты, но не молча: preview effective limits. Все числа в схемах — проектные ceilings, не целевые значения и не ограничения обычного Engine. Исходная предлагаемая квота файла 512 KiB, 500 шагов, глубина 16, строки <=4096 символов (отдельный parser rejects duplicate keys, nonfinite numbers, extra fields), run <=8h, step <=1h, <=100000 probes, <=256 MiB traffic/report. Оценивать ресурсы до запуска, реальные hard limits — по возможностям устройства и registry. Недопустимый файл — отказ импорта/запуска с конкретным reason; известная операция с unavailable capability — BLOCKED в плане/отчёте. Не допускать превышение budgets при вложенных suite actions, ретраях, adaptive diagnostics; учитывать все фактические сетевые операции и трафик; синтетические fixture observations не расходуют сетевой бюджет и считаются отдельно. Ручные разрешения задаются только локальным UI, никогда файлом. Сценарий по умолчанию не изменяет runtime; live тест при конфликте BLOCKED. `profile` — метка профиля, не grant полномочий.

### Реестр возможностей

`capabilities.schema.json`: actual build идентификатор, версия реестра, список actions, их версии, `supported`, причина, mode/evidenceLevel/safetyClass, schema параметров, fixture IDs, criterion IDs, ограничения и prerequisites. Registry содержит машинно применяемые ограничения, а не только описания. Экспорт из того же источника, которым пользуется runner. При отсутствии support reason обязателен. У каждого action свой handler, actual test IDs (листовые проверки), `criterionIds` — связи, не автоматический PASS требования. Не принимать schema из импортируемого `.netest`. Если реестр не знает action/version — reject до исполнения. Если знает, но недоступен — не исполнять, BLOCKED и зависимые BLOCKED. Поддерживаемые уровни FIXTURE/INTEGRATION/LIVE/MANUAL/DEVELOPER. DEVELOPER не исполняется обычным APK: guided/external evidence либо BLOCKED. Safety: SANDBOX_ONLY, LIVE_READ_ONLY, RUNTIME_CONSENT, MANUAL, EXTERNAL. Системные/привилегированные действия не становятся разрешёнными при RUNTIME_CONSENT. При импорте проверить сценарий против фактических версий. Действия примеров (спроектированные IDs, не реальный экспорт):

| action v1 | params | evidence | смысл |
|---|---|---|---|
| `scoring.verify_fixture` | fixtureId: scoring-mixed-01 или scoring-invalid-01 | FIXTURE | формулы, counts, invalid gating |
| `whitelist.verify_fixture` | fixtureId: whitelist-clear-01 | FIXTURE | R5 V2 классификатор |
| `benchmark.verify_isolation` | пустой объект | INTEGRATION | тестовая запись/удаление, production guard |
| `engine.verify_listener` | profileId: local-control | INTEGRATION | реальный изолированный listener с безопасным локальным контролем |
| `monitor.verify_route` | profileId: selected-strategy | LIVE | фактический текущий маршрут, без авто-смены |
| `monitor.collect` | durationSeconds: 1..900, profileId: selected-strategy | LIVE | настоящий мониторинг через действующую конфигурацию |
| `manual.morphe_observe` | durationSeconds: 1..900, collectMonitor: boolean | MANUAL | пользователь наблюдает видео/превью; при collectMonitor=true одновременно сохранять реальные мониторинговые пробы в том же контексте, без автоматического вывода о видео |
| `benchmark.verify_report` | пустой объект | INTEGRATION | консистентность, хэши, redaction на тестовом отчёте |

Codex реализует эти IDs (или документирует совместимую миграцию и обновляет примеры) и расширяет registry до полного покрытия. Profile IDs `local-control` и `selected-strategy` — обозначения адаптеров, не выдуманные существующие NetEvolve presets; live шаг требует реально выбранной/активной конфигурации, фиксировать её и не подменять. Отдельные leaf test IDs/версии для конкретных assertions; группа не может закрыть критерий без всех required evidence. В R6 при отсутствии операции — не делать заглушку, статус BLOCKED с причиной.

## Выход: ZIP

Рекомендуемое имя `NetEvolve_Benchmark_<versionCode>_<runId>.zip`. Фиксированные имена в корне, без абсолютных путей или `..`, вложенные скриншоты только под screenshots/; UTF-8, CSV с header, JSONL по записи в строке. `manifest.json` перечисляет payload с sizeBytes/SHA256, отсутствие данных, truncation, build, context, версии, runId, scenario hash и effective plan hash, время/статус; `SHA256SUMS.txt` хэширует все файлы, кроме самого себя (manifest перечисляет payload, исключая себя и checksum list). Не делать циклические хэши. Hash — целостность, не подпись достоверности. Сохранить возможность проверки offline. Общий структурированный `summary.json` + `test_results.json` соответствуют report.schema.json (один объект отчёта, допускается хранить его в `summary.json`, test_results.json — точная проекция results с теми же IDs). Сводка/leaf results не противоречат друг другу; validate cross-file. Все запланированные шаги и leaf results учтены с причинами, даже не исполнявшиеся. `scenario.netest` точные байты, если не содержат sensitive; при redaction явно маркировать originalHash/representationHash и иметь отдельно локальный original. `effective_plan.json` выбранные шаги, лимиты, dependencies, adaptive additions; `capabilities.json` реальный реестр или ссылка на неизменяемый локальный hash плюс inclusion в полном отчёте. `measurements.csv` raw сетевые измерения, `scoring.json` inputs/outputs/version, `engine_events.jsonl`, `memory_events.jsonl`, `performance.csv`, `exceptions.txt`, `timeline.jsonl`, `screenshots/`, `comparison.json` при наличии baseline, `report.html` статический отчёт, `SHA256SUMS.txt`. Если раздел не применим/нет данных, manifest указывает not_applicable/unavailable и причину; не наполнять демо-данными. Полный отчёт включает evidence каждого PASS. Компактный сохраняет results/manifest/scenario/существенные доказательства; если raw опущены, отмечает это и не заменяет полную независимую проверку. Отчёт после crash/stop — partial, не приписывать отсутствующие события.

### Семантика результатов

`results` — по запланированному stepId (один итог на шаг; `assertions` — все leaf test IDs/versions и статусы/expected/actual/evidence). При adaptive additions effective plan расширяется отдельным зарегистрированным stepId+parent. Агрегировать шаг: FAIL если доказан хотя бы один FAIL; ABORTED если нет FAIL и выполнение прервано; BLOCKED если нет FAIL/ABORTED, но необходимое доказательство отсутствует; SKIPPED если шаг целиком исключён; PASS только если все обязательные leaf assertions PASS. Необязательные проверки должны быть объявлены в registry, их пропуск не закрывает критерий. Причины у любого non-PASS, PASS имеет evidence и expected/actual. Не смешивать run status и test status. `attempts` сохраняет каждую попытку (не только последнюю); retries не скрывают FAIL/flaky. `contexts` связывает каждый live результат с route/operator/network/strategy/profile и версиями, при смене — новый contextId или BLOCKED. Null = unavailable, не ноль; причина обязательна. `metrics` произвольный список типизированных числовых значений с единицами/источником и missing reason; PSS/RSS/heap и CPU normalization отдельны. Внешний анализ пересчитывает counts/метрики по raw. Сравнение только сопоставимых test/fixture/scenario versions, условий и context; `comparison.json` перечисляет mismatches, transitions и evidence, не обещает сопоставимость из одного имени сценария.

### События (обязательная общая структура)

`timeline.jsonl`: `runId`, `seq` (возрастающий), `timestampUtc`, `elapsedMs` (монотонное время относительно запуска, при resume фиксировать segment), `eventType`, `stepId`/`attemptId`/`contextId` когда применимо, `payload` (типизирован по типу события). События start/end/preflight/step/attempt/route/worker/probe/assertion/resource/pause/resume/cancel/checkpoint/error/recovery/finalize. Путь к evidence — локальный относительный путь + record ID/line range; безопасный parser при чтении. CSV `measurements`: runId, stepId, attemptId, probeId, contextId, targetId, method, stage, responseCode, latencyMs, timeoutMs, validity, reasonCode, routeId, workerId, timestampUtc, elapsedMs. CSV `performance`: runId, stepId, contextId, elapsedMs, metricId, value, unit, source, scope, missingReason. Поля по применимости, не раскрывать личные адреса/секреты. Реальные timestamps и sample size. Все результаты, включая валидные отрицательные, immutable; изменение статуса — новая запись/событие, а не уничтожение исходного результата.


---

## Archived unchanged v1.2.0

# NetEvolve — единая база знаний проекта

**Версия 1.2.0 · 08.12.2026 · R5: сбор требований закрыт.**

Текущая наблюдаемая версия: `1.8.2-netevolve-r4-debug` (Android API31). Номер сборки и HEAD неизвестны; APK 1824 — историческая R3. Следующий шаг: реализация и приёмка R5 в Codex. Правки NE-R5-001–008. Следующие самостоятельные правки — только при согласованном открытии нового раунда или дополнения. Не писать промежуточные промпты Codex без прямого запроса; полный пакет после «Закончил».

## Приоритет и навигация

1. Части G–J ниже — актуальный нормативный срез R5, статусы предложений, дефекты и сохранённые стратегии. G имеет приоритет только в затронутых областях; H определяет, что принято/предложено/заменено. Сохранить R1–R4, не считать их реализованными без доказательств.
2. Далее — полный неизменённый текст базы 1.1.0 из R4 (A–F и прежний регламент); его старые статус/датировки/имена Universal и прежние правила белых списков исторические там, где изменены R5. Не считать их конкурентными требованиями. R4-008 теперь V2; R4-007 обязателен полностью; R4-009 контекстная помощь глобально.
3. Визуальный эталон отдельно `NetEvolve_UI_Reference_R5.html` + три точных DNS изображения в пакете, R4/R3 для неизменённых частей. Не подменять Android проверку браузером. Два главных приоритета — Adaptive Engine и дизайн.
4. Реестр исследовательских данных J: семь сохранённых исходных команд, плюс дополнительная «тест 1» в экспортной библиотеке; проценты из имён не новые измерения. История не заменяет проверку. Не смешивать контексты ASARTA/T2. Не повторять исследования без причины.
5. Защита: Adaptive Memory отдельное хранилище, не удаляется общей очисткой, интеллектуальные данные и пользовательская библиотека не подменяются. Импорт .nek data-only, внешние знания до локальной валидации отдельно. Не обещать возможности несуществующей реализации.

Обновлять тот же постоянный файл в источниках проекта при глобальных изменениях; владелец добавляет/заменяет файл. Не заявлять, что источник автоматически обновлён. Матрицы, скриншоты и исходные артефакты лежат в пакете R5. Источник предыдущей базы — версия 1.1.0 из полного архива R4, не устаревшая копия 1.0.0.

## G. Итоговое ТЗ R5

# NetEvolve — итоговое ТЗ пятого раунда R5

Дата среза: 08.12.2026. Сбор пользовательских требований закрыт по сообщению «Закончил». Реализация и приёмка R5 впереди. Текущая наблюдаемая версия `1.8.2-netevolve-r4-debug`, Android API 31; versionCode, commit, APK hash не установлены. APK 1824 — историческая сборка R3, не текущий подтверждённый номер. Работать в существующем проекте, не создавать новую архитектуру приложения с нуля.

## 0. Нормативность и порядок

Два главных приоритета: фактическая работоспособность Adaptive Engine и соответствие утверждённому дизайну. R1–R4 сохраняются полностью, за исключением явно заменённых требований. Полный неизменённый пакет R4 приложен в history; распаковать и прочитать его ТЗ, матрицу, технический реестр, договоры пресетов и визуальной приёмки. Новые R5 требования имеют приоритет только в затронутой части. Нельзя считать R4 выполненным только потому, что его debug-сборка существует. Новые предложения без явного согласия перечислены отдельно: не выдавать их за утверждённые, не делать непрошеные расширения. Сбор требований закрыт, это не означает автоматически утверждение всех опциональных предложений.

| ID | Приоритет | Содержание | Статус требований |
|---|---|---|---|
| NE-R5-001 | P1; визуальная приёмка обязательна | DNS Benchmark | обязательно |
| NE-R5-002 | P1 | Управление папками и стратегиями на главной | обязательно; дополнительные UX решения отдельно |
| NE-R5-003 | P0 измерения / P1 UI | Adaptive Scoring и мониторинг глобально | глобальность и исправление обязательны; отдельные расширения предложены |
| NE-R5-004 | P1 | Сброс исследования с подтверждением | обязательно |
| NE-R5-005 | P2 | Названия шести заводских списков без Universal | обязательно |
| NE-R5-006 | P0 | Целостность создания/улучшения стратегий | обязательно; новые исследовательские механизмы предложены |
| NE-R5-007 | P0 | Adaptive Memory | полностью утверждено |
| NE-R5-008 | P1 | Adaptive Whitelist Detection V2 | полностью утверждено |

## 1. NE-R5-001 — DNS Benchmark: дизайн и функции

Три изображения в reference/dns/ — обязательные визуальные эталоны: смартфон светлый, планшет тёмный и светлый. R4 HTML содержит тот же утверждённый DNS макет. R5 HTML сохраняет его как основу. Не менять композицию по вкусу разработчика. Визуальный контракт: на широком экране две колонки около 31/69, использовать ширину, компактная левая панель настроек, правая — управление, четыре KPI, график. На узком — один столбец, раскрываемый «Настроить параметры DNS», затем кнопки, KPI, график; не терять функции. Все восемь сочетаний смартфон/планшет × портрет/альбом × светлая/тёмная; тёмный смартфон = геометрия светлого смартфона + палитра тёмного планшета. Системная тема также обязательна. Проверить реальные ширины в dp, не просто вид устройства. Header: назад, оригинальный логотип эталона (не заменять), DNS Benchmark, переключение темы, «Сравнение DNS на текущей сети», «История». Переключение темы и навигация не прерывают измерения. RU/EN; сохранение состояния.

- Пресеты «Исследовательский», «Быстрый», «Все DNS», «DoT»: выбранный выделен, применение реальных параметров и фильтров; не выдумывать точные ранее согласованные значения. Использовать имеющиеся пресеты и R4 PRESET_CONTRACT. Резолверы: IPv4/IPv6 (адрес подключения, отдельно от A/AAAA), UDP/TCP/DoT/DoH/DoQ, глобальные/конфиденциальность/региональные/фильтрация, первый адрес/только крупные, поиск провайдера. Фильтры реально действуют, выбор хранится отдельно; DoQ не имитировать, отсутствие поддержки отображать честно и сохранять открытый долг R4.
- Группа провайдера: чекбокс (все/часть/нет), имя, число выбранных адресов, раскрытие адресов с протоколами/индивидуальными чекбоксами, выбор/снятие всех; свой резолвер с валидацией endpoint, редактирование и сохранение. Не удалять существующие записи.
- Карточка «Домены и запросы»: шестерёнка локального редактора, список доменов, A/AAAA, повторы, тайм-аут, параллельность, прогрев; пересчёт объёма по выбранным конфигурациям/типам/доменам. Исследовательский профиль: IPv4, A, DoT, 18 точных доменов, пять резолверов, 20 повторов, 3000 мс, параллельность 1, прогрев 2; 1800 основных +180 прогревочных. Cloudflare 1.1.1.1/cloudflare-dns.com; Google 8.8.8.8/dns.google; NextDNS 45.90.28.0/dns.nextdns.io; Mullvad 194.242.2.2/dns.mullvad.net; Quad9 Unfiltered 9.9.9.10/dns10.quad9.net. Прогрев исключён из основной статистики. Точный список 18 доменов искать в исходниках/артефактах, не восстанавливать догадкой.
- «Запустить тест» — настоящий тест, «Стоп» — безопасная отмена/освобождение ресурсов, сохранять статус неполного исследования и валидные измерения, «Сброс» — очищает текущие результаты, не историю/профили/резолверы/домены. Состояния idle/running/stopping/completed/stopped/error, исключить повторный старт и гонки; сохранение в фоне/при повороте. Контролы выбирают будущую конфигурацию, snapshot текущей не менять молча.
- Четыре KPI: лучшая медиана, надёжность, выполнено, без ответов. Последний — число конфигураций с нулём успешных ответов из действительно тестируемых, не число отдельных ошибок. Разделить запланированные/выполненные/успешные/неуспешные/отменённые и прогрев. Пока нет данных — прочерк, не фиктивный ноль. Реальные тайминги и протокол, корректный расчёт квантилей (метод зафиксировать), надёжность с явным знаменателем.
- Точечный график «Задержка каждого запроса»: строка на конфигурацию (провайдер/IP/протокол), шкала log10 1/3/10/30/100/300/1000 мс с адаптацией к реальным значениям, сетка, точки отдельных успешных запросов на математически корректных x, вертикальный P50, треугольный P95, числовые колонки P50/P95 справа, легенда, разделители, отдельное отображение тайм-аутов/нет ответа (не фиктивная задержка). Раскрытие по доменам, сортировка по медиане/P95/надёжности. Производительная отрисовка большой выборки, сырые измерения не терять. Не усреднять медианы при агрегации.
- История с параметрами, реальными результатами, CSV и JSON экспорт с методами/ошибками/метриками. Контекстная помощь R4-009 для P50/P95, надёжности, прогрева, параллельности, тайм-аута, A/AAAA, IP-версий, протоколов, логарифмической шкалы. Не перегружать значками. Не переписывать исправное DNS ядро только из-за UI. Сохранить R4 DNS требования и открытый DoQ.
- Приёмка: все контролы, действительный сетевой транспорт, тест на реальной сети, формулы, stop/reset/history/export, обновление без потери данных, скриншоты 8 состояний + системная тема. Демонстрационные 22 мс/100%/1800 и т.п. не попадут в APK как результаты.

## 2. NE-R5-002 — Папки и стратегии на главной

Наблюдение: отдельная библиотека имеет стрелки раскрытия и меню; главная показывает только счётчики и переводит пользователя. Требование: полный функциональный паритет на главной, не обязательный переход. Единый repository/state и общие UI компоненты, никаких независимых копий. Папка: иконка, название, число, закрепление, стрелка раскрытия и ⋮. Тап по карточке/стрелке раскрывает и сворачивает содержимое inline, меню не раскрывает папку. Несколько раскрытых папок, компактные вложенные карточки. На планшете справа, соединение слева; на телефоне одна колонка. Поиск/добавление/сортировка/фильтры и все существующие операции библиотеки локально; создание, редактирование, переименование, закрепление, перемещение, описание, копирование args, удаление с подтверждением, имеющиеся операции экспорта/импорта. Диалоги/overlay вместо перехода; отдельная библиотека остаётся доступной. Состояние раскрытия, прокрутки, поиска/выбора не терять при редактировании/теме/повороте. Изменения синхронны между обоими экранами.

Одиночный тап стратегии выбирает её для использования, обновляет карточку на главной и выделение; точные args, существующий ID, сохраняется после перезапуска, папка остаётся раскрыта, позиция неизменна. VPN off — не запускается автоматически. VPN on — использовать безопасный существующий механизм переключения, отдельно отображать pending и реально active; при ошибке не выдавать новую за активную, сохранить/восстановить прежнюю конфигурацию и показать причину. Не менять правила per-app автоматически. Сохранить измерения, описания, историю, папки, ID, закрепления. Оба режима и все существующие операции проверять на одной базе. Дополнительные предложения: подсветка папки активной стратегии, независимая прокрутка правой панели и long press меню — см. список решений, не объявлять их явно утверждёнными.

## 3. NE-R5-003 — глобальная оценка, мониторинг и аналитика

Наблюдение: скрин 01:49, запись 01:47:11 показывает 3/66 успешных (4,55% запросов), доступность 5%, стабильность 5%, P50 294 мс, P95 462 мс; главная в момент другого скрина VPN off и прочерки. Пользователь уточнил: измерения собирал при включённом NetEvolve с данной стратегией и одновременно проверял Morphe; реальное воспроизведение 4K хорошее. Это не доказательство конкретного маршрута каждой пробы, но исключает предположение, что пользователь сознательно проводил замер только при выключенном VPN. Сохранённое имя S14.39 99,2% — историческая метка, не целевое число для подгонки. Причина расхождения неизвестна. Контрольный опыт: сравнить ручной/изолированный тест, активный мониторинг через фактическую стратегию и Morphe в сопоставимых условиях; журналировать контекст, ID/версию args, реальный путь, исходные пробы/ошибки и практический сценарий. Сопоставить результаты по ресурсам/методам/категориям, проверить актуальность CDN, критерии ответа и маршрутизацию, контрольный прямой маршрут (только если доказан), рабочую контрольную стратегию; не подменять сетевой тест видео. P95 на 3 успехах малоинформативен; маркировать размер выборки/уверенность.

Пользователь явно потребовал: новые алгоритмы оценки должны работать ВЕЗДЕ. Общий модуль Adaptive Scoring для главной, создания/улучшения, ручного теста, библиотеки, Adaptive Engine, аналитики, фонового мониторинга, истории, отчётов и всех других мест, использующих качество стратегии. Единые определения, валидатор и версия методики; профили измерений разные и явно маркированы; старые метки не переписывать, пересчёт только при достаточных сырых данных, исключать недостоверные данные из обучения, не уничтожая историю. Не сравнивать несопоставимые контексты. Обновить справочник/контекстную помощь.

Не отменять R4-006/R4-007: стабильность = доля ресурсов, успешно прошедших ВСЕ запланированные повторы полного валидного цикла; доступность = доля ресурсов с хотя бы одним успешным ответом; доля успешных проб отдельно; задержка P50/P95 успешных проб; отсутствие измерения, неполный цикл, инфраструктурная ошибка, отмена не превращаются в ноль. Измерять реальную доступность ресурсов, а не только HTTP статус. В зависимости от профиля оценивать сервис/категории, худшую критическую категорию; высокий средний балл не скрывает её отказ; не наказывать YouTube стратегию за нерелевантный Telegram. Сохранять YouTube Core7/Images4/Video11, не выдумывать новые категории в точном каталоге. Реальная интенсивность трафика не скорость канала; зашифрованный трафик не раскрывает буфер, качество видео, остановки, не выдавать их за измеренные. Только реально доступная телеметрия/ручные наблюдения отдельно. Per-app только при достоверной атрибуции.

Обязательный остаток R4-006: три кольца на главной, статус/время/refresh/gear/«Аналитика соединения», тап по кольцам, живое обновление валидных замеров, последний результат с временем при отключении (не текущий). Аналитика: контекст (сеть/оператор/стратегия/профиль/маршрут), периоды 1ч/6ч/24ч/7д/30д, 6 KPI стабильность, доступность, P50, P95, ошибки, длительность; график переключаемой метрики с настоящими временными метками, пробелы при отсутствии данных; категории/домены, трафик, события/ошибки, диагностика, экспорт. На планшете адаптивные две колонки, на телефоне одна, обе темы/ориентации. График с единственной точкой не изображать горизонтальной историей. Мониторинг и фон включены по рекомендованному R4 профилю, до 6 целевых ресурсов/3 повтора/5с/2 параллельных/60с foreground/300с background, подтверждение ухудшения через 15с с backoff, manual refresh; новая проверка при смене сети/стратегии после готовности; пауза при конфликте и отсутствии сети. История 7d raw/90d aggregates, сравнение последних 5 валидных циклов с сопоставимой исторической нормой. Не менять стратегию автоматически по умолчанию. Настройки редактируемые. Проверить фактическую работоспособность при активном VPN и вне его, не отображать старую оценку как текущую. Расширения R5: 1с отображение счётчиков трафика, адаптивная выборка, расширенное сравнение/оценка уверенности/уведомления/ручная оценка — см. отдельный реестр предложений; обязательная ранее согласованная часть не теряется.

## 4. NE-R5-004 — отдельный безопасный сброс

Создание и улучшение: кнопка «Сброс» во всех состояниях, когда есть что сбрасывать. Подтверждение с ясным перечислением потерь (поколения, пробы, очередь, несохранённые кандидаты, checkpoint текущего запуска) и сохранённого; отмена без изменений. Активный сброс: сначала остановить workers/сокеты и запись текущего запуска, дождаться подтверждённой остановки, атомарно сбросить; не позволять позднему callback воскресить состояние. Удалять только текущий несохранённый прогресс, не сохранённые результаты/историю/Adaptive Memory/домены/профили/исходную стратегию. Оставить настройки, вернуть в состояние нового запуска, корректно показать ноль/нет измерения. Пауза/продолжить, stop с сохранением прогресса и возможностью возобновления, reset различны. Проверить running/paused/stopped/completed/error, повторный тап, процесс kill, восстановление, отсутствие воздействия на работающий VPN. Предложение сохранить лучших перед сбросом отдельно не утверждено.

## 5. NE-R5-005 — заводские названия

Убрать Universal у всех 6 заводских списков: YouTube, Telegram, Discord, Instagram, Speedtest, Cloudflare. Из коробки на чистой установке. На обновлении миграция по стабильному ID/признаку неизменённого заводского имени, не по похожему имени; не менять пользовательски переименованные списки, пользовательские списки, точное содержимое 79 записей, связи, категории, результаты, ID, не создавать дубликаты. Везде в приложении новые имена, включая селектор, мониторинг и лабораторию. Исторический неизменяемый snapshot может сохранять старое название с пояснением; не переписывать доказательства. Отдельно DNS/белые списки не менять. Проверить чистую установку, обновление, повтор миграции.

## 6. NE-R5-006 — целостность исследовательского ядра

Скрин 02:11: улучшение, этап «Контроль», 00:00/∞, цель 90%, 1 worker, 0 стратегий/проб, нет кандидатов. Сам по себе не доказывает зависание. Скрины 02:02 показывают старые/восстановленные значения 96/4532 и кандидат 2/110; нельзя считать новым независимым испытанием. Нельзя смешивать с отдельной сводкой архива (3 кандидата/80 проб/STOPPED). Аудит всех стадий: парсер фактического синтаксиса, генератор, канонизация без семантических перестановок, совместимость и дедуп, listener готовность и фактический путь к нужному экземпляру ядра, независимость от пользовательского VPN, результаты, валидность, Scoring, эволюция/разнообразие/отбор, знания, scheduler, workers, контрольные точки, остановка, независимое подтверждение. Сначала доказать 1 worker; затем 2/4/8 только при подтверждённой изоляции и пользе, ограничить суммарную конкуренцию/ресурсный перегрев, не вводить скрытые общие лимиты. Два независимых условия остановки (time/target) и OR при обоих; оба off — непрерывный поиск до stop; цель — подтверждённая стабильность, не предварительная; отдельные технические паузы с причиной. Оригинал при улучшении неизменен и контроль; если нет превосходящего кандидата, честно сообщать; no auto apply. Восстановление checkpoint включая seed/RNG/очередь/учёт/версию, не учиться на ошибке инфраструктуры. R4 13 разделов + 8 механизмов обязательны. Сравнение старого/случайного/Adaptive поиска на равных бюджетах и условиях, отдельный ASARTA/T2, повторяемые сессии, время достижения подтверждённого качества, число проб, нагрузка, ложные победители, полезность накопленного опыта. Подробный перечень предложений R5 (preflight как UI, направленный режим, holdout и др.) отдельно; существующие R4 проверки обязательны независимо от их статуса.

Диагностика: имеющийся ZIP содержит summary.txt/journal.txt, версия R4 Debug, Android API31, Wi-Fi validated, VPN Halted, STOPPED, 3/80; 26 записей, 5 fatal с датами 07.12, совпадают со старыми дефектами. Не утверждать новые crashes или что старые исправлены. Нужен свежий воспроизводимый лог текущей сборки с versionCode/commit/core/scoring, очищенные stack traces, run ID, workers/ready/listener/route/args, причина stop, причины ошибок, решения алгоритма и запись знаний. Расширение диагностических отчётов предложено, обязательные требования R4-001 сохраняются. Отчёт не включает секреты/содержимое трафика. Не выключать StrictMode для маскировки. До достоверного контрольного теста не обучаться и не масштабировать.

## 7. NE-R5-007 — Adaptive Memory (утверждено полностью)

Отдельная защищённая подсистема накопленного опыта. Engine = исследование, Scoring = оценка, Memory = данные/опыт, не исполняемый код. Все виды: Strategy Memory, Parameter Memory, Interaction Memory, Network Memory, Evolution Memory, Failure Memory, Regression Memory, Feedback Memory, Compatibility Memory. Хранить валидный положительный и отрицательный опыт, контекст, версии, статистические исходные сведения/происхождение, отличать технический сбой от неудачной стратегии, субъективный отзыв от автоматической оценки. Защищённая долговременная память не зависит от очистки кэша, журналов, истории, всех файлов в инструментах, TTL/автоочистки, reset исследования или настроек приложения; сохраняется при обновлении алгоритмов и приложения. Можно компактировать без потери значимого опыта; нехватка места предупреждение/безопасная пауза записи, не удаление. Системное удаление/clear data Android не блокируется — экспортная копия нужна.

Инструменты → «Интеллектуальная память»: отдельная карточка, размер, количество реально определённых знаний/исследованных стратегий/сетевых контекстов, состав по категориям (определить знаменатель), статус защиты, справка, экспорт, поделиться (Android Sharesheet), импорт, история импорта/источников, отдельная опасная кнопка сброса с двойным подтверждением, предложение сделать backup. Сброс памяти не удаляет библиотеку/настройки/обычную историю, останавливает или согласованно блокирует записи исследовательского ядра, не допускает восстановление удалённого из старого checkpoint. Не выводить демо-числа. Обе темы/ориентации/устройства.

NetEvolve Knowledge Package `.nek`: переносимый только формат данных, не native library, не скрипты, не исполняемые модули. Формат/схема уточняются в реализации, версионировать manifest, core/score/catalog/schema, целостность, происхождение, идентификатор пакета/записей, параметры контекста и совместимость. Экспорт локальной резервной копии и безопасного share пакета; исключать персональные IP/SSID/токены/пароли/содержимое трафика/авторизацию, предусмотреть просмотр состава до отправки, ничего автоматически не отправлять; для локальной копии также минимизация. Перед импортом проверить тип, размер (включая распакованный), схему, контрольные суммы, отсутствие исполняемых файлов, опасных путей/архивных бомб, совместимость; непроверенное содержимое никогда не исполнять и не применять как runtime. Выбор файла Android SAF, preview размера/состава/версий/контекстов/конфликтов. Режимы: объединить default, выборочный (операторы/сервисы), восстановить, заменить с отдельным подтверждением; не удалять существующую память при ошибке. Snapshot перед объединением/заменой, если хватает места; при нехватке безопасно отменить. Atomic Import, Rollback; идемпотентность и дедуп по происхождению/идентификаторам, повторный импорт не повышает вес. Несопоставимые версии не агрегировать; старые результаты отдельно. Knowledge Validation System: внешнее знание изолировано до локального подтверждения, может предложить направление исследования, не выдавать за подтверждённое и не подменять собственную проверенную память. Cross-Network Learning только гипотезы; проверка/повышение доверия. Integrity hash не доказательство достоверности автора. Все восемь механизмов обязательны: Snapshot, Rollback, Provenance, Compression, Cross-Network Learning, Privacy Filter, Atomic Import, Inspector. Данные не отправляются без явного действия, облако/регистрация не обязательны. Тесты: общий reset/TTL/cleanup/update, сохранение собственной памяти, экспорт round-trip, импорт чужой/несовместимой/повреждённой/повторной/опасной копии, сбой питания/нехватка места, приватность, rollback, работа параллельно с исследованием, финальный reset двойное подтверждение.

## 8. NE-R5-008 — Adaptive Whitelist Detection V2 (утверждено полностью)

Сравнение 02:23–02:25 на Wi-Fi: NetEvolve 360/360, статус «Тест не завершён», A24/32=75%, B24/33=72,7%, C47/55=85,5%, 95/120=79,2%, средняя задержка349мс. white-list-test 1.1 A32/32 B33/33 C54/55, 119/120=99,2%, «Белые списки не обнаружены». Разница 24 ресурса, 20 п.п. Два приложения, приблизительно 2 мин интервал, нет парной детализации по URL/маршруту; причина разницы не установлена. При старом пороге A≥80% результат не проходит хотя C≥80%; возможное объяснение отсутствия вердикта, не доказательство текущей реализации. Счётчик завершения отделить от классификации.

Исходный эталон логики: https://github.com/Aleksey-Kon/white-list-test/blob/1.1/utils/sitePinger.ts (blob 050d34a4e67a66883957842422405401248bf8fb), https://github.com/Aleksey-Kon/white-list-test/blob/1.1/modules/site-probe/android/src/main/java/expo/modules/siteprobe/SiteProbeModule.kt (blob 5eb99c80e50e1280670ef2068218ce97b76d17d2). Прочитан в обсуждении R5: GET /favicon.ico, при сетевом исключении HEAD исходного URL, затем GET; timeout 5000ms каждой попытки, любой статус >0 и <500 = доступность, 5xx сразу неуспех, без follow redirects, отдельный нативный клиент допускает невалидные TLS, без загрузки тела/авторизации; все ресурсы параллельно в JS (фактическая конкуренция клиента ограничивается библиотекой); C недоступны >70% — hasWhitelist, все нули — noInternet. A/B не влияют на hasWhitelist. Это эвристика, не безошибочная истина. Проверить лицензию и атрибуцию перед заимствованием; предпочтительно собственная реализация принципов; не копировать непроверенную лицензию.

Новая логика: минимально достаточная диагностика. Сеть и фактический прямой маршрут, VPN предупреждение (не отключать самостоятельно), Wi-Fi и mobile полноценны, отдельно хранить историю. Первичная лёгкая проверка 120 точных ресурсов A32/B33/C55, пользовательские отдельно и не входят в классификацию. HTTP reachability отдельно от доступности содержимого/подтверждённой подлинности: 403/404 могут свидетельствовать об ответе сервера, 5xx тоже факт ответа но не рабочий ресурс, не считать страницу блокировки/каптивный портал успехом; редирект остановить на первом ответе и записать причину/контракт; альтернативные методы при подходящих ошибках, разумный адаптивный timeout и ограничение параллелизма, повтор спорных ресурсов. Не отключать TLS trust глобально; диагностировать ошибку сертификата отдельно, недостоверный ответ не приравнивать к настоящему сайту. Проверка DNS/TCP/TLS/HTTP глубже только при неоднозначности. Сверить точные URL и протоколы двух приложений, сравнить ошибки по каждому ресурсу на одинаковой сети и маршруте, искать ложные отказы. Не исключать недоступный ресурс молча, не менять знаменатель. Контроль инфраструктурной независимости ASN/CDN и актуальности; неизвестное не имитировать.

C — основной диагностический критерий, A/B дополнительные контроли. Предлагаемые и принятые стартовые (не откалиброванные) пороги: C≥80% при валидных независимых ответах — «Белые списки не обнаружены», даже если A ниже 80%; наличие признаков A≥85%, B≤40%, C≤20% — только предварительный кандидат на «Белые списки обнаружены», независимое подтверждение обязательно. Иначе углубление и проверка причин. Два обязательных полных раунда R4 для любого исхода заменены адаптивной схемой: однозначное отсутствие признаков может завершиться после достаточной валидной первичной проверки, наличие — независимый повтор; дополнительная проверка не бесконечна и доступна отмена. Если валидность не установлена, техническое прерывание с причиной и прогрессом, не третий классификационный класс и не ложный ответ. Если все пробы завершены, не писать «замеры неполны» без доказательства; отдельно статус «измерения завершены, классификация прервана/не подтверждена» и причина. Сценарий 24/24/47 при доказанной пригодности должен давать отрицательный вердикт по новой эвристке; не калибровать только на нём. Массовое ухудшение DNS/отсутствие сети/portal/общий CDN/VPN/смена сети/отмена — не доказательство whitelist. Пороги проверить на контролируемых сценариях и реальных сетях, не утверждать факт ограничений по одному числу.

UI по R4 и принятому R5 концепту: круглая кнопка, 2 итоговых карточки green/red, отдельные progress/technical/warning, сеть/VPN/120/режим, три группы со счётчиками и процентами, уверенность качественная (не выдуманный процент), обоснование, детали/стадии/причины, история, повтор, редактирование ресурсов; 25 неответивших в показанном примере не скрывать. Сохранить среднюю задержку/сводку если измерена. Фоновый контроль default off, интервал 15/30/60/свой, сокращённая выборка и полный подтверждающий тест при изменении, уведомление только после подтверждения, пауза при VPN/конфликте, локальное хранение. Обе темы/устройства/ориентации, контекстная помощь. Тестировать отдельно Wi-Fi и Т2, реальный маршрут; отсутствие доступа к сети с подтверждённым whitelist — BLOCKED, симуляция не доказательство полевого успеха.

## 9. Приёмка и отчёт

Матрица R5 плюс все 77 критериев R4 (переопределения указаны в R5 и файле SUPERSESSION). Никаких PASS без доказательства. Статусы TODO/IN_PROGRESS/PASS/BLOCKED/FAIL, причина и ссылка на артефакт. Сохранить все исходные ID, не закрывать невыполненные старые требования. Зафиксировать actual branch/HEAD, build/versionCode/signature/ABI, SHA256 APK, unit/integration/device test results, скриншоты, регрессии, данные и migration. Проверить безопасное обновление и возможность восстановления, никаких уничтожающих операций на устройстве без подтверждения. Проверить физический HUAWEI MatePad Air LTE и сети ASARTA/T2 отдельно; недоступное помечать BLOCKED. История прогресса `docs/R5_PROGRESS.md`, `docs/R5_RESUME.md`. Не обещать будущую работу; при лимите оставить точную точку продолжения, не повторять доказанные тесты без причины. Финальный отчёт RU, список изменений, дефекты и ограничения, версия и hash, матрица.


## H. Статус предложений и переопределения

# Статус решений и переопределения

В R5 пользователь явно принял всю NE-R5-007 и NE-R5-008. Для R5-001/002/003/004/005/006 обязательны прямые требования пользователя и ранее утверждённые механизмы R4. Пользовательское «Закончил» закрывает сбор правок, не является отдельным утверждением каждой идеи ассистента. Ниже сохранены все неявно согласованные предложения для рассмотрения, без самовольного расширения задания.

## Неутверждённые отдельно предложения

- R5-002: подсветка папки активной стратегии, независимая прокрутка правой панели планшета, long press для меню. Основное требование — inline полный паритет и одиночный тап для применения — обязательно.
- R5-003: комплексная концепция Adaptive Scoring была предложена; последующее требование пользователя явно делает единый алгоритм глобальным. Сохранять общую архитектуру, валидность и контрольный эксперимент как инженерный способ исполнить требование; дополнительные UI/UX и параметры отдельно: живые входящий/исходящий трафик и мини-график на главной (обновление 1с), адаптивная выборка проблемных/важных ресурсов, детализированная оценка уверенности, история переключений, уведомления о подтверждённом ухудшении, отдельная ручная оценка практического использования, расширенное сравнение стратегий. Часть механизмов уже обязательна R4 (пассивные агрегаты при доступности, категории, историческая норма, подтверждение ухудшения, feedback отдельно, графики/диагностика, пер-приложение только при атрибуции). Не превращать предлагаемую 1с частоту отображения в частоту активных проб; не превращать пользовательские отзывы в автоматические оценки. Главная/аналитика концепты в HTML помечены как предлагаемая детализация, обязательный R4 контракт остаётся.
- R5-004: перед сбросом предложить сохранить лучших кандидатов. Отдельно не утверждено; основной reset с подтверждением обязателен.
- R5-006: Adaptive Preflight как отдельный экран готовности (сама проверка тракта уже обязательна), целевой режим оптимизации категории и комплексный режим, защита работающих категорий (Regression Guard; ранее требование не скрывать критические ухудшения), адаптивная глубина проверки близких кандидатов (Dynamic Test Allocation), независимые выборки обучения/проверки/финала (пример 60/20/20 не фиксированный, для малых каталогов ротация/стратификация, не терять критические категории; независимый финал уже R4), Failure Signature Learning (не делать вывод о причине только по стадии), Adaptive Mutation (учёт исторической эффективности уже R4), Reproducible Research (seed/состояние уже R4; точная воспроизводимость сети невозможна), Research Watchdog и Recovery Engine, Research Replay на валидных сохранённых измерениях (offline replay не доказывает текущую сеть), внутренний режим сравнительной проверки алгоритмов (равнобюджетная оценка уже R4), расширенный экран прогресса с графиком, реальными worker tasks, решениями/кандидатами и reset (базовый экран и большинство элементов уже R4/004). Предложение расширить диагностику: версия сборки/core/scoring, очищенные stack traces, worker состояния/причины stop, SOCKS controls/route, ошибки/решения/накопление опыта. Не запускать бесконечные retries/watchdog без явного статуса; никаких скрытых общих бюджетов. Эти идеи сохраняются для последующего утверждения; Codex не должен блокировать реализацию обязательных функций из-за них.

## Что явно заменено или уточнено

- R4-008: правило двух полных раундов для любого вывода заменено R5-008 на адаптивную проверку; наличие требует независимого подтверждения; отсутствие — C≥80% при пригодности/независимости, A/B дополнительные; пороги предварительные. Старый запрет Wi-Fi уже отменён R4-008. Не возвращать третий классификационный класс. Обязательные технические состояния отдельно.
- R4-003 и прежние названия Universal: R5-005 переименовывает только заводские имена, не ID/состав, 6 списков, суммарно 79 записей. Старые снапшоты доказательств не менять.
- R4 Data Manager: R5-007 повышает защиту накопленного опыта до отдельного обязательного хранилища, исключённого из обычной очистки и TTL/reset настроек. Сброс исследования R5-004 не трогает Adaptive Memory.
- R4-006/007: R5-003 единый глобальный Scoring, формулы не отменены; отделять профиль/версию/контекст. R5-006 аудит и доказательство, не объявлять R4 выполненным.
- R4 визуал: R5-001 точные DNS скриншоты и обе темы смартфона; R5-002 главная inline; R5-004 reset; R5-005 имена; R5-007 Memory; R5-008 V2. Прочие экраны наследуются R4/R3. Непринятые визуальные дополнения явно помечены. HTML — визуальный контракт, не APK, не proof функциональности.


## I. Технический реестр R5

# Технический реестр R5

Все TD-01–11 из R4 сохраняются до проверки актуальной сборки. R4 реестр внутри неизменённого архива history. Статус по R5: открыто/не подтверждено исправление, не утверждение о повторном воспроизведении.

| ID | Приоритет | Наблюдение / дефект | Доказательство и проверка |
|---|---|---|---|
| TD-R5-01 | P0 | Расхождение мониторинга с Morphe | 01:47:11 3/66, 5%/5%, 294/462 мс; пользователь тестировал с включённым NetEvolve S14.39. Точный маршрут/причина неизвестны. Контрольный опыт R5-003. |
| TD-R5-02 | P0 | Автономный тракт и целостность не приняты | Исторические 96/4532, 168/8316, No probes reached the isolated SOCKS listener. 02:11 00:00 не доказывает зависание. Сводка R4 3/80 STOPPED — отдельное наблюдение. Проверка 1 worker и полный pipeline. |
| TD-R5-03 | P1 | Неполная аналитика, отсутствует контекст | Скрин 01:49, одна линия и настройки; главная прочерки при VPN off сами по себе корректны, но живой мониторинг не доказан. R4-006/R5-003. |
| TD-R5-04 | P1 | Нет полноценного inline управления | 01:41 главная — только количество, отдельная библиотека стрелки/меню. R5-002. |
| TD-R5-05 | P1 | Нет сброса текущего исследования | 02:02 кнопки Pause/Stop/Continue без Reset. R5-004. |
| TD-R5-06 | P1 | Белые списки: нет вывода и 24 ресурса расхождения | 360/360, A24 B24 C47 vs 32/33/54 оригинала. Отдельно исправить измерение и классификацию. R5-008. |
| TD-R5-07 | P1 | Диагностический отчёт недостаточно подробен | 626-байт ZIP, 26 записей, нет полноценных стеков/маршрутов. 5 старых исключений совпадают по времени с R3, не доказательство новых вылетов. R4-001 и предложение R5-006. |
| TD-R5-08 | P1 | DNS визуальный/функциональный контракт не принят | Требование R5-001, 3 эталона; конкретная текущая реализация DNS в R4 не проверена. |
| TD-R5-09 | P0 | Защита и переносимость интеллектуальной памяти не подтверждены | Новое обязательство R5-007, не доказательство потери данных. Проверить cleanup/update/reset/import/rollback. |
| TD-R5-10 | P2 | Некорректное универсальное сообщение импорта библиотеки | Скрин 00:51 сообщает лимит 2 МБ для staging 6919 байт. Несовместимая структура вероятна, не доказана. Пользовательский экспорт version 1, рабочая структура нового файла, 8 стратегий в папках на последующих скринах. Не самостоятельная R5 правка; проверить регрессию и точность ошибок при реализации R5-002. |

Не подменять отсутствие исходного кода догадкой. Проверить actual APK/HEAD, свежий logcat, воспроизводимые шаги, route IDs, core/version, сырые данные. Все дефекты остаются открыты до доказательства, отдельно от статуса согласования требований.


## J. Сохранённые стратегии

# NetEvolve — каталог сохранённых стратегий

Дата среза: 08.12.2026. Источник: `bbd_20261208_0043.json`, приложение `io.github.romanvht.byedpi`, версия 1.8.2. 7 уникальных команд, 3 ASARTA, 4 Т2; 2 закреплены.

Это каталог фактически сохранённых записей, а не новый тест. Проценты перенесены из имён и не являются заново измеренной стабильностью. Сырые результаты T57–T63 в JSON отсутствуют. Предлагаемые папки и нормализованные имена — организационные рекомендации. Исходные имена и команды сохранены, включая пробелы в исходном имени (JSON-строка ниже); неизвестные T не присвоены.

## Папки

- 01 — ASARTA · Основная: S14.39
- 02 — ASARTA · Резерв: S14.2, S14.44
- 03 — Т2 · Основная: S56.4
- 04 — Т2 · Резерв: S63.2, S56.3
- 05 — Т2 · Экспериментальные: S63.1

## Карточки для переноса в NetEvolve

### S14.39

Папка: **01 — ASARTA · Основная**

Предлагаемое имя: `ASARTA___99,2%___S14.39 (T63)`

Исходное имя (JSON): `"🔥 ASARTA___99,2%___S14.39 (T63) нужно доработать превью "`

Закреплена: да. Оценка из имени: 99,2%. Тест: T63.

Команда:

```text
-d1 -s6+s -s15+s -s20+s -s30+s
```

Описание для поля приложения:

Основная стратегия для YouTube/Morphe в сети ASARTA. Disorder в позиции 1 и четыре разбиения относительно начала SNI (6, 15, 20, 30). Без явного UDP Fake. Ранее на этой же команде (P8) зафиксированы прогоны 4K60 без обнаруженных остановок D15 и D17. Известная проблема — миниатюры YouTube; не считать её решённой. Закреплена пользователем. Контрольная конфигурация для дальнейших улучшений.

### S14.2

Папка: **02 — ASARTA · Резерв**

Предлагаемое имя: `ASARTA___≈68%___S14.2`

Исходное имя (JSON): `"S14.2 (ASARTA | ≈68%)"`

Закреплена: нет. Оценка из имени: ≈68%. Тест: Не указан.

Команда:

```text
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s
```

Описание для поля приложения:

Расширенная стратегия семейства S14: Disorder в позиции 1 и восемь разбиений относительно SNI (1, 3, 6, 9, 12, 15, 20, 30). Без явного UDP Fake. Более длинная конфигурация, чем S14.39; резерв при изменениях сети. Преимущество над S14.39, скорость и работа миниатюр не подтверждены.

### S14.44

Папка: **02 — ASARTA · Резерв**

Предлагаемое имя: `ASARTA___65,4%___S14.44`

Исходное имя (JSON): `"S14.44 (ASARTA | 65,4%)"`

Закреплена: нет. Оценка из имени: 65,4%. Тест: Не указан.

Команда:

```text
-d1 -s6+s -s15+s -s20+s -s30+s -a1
```

Описание для поля приложения:

Вариант S14.39 с добавлением одного UDP Fake (-a1). TCP-аргументы совпадают с основной стратегией. Сохранённая оценка ниже, поэтому не заменять основную автоматически. Исторический вариант P9 с такой командой проходил короткий видеотест без обнаруженных остановок, но команда тогда предполагалась по протоколу. Не доказано, что UDP Fake улучшает или ухудшает качество сам по себе.

### S56.4

Папка: **03 — Т2 · Основная**

Предлагаемое имя: `Т2___74,2%___S56.4 (T59)`

Исходное имя (JSON): `"🔥 Т2___74,2%___S56.4 (T59)"`

Закреплена: да. Оценка из имени: 74,2%. Тест: T59.

Команда:

```text
-o1+s -d4+s
```

Описание для поля приложения:

Закреплённая пользователем компактная стратегия Т2. OOB в позиции 1 относительно SNI и Disorder в позиции 4 относительно SNI. Без явного UDP Fake. Рекомендуемая основная по факту закрепления, а не по максимальному проценту. Нет подтверждения одинаковой эффективности во всех приложениях или устойчивого 4K.

### S63.2

Папка: **04 — Т2 · Резерв**

Предлагаемое имя: `Т2___78,8%___S63.2 (T58)`

Исходное имя (JSON): `"Т2___78,8%___S63.2 (T58) "`

Закреплена: нет. Оценка из имени: 78,8%. Тест: T58.

Команда:

```text
-Ku -a3 -An -H:"youtube.com youtu.be ggpht.com ytimg.com l.google.com play.google.com googleusercontent.com googleapis.com googlevideo.com www.youtube.com" -o1 -s1 -r1+s -r-5+se
```

Описание для поля приложения:

Двухгрупповая стратегия. Первая группа ограничена UDP и задаёт три UDP Fake; -An вводит группу для случая пропуска предыдущей. Во второй группе ограничение по списку из 10 доменов/суффиксов YouTube/Google и комбинация OOB, Split и двух разбиений TLS record. Наибольшая указанная оценка среди сохранённых Т2, однако реальное преимущество над закреплённой S56.4 не доказано. Доменный список не означает универсальную работу вне YouTube/Google.

### S56.3

Папка: **04 — Т2 · Резерв**

Предлагаемое имя: `Т2___72,7%___S56.3 (T62)`

Исходное имя (JSON): `"Т2___72,7%___S56.3 (T62)"`

Закреплена: нет. Оценка из имени: 72,7%. Тест: T62.

Команда:

```text
-o1+s -d4+s -a1
```

Описание для поля приложения:

Та же базовая пара OOB и Disorder, что в S56.4, с одним UDP Fake (-a1). Сохранённый показатель на 1,5 процентного пункта ниже, но условия T59 и T62 не восстановлены, поэтому причинный эффект -a1 неизвестен. Резервный вариант для отдельной проверки UDP и реального видео.

### S63.1

Папка: **05 — Т2 · Экспериментальные**

Предлагаемое имя: `Т2___N/A___S63.1 (T57)`

Исходное имя (JSON): `"T57 | S63.1 (T2 | N/A)"`

Закреплена: нет. Оценка из имени: N/A. Тест: T57.

Команда:

```text
-Ku -a5 -An -H:"youtube.com youtu.be ggpht.com ytimg.com l.google.com play.google.com googleusercontent.com googleapis.com googlevideo.com www.youtube.com" -o1 -s1 -r1+s -r-5+se
```

Описание для поля приложения:

Та же двухгрупповая структура и тот же список доменов, что у S63.2; отличается только числом UDP Fake: пять вместо трёх. Результат в сохранённом названии отсутствует. Не считать рабочим финалистом без данных; сохранить как экспериментальный вариант для истории.

## Технические примечания

По документации upstream ByeDPI (https://github.com/hufrea/byedpi): `-d` — Disorder, `-s` — Split, `-o` — OOB, `-r` — TLS record split, `+s` — позиция относительно SNI, `+se` — относительно конца SNI, `-a` — число UDP Fake, `-Ku` — фильтр UDP, `-An` — новая группа при пропуске предыдущей, `-H` — ограничение по доменам. `-r-5+se` — позиция за 5 байт до конца SNI. Применимость конкретной версии ядра Android не проверена здесь; команды переносить без изменения.

Исторические прогоны ASARTA: D15 P8 ~60,7 с видео, 0 обнаруженных остановок, 0 drops; D17 P8 ~127 с видео, 0 обнаруженных остановок, 0 drops, команда и сеть предполагались по протоколу. Источник: ByeByeDPI_Transfer_2026-12-06.md, отчёты D15/D16/D17. Эти старые результаты не заменяют поздние тесты и не доказывают работу миниатюр. Не смешивать оценки сетей, не считать неизвестные проценты нулевыми. Универсальные стратегии для обеих сетей не подтверждены.


### Сырой экспорт ByeByeDPI (7 стратегий)

```json
{"app":"io.github.romanvht.byedpi","history":[{"name":"Т2___72,7%___S56.3 (T62)","pinned":false,"text":"-o1+s -d4+s -a1"},{"name":"🔥 Т2___74,2%___S56.4 (T59)","pinned":true,"text":"-o1+s -d4+s"},{"name":"Т2___78,8%___S63.2 (T58) ","pinned":false,"text":"-Ku -a3 -An -H:\"youtube.com youtu.be ggpht.com ytimg.com l.google.com play.google.com googleusercontent.com googleapis.com googlevideo.com www.youtube.com\" -o1 -s1 -r1+s -r-5+se"},{"name":"T57 | S63.1 (T2 | N/A)","pinned":false,"text":"-Ku -a5 -An -H:\"youtube.com youtu.be ggpht.com ytimg.com l.google.com play.google.com googleusercontent.com googleapis.com googlevideo.com www.youtube.com\" -o1 -s1 -r1+s -r-5+se"},{"name":"🔥 ASARTA___99,2%___S14.39 (T63) нужно доработать превью ","pinned":true,"text":"-d1 -s6+s -s15+s -s20+s -s30+s"},{"name":"S14.2 (ASARTA | ≈68%)","pinned":false,"text":"-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s"},{"name":"S14.44 (ASARTA | 65,4%)","pinned":false,"text":"-d1 -s6+s -s15+s -s20+s -s30+s -a1"}],"version":"1.8.2"}
```

### Исходный экспорт NetEvolve version 1 (до импорта)

```json
{"folders":[{"id":"598f654b-9288-44f1-b5f9-aa2448198ebf","name":"Wi-Fi","pinned":false},{"id":"16b9d12c-7656-404d-bfc5-fd7246156d96","name":"T2","pinned":false}],"strategies":[{"createdAtMillis":1796679450227,"folderId":"598f654b-9288-44f1-b5f9-aa2448198ebf","id":"708cbe8a-94fc-475f-8864-1024bf482afd","modifiedAtMillis":1796679450227,"name":"S14.44 (ASARTA | 65,4%)","pinned":false,"saved":true,"selectionCount":0,"text":"-d1 -s6+s -s15+s -s20+s -s30+s -a1"},{"createdAtMillis":1796679420514,"folderId":"598f654b-9288-44f1-b5f9-aa2448198ebf","id":"06859ea4-5557-4d97-a041-314c35778b0f","modifiedAtMillis":1796679420514,"name":"S14.2 (ASARTA | ≈68%)","pinned":false,"saved":true,"selectionCount":0,"text":"-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s"},{"createdAtMillis":1796667515633,"id":"c973ca05-737e-4eac-a1e2-2517f44da619","modifiedAtMillis":1796667515633,"name":"тест 1","pinned":false,"saved":true,"selectionCount":0,"text":"-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1"},{"createdAtMillis":1796661672457,"description":"Грузит 4к видео, превью не работают","folderId":"598f654b-9288-44f1-b5f9-aa2448198ebf","id":"919b6e55-6dbc-442c-b8ad-01ed7f65ec06","modifiedAtMillis":1796661672457,"name":"🔥 ASARTA___99,2%___S14.39 (T63)","pinned":true,"saved":true,"selectionCount":0,"text":"-d1 -s6+s -s15+s -s20+s -s30+s"}],"version":1}
```

## Архивный полный текст базы R4 v1.1.0 (неизменённый; читать с приоритетом G–I)

# NetEvolve — единая база знаний проекта

**Файл:** `NetEvolve_Project_Knowledge.md`  
**Версия базы:** 1.1.0  
**Дата среза:** 07.12.2026  
**Язык:** русский  
**Текущий раунд:** R4 — сбор требований закрыт; реализация и приёмка впереди  
**Текущая тестируемая сборка:** APK 1824 (`1.8.2-netevolve-r3`)  
**Последняя утверждённая пользовательская правка:** NE-R4-009  
**Следующий шаг:** передача финального пакета R4 в Codex; новые самостоятельные правки после фиксации — следующий согласованный раунд/дополнение, без самовольной смены объёма.  
**Назначение:** единый актуальный текстовый источник для проекта ChatGPT, продолжения обсуждений, подготовки ТЗ и проверки решений Codex. Итоговое ТЗ R4 подготовлено отдельно; база включает нормативное дополнение F и полный исторический срез A–E.

## 0.1. Обязательная инструкция при работе с базой

В начале новой задачи, относящейся к NetEvolve, сверять её с актуальной версией этого файла в источниках проекта. Для узкого вопроса читать соответствующие разделы и связанные требования; для архитектурных изменений, глобальной приёмки или нового раунда сверять весь затрагиваемый набор требований и открытых дефектов. Не считать, что весь документ автоматически находится в контексте модели. Если источник недоступен, сообщить об этом; не реконструировать отсутствующие решения по догадке.

Два равноправных главных приоритета P0: **полноценная фактическая работа NetEvolve Adaptive Engine** и **максимально точное соответствие интерфейса утверждённому HTML-эталону R3 с дополнениями R4**. Сохранять существующий проект, данные пользователя, совместимость обновлений, рабочие функции и все незакрытые обязательства предыдущих раундов. Не подменять полноценную реализацию присутствием классов, карточек, демонстрационных цифр или красивых отчётов. Не повторять выполненные исследования без конкретного основания.

## 0.2. Приоритет источников и интерпретация

1. Последнее явно утверждённое пользователем изменение имеет приоритет только в затронутой области. Более поздние наблюдения и идеи без утверждения не отменяют действующие требования.
2. Раздел F — актуальное дополнение 07.12.2026 после закрытия сбора требований. Раздел A — полный исторический нормативный срез до R4-008/009, его неизменённые положения обязательны. F имеет приоритет над противоречащими старыми фрагментами A/D. Не считай архивные указания «R4 открыт / следующая 008» текущим статусом.
3. Оригинальный `NetEvolve_UI_Reference_R3.html` — обязательный визуальный эталон неизменённых областей. Раздел D содержит читаемую текстовую копию структуры, CSS и всех экранов, но не заменяет оригинал при визуальной приёмке. Дополненный `NetEvolve_UI_Reference_R4.html` воспроизводит утверждённые изменения; исходный R3 остаётся эталоном неизменённых областей. R4 HTML — реконструкция, не новая проверенная сборка. Утверждённые R4 изменения имеют приоритет в соответствующих областях; старые надписи и демо-значения в R3 не являются действующими требованиями.
4. Раздел B сохраняет первоначальную концепцию Adaptive Engine и её макеты. Все 13 разделов и восемь дополнительных механизмов впоследствии утверждены согласно разделу A. Заключительная фраза первоначального материала о предварительном статусе концепции устарела. Числовые иллюстрации и начальные пропорции не превращать в жёсткие лимиты. Старые ссылки на источники внутри цитируемого текста не гарантированно разрешаются в новом чате.
5. Раздел C — исторические исследования ByeByeDPI на 05.12.2026, включая исходные матрицы, команды и протоколы. Не выполнять старые указания «ближайшая задача» автоматически; они сохранены как исторические сведения, а не текущий план разработки NetEvolve. Исторический список ASARTA не заменяет шесть актуальных заводских Universal. Не смешивать результаты ASARTA и T2, тесты с разными наборами ресурсов, HTTP-пробы и реальную работу видео.
6. Раздел E описывает происхождение и ограничения доступных исходников. При недостающих материалах не объявлять их проверенными; сохранять существующие требования открытыми.

Различать: **утверждённое требование** (что должно быть), **наблюдение/доказательство** (что фактически зафиксировано и где), **гипотеза** (непроверенная причина/механизм), **инженерная рекомендация** (предлагаемые параметры и подход), **статус реализации** (факт выполнения и результат приёмки). Не выдавать демонстрационные числа, историческое имя стратегии, статический анализ или оценку на другом операторе за новый результат тестирования.

## 0.3. Навигация: где искать сведения

| Тема | Раздел | Поисковые ключи |
|---|---|---|
| Цели, устройство, сборка, стратегия-контроль | A.1–2 | APK 1824, ASARTA, T2, HUAWEI, S14.39 |
| UI, дизайн-система, Smart Laboratory | A.3, A.4 R4-004/005; D | HTML 1:1, темы, SCREEN_MATRIX, выбор приложения |
| Все согласованные R4-правки | A.4–5 + F | NE-R4-001–009 |
| Белые списки (актуально), справочник, контекстная помощь | F | NE-R4-008/009, Wi-Fi, два вердикта, Knowledge System |
| Adaptive Engine и условия остановки | A.5; B | Workers, Pareto, база знаний, достоверность, контроль, эволюция |
| Технические дефекты | A.6 | SOCKS, NetworkOnMainThreadException, IllegalFormatConversionException, парсер, per-app |
| Незакрытые требования R1–R3 | A.7 | ручной тест, DNS Benchmark, DoQ, белые списки, мониторинг, Data Manager, тема |
| Что проверено / неизвестно / отвергнуто | A.8 | доказательства, ограничения, неподтверждённое |
| Подготовка пакета Codex и приёмка | A.9–10 | «Закончил», PASS, BLOCKED, progress, resume |
| Исследовательские данные и практический протокол | C.2–10 | V0, V1, V2, V2.1, P1–P7, матрицы CSV |
| Полный набор экранов R3 | D.1–4 | CSS, screen key, заголовок экрана, навигация |
| Доступность файлов, хеши, проверка источников | E | APK, ZIP, HTML, лог, оригиналы |
| Обновление актуальной базы | 0.4–0.5 | версия, журнал изменений, новые правки |

Нумерация A.1 и т. п. означает раздел 1 внутри части A; исходная нумерация в приложениях сохранена.

## 0.4. Порядок обновления базы (рабочий регламент)

По запросу владельца проекта при новых глобальных изменениях подготовить обновлённую версию **того же файла с постоянным именем**. Добавление/замена источника проекта выполняется владельцем либо через доступное и явно разрешённое действие; не сообщать о загрузке в источники до подтверждения. Не плодить параллельные актуальные сводки. Старые версии сохранять отдельно как архив при необходимости, но не использовать их как конкурирующую действующую базу.

При обновлении:

- Проверить последнюю актуальную версию, новые явные решения пользователя и фактические доказательства. Сохранить неизменённые требования, точные команды, параметры, историю измерений и незакрытые пункты.
- После закрытия сбора требований R4 не добавлять новый объём без явной фиксации пользователем. Девять ID R4 сохранять; уточнения относятся к существующему ID. Уточнения существующей правки записывать под её ID. Технические дефекты вести отдельно; не увеличивать ими счётчик пользовательских правок.
- В реестре каждой правки сохранять ID, дату/источник, приоритет, описание проблемы, утверждённое решение, статус, критерии приёмки и доказательства, если они есть. Предложенные решения до утверждения держать отдельно; не переводить их в утверждённые самостоятельно.
- Если требование изменено, обновить действующий нормативный раздел, явно указать, что заменено и почему, и сохранить запись в журнале изменений. Не удалять необоснованно старые незакрытые обязательства. Не менять исходные матрицы и замеры задним числом.
- При новой сборке записать версию, versionCode, SHA-256, branch/HEAD, если доступны, результаты реальных тестов, регрессии и оставшиеся блокеры. Непроверенные поля оставить неизвестными. Не присваивать PASS без доказательства.
- После обновления сверить взаимосвязанные разделы, нумерацию, обе цели P0, визуальный эталон, старые обязательства, ограничения платформы и текущий следующий шаг. Повысить версию базы, обновить дату среза и журнал изменений. Не считать сам факт изменения документа изменением приложения.

Пользователь сообщил «Закончил». Итоговый пакет R4 подготовлен по доступным материалам: ТЗ, промпт, оригинальный HTML R3, дополненный R4, матрицы, контракт пресетов, реестр, инвентарь, progress/resume. Недоступные оригиналы не подменены. Текстовая база не заменяет бинарные материалы. После реализации и пользовательских проверок обновить версию этой базы; не объявлять R4 принятым до доказательств.

## 0.5. Журнал версий базы

| Версия | Дата | Изменение | Влияние на требования |
|---|---|---|---|
| 1.0.0 | 07.12.2026 | Первичное объединение основного документа, исходной концепции Adaptive Engine, исследовательского архива и читаемого HTML-эталона; добавлены индекс, правила обновления и инвентаризация | Новых пользовательских правок нет; R4 открыт, следующая NE-R4-008 |

| 1.1.0 | 07.12.2026 | NE-R4-008 и NE-R4-009 утверждены, сбор правок закрыт; подготовлен пакет Codex и HTML R4 | Wi-Fi и бинарный классификатор; справочник и контекстная помощь; реализация не подтверждена |

---

# Часть F. Актуальный нормативный срез после сообщения «Закончил»

**Приоритет над историческими противоречиями A–E.** Дата 07.12.2026. Все девять пользовательских правок утверждены. Сбор требований завершён; следующий этап — реализация R4 в существующем репозитории через Codex, затем приёмка. APK 1824 остаётся последней известной тестируемой сборкой. Новых тестов Android нет. Два главных P0 неизменны.

| ID | Приоритет | Содержание | Требования | Реализация R4 |
|---|---|---|---|---|
| NE-R4-001 | P2 | Диагностические отчёты | Утверждено | Не подтверждена |
| NE-R4-002 | P2 | Менеджер профилей | Утверждено | Не подтверждена |
| NE-R4-003 | P1 | Шесть Universal | Утверждено | Не подтверждена |
| NE-R4-004 | P0 | Визуальная приёмка | Утверждено | Не подтверждена |
| NE-R4-005 | P1 | Выбор приложения | Утверждено | Не подтверждена |
| NE-R4-006 | P1 | Мониторинг и аналитика | Утверждено | Не подтверждена |
| NE-R4-007 | P0 | NetEvolve Adaptive Engine | Утверждено | Не подтверждена |
| NE-R4-008 | P1 | Adaptive Whitelist Detection | Утверждено | Не подтверждена |
| NE-R4-009 | P2 | Справочник и контекстная помощь | Утверждено | Не подтверждена |

# R4-008 и R4-009 — обязательное дополнение к нормативному срезу

Дата утверждения: 07.12.2026, текущий диалог. Обе правки приняты целиком, включая предложенные дополнения; реализация и приёмка впереди. Применяется поверх разделов A–B базы 1.0.0 и неизменённых требований R1–R3. Ниже не предполагается, что какие-либо функции уже работают в APK 1824.

## NE-R4-008 · P1 · Модернизация белых списков

### 1. Утверждённое изменение области применения
- Полноценная диагностика фактического Wi-Fi/домашнего интернета и мобильной сети. Автоопределение типа подключения, провайдера при достоверной идентификации; ручная коррекция с маркировкой источника. Разделять профили и историю ASARTA Wi-Fi / T2 mobile и иных сетей. Wi-Fi — не доказательство состояния мобильной сети, но теперь самостоятельный объект классификации.
- Предупреждать об активном VPN/прокси и предлагать отключить для достоверной диагностики. Не отключать автоматически. Без прямого подтверждённого маршрута — не классифицировать проверяемого провайдера; при необходимости отдельная проверка доступности без итогового вердикта. Проверять фактический транспорт, включая изменение сети во время цикла, а не только значок Wi-Fi; старый контекст не переносить в новый.
- Только два вердикта успешно завершённого классификационного теста: «Белые списки не обнаружены» (зелёный) и «Белые списки обнаружены» (красный). Подписи объясняют наличие/отсутствие характерных признаков в проверенной выборке, не гарантируют отсутствие любой фильтрации и не доказывают намерение оператора. Старый третий вердикт «Недостаточно данных» удаляется из текущей классификации. Янтарный допустим для предупреждений, процесса уточнения, технического прерывания; не третий классификационный результат.
- Если данных недостаточно для обоснованного выбора, автоматически углублять исследование. Если обоснованный вывод невозможен (нет сети, все нули без рабочих контролей, VPN/неподтверждённый тракт, технический сбой, смена маршрута, отмена, неисчерпанные противоречия), завершить попытку как технически не завершённую с причиной и возможностью повторить. Не подделывать бинарный результат, не бесконечно повторять до желаемого ответа. Это не третий вердикт. Неполные результаты сохранять отдельно от классификаций. Для ранее сохранённой истории сохранить исходное состояние «Недостаточно данных» как архивное техническое состояние, не задним числом конвертировать в один из двух вердиктов.

### 2. Adaptive Whitelist Detection
- Два независимых полных раунда по 120 ресурсам в одном фактическом маршруте. Проверка пригодности тракта и контролей до, между и после раундов. При согласованных достоверных выводах — финальная карточка. При неоднозначности — дополнительные серии по спорным ресурсам/группам, повтор контролей, проверка стадий ошибки; при необходимости ещё один полный независимый раунд. Хранить как исходные, так и уточняющие замеры, не подменять первоначальные результаты.
- Сохранить исходные группы: A — контрольная группа РФ, 32; B — другие ресурсы РФ, 33; C — нейтральные иностранные, 55; итого 120. Пользовательская группа отдельно и вне классификатора. Точные файлы из R3 не заменять похожими доменами. Два обычных полных раунда = 240 проверок ресурсов (не число всех сетевых операций); DNS/TCP/TLS/HTTP и дополнительные повторы считаются раздельно.
- Исходные калибруемые пороги R3: отсутствие признаков A≥80%, B≥70%, C≥80%; признаки A≥85%, B≤40%, C≤20%. Не принимать как доказанную модель. Валидность, контракты ответа, достаточность выборки, согласованность, инфраструктурное разнообразие обязательны сверх порогов. Калибровать на контролируемых симуляциях и реальных сетях отдельно Wi-Fi/mobile. Не автоматически подгонять границы под желаемый вывод. До проверки — честная маркировка статуса.
- Многоуровневая диагностика DNS → TCP → TLS → HTTP(S) там, где применимо; сохранять стадии, тайм-аут, DNS-ответ, маршрут, код/соответствие ожидаемому контракту, сертификат/ошибку TLS без чувствительного содержимого. Не любой HTTP-код успех; обычные блокировки, недоступность сервера, общий сбой DNS, каптивный портал, ошибки тестового ядра и отсутствие интернета не равны белым спискам. Не выдумывать причины; классификация по характерному паттерну доступности групп. Офлайн-логика на устройстве, без обязательной зависимости от OONI/платных сервисов.
- Актуальность ресурсов, независимость ASN/CDN/хостинга, защита от коррелированных отказов. Не автоматически исключать ресурс только из-за недоступности в проверяемой сети. Версии каталога и критерии пригодности; проверка альтернативными контрольными данными/маршрутом при наличии, без тихой замены знаменателя. Не считать 10 сайтов на одном CDN десятью независимыми доказательствами. При отсутствии достоверных ASN-метаданных не симулировать разнообразие.
- Уверенность — низкая/средняя/высокая качественная оценка с обоснованием по согласованности, валидности, числу и независимости контролей. Не произвольный процент и не вероятность без калибровки. Уверенность не служит разрешением выдать необоснованный вывод. Точный порог достаточности и ограничение уточняющих попыток — открытая инженерная конкретизация; зафиксировать и испытать до включения. Нет скрытых бесконечных повторов, отмена доступна.

### 3. История, фоновый контроль и данные
- История по типу сети, провайдеру/профилю, контексту маршрута, времени, версии выборки/классификатора; график A/B/C, изменения режима, дата и длительность наблюдаемого периода (не точное время ввода ограничений между замерами), сравнивать сопоставимые контексты. Отдельно ошибки, неподтверждённые исследования. Детали ресурсов и обоснование результата; экспорт, редактирование, сроки хранения и безопасная очистка сохраняются.
- Опциональная периодическая проверка, по умолчанию выключена. Интервал 15/30/60 мин или собственный. В фоне сокращённая репрезентативная выборка всех групп; обнаруженное изменение инициирует полное подтверждающее исследование. Уведомлять только о подтверждённом изменении режима, не по сокращённому тесту. Повторные уведомления подавлять по контексту/состоянию. Активный VPN/прокси, конфликт с лабораторией, отсутствие сети — пауза. Самостоятельно VPN не отключать. Учитывать Android/Huawei, ограничения энергопотребления и планировщика; реальный интервал не гарантируется ОС. Хранить локально, в Data Manager (предыдущий рекомендуемый TTL 90 дней, редактируемый); отдельный Stop и настройка разрешений уведомлений.

### 4. Визуальный контракт
- Сохранить исходный стиль #white: шапка, центральная крупная кнопка с волнами, шестерёнка/параметры, общая центральная карточка. В верхнем блоке Wi-Fi / mobile, оператор, VPN, 120 ресурсов и «Адаптивный». Два итоговых варианта: зелёная shield-check и красная shield-alert; предупреждение и техническая причина отдельно. Уверенность, число согласованных раундов, A/B/C (процент и числитель/знаменатель), прежние сводки доступности/задержки/выполнения, групповые раскрытия с этапом ошибки. Карточка «Обоснование результата» и «Подробный анализ», история и повтор. Сохранять отдельные пользовательские ресурсы и редактор. История с графиком по группам, параметры фонового контроля.
- Пример согласованной демонстрации: ASARTA Wi-Fi без VPN, A 32/32 (100%), B 32/33 (97,0%), C 53/55 (96,4%), 2 раунда, высокая уверенность, отсутствие признаков. Это не замер и не свидетельство реальных ограничений. График с 01–07.12 демонстрирует гипотетическое изменение, не исторический факт. Реальные значения только в APK.
- Обе темы, адаптивность, RU/EN, не нарушать пяти вкладок. Технический отказ не выглядит как третий классификационный результат. Исходная геометрия R3 сохраняется за пределами дополнений.

### 5. Приёмка
1. Контролируемые сценарии: все группы доступны; A доступна, B/C системно недоступны на независимых инфраструктурах; общий DNS-сбой/каптивный портал/потеря сети; отдельный CDN недоступен; неподтверждённый маршрут, VPN, смена Wi-Fi↔mobile, Stop. Только валидные согласованные данные дают бинарный вердикт. В спорных случаях дополнительная проверка или техническое прерывание без класса.
2. Полноценный прямой Wi-Fi и прямой мобильный тест на физическом устройстве отдельно; проверка историй, экспортов и обновлений каталогов, отсутствие смешивания и ретроспективных ложных меток.
3. Проверка фонового режима выключен/включен, параметры, сокращённая выборка, полное подтверждение, отсутствие уведомлений при ложной тревоге, пауза VPN/лаборатория, сохранение данных и энергопотребление. Устранить два класса аварий из технического реестра.

## NE-R4-009 · P2 · Встроенный справочник NetEvolve

### 1. Назначение, область и интерфейс
- Вкладка «Инструменты» → «Справочник». Не новый нижний раздел. Полноценное локальное описание каждой фактически доступной функции, параметра, метрики, термина, алгоритма, механики процесса и сообщения об ошибке. Поиск по слову и описанию; работа полностью офлайн, без внешнего ИИ и платных API.
- Экран: заголовок, поиск «Функция, термин или параметр…», быстрые термины DPI, Стабильность, SNI, P95, SOCKS5, DoH, Adaptive Engine; категории: Основы и подключение; Стратегии и аргументы; Adaptive Engine; Метрики и аналитика; DNS Benchmark; Белые списки; Маршрутизация; Управление данными; Ошибки и их устранение; Настройки приложения. Избранное, недавно просмотренные, список результатов с названием, категорией и кратким объяснением; пустое состояние, предложение исправленного запроса/синонима, связанные статьи. Русский/английский и перекрёстный поиск.
- Поиск: точные термины/флаги, префиксы, синонимы и сокращения, описания механик, опечатки, RU/EN; ранжирование точного идентификатора выше приблизительного совпадения. Не искажать знаки/порядок аргументов при нормализации поискового индекса. Предложенный технический вариант SQLite FTS либо совместимый с minSdk аналог, выбор после проверки существующей архитектуры. Мгновенный локальный поиск без блокировки UI; не обещать LLM-семантику при простом индексе. Точное время отклика измерить; цель — ощущение мгновенной реакции, без заранее выдуманного benchmark.

### 2. Единая структура статей
- Стабильный ID функции/статьи, заголовок и альтернативные термины RU/EN, категория; простое объяснение, техническое описание, формула/пример там, где применимо, что меняет настройка, допустимые значения/единицы/дефолт, влияние на ресурсы и риски, совместимость/ограничения, ошибки/способы устранения, связанные статьи и путь к функции. Копирование текста, формул и примеров; переход к функции без автоматического изменения параметров. Источник, версия приложения/ядра, статус доступности. Не придумывать неутверждённые дефолты.
- Пример статьи «Стабильность»: доля ресурсов, успешно прошедших все запланированные повторы полного валидного цикла; S = Nstable/Ntotal × 100%; 20/22 = 90,9% (пример); не гарантирует качество видео. Связанные: доступность, валидность исследования, контрольные пробы, Adaptive Engine. Определения R4-006 неизменны. Для аргументов описывать реально поддерживаемый синтаксис текущего ByeDPI, несовместимость и порядок; для ошибок поиск по тексту (включая SOCKS) и безопасные шаги диагностики, не выдавать гипотезы за подтверждённые причины.

### 3. Контекстная помощь — особо обязательный стандарт пользователя
- Для сложных параметров, метрик, алгоритмов, технических терминов и непонятных состояний добавлять компактный знак `?`, с доступным описанием/областью нажатия. Не возле каждой очевидной кнопки. Покрыть все соответствующие существующие и будущие функции; общий компонент, единый стиль, доступность TalkBack/фокус, RU/EN и обе темы.
- По нажатию — компактное объяснение поверх вызывающего экрана (bottom sheet на телефоне, подходящая панель на планшете), закрытие и «Полное описание». Открытие полной статьи и возврат не теряют введённые аргументы, настройки, выбор, прокрутку, результаты, ход активного исследования; не останавливают VPN или фон. Никакого постороннего перехода через «Создание стратегий». Прямые переходы осознанные, не меняют состояние функции. Открывать статью по ID, не по хрупкой строке заголовка.
- Пример: `Параллельные workers (?)` — число изолированных исполнителей, параллельно проверяющих разные стратегии; повышение может ускорить поиск, но увеличивает нагрузку на сеть и устройство. Полное описание включает ограничения R4-007, а не обещание линейного ускорения.

### 4. NetEvolve Knowledge System
- Версионируемая структурированная документация в существующем репозитории. Один канонический источник статей для полного справочника и краткой помощи; не дублировать тексты независимо. Стабильные идентификаторы связывают функцию, UI, локализованные статьи и навигацию. Индекс и контент поставляются вместе с приложением; обновление при сборке, без обязательного сетевого подключения.
- Автоматическая проверка при сборке/CI: уникальность ID, обязательные поля, RU/EN, разрешение ссылок и путей навигации, покрытие реестра функций и контекстных точек помощи, отсутствие ссылок на недоступные функции как работающие. Проверка актуальности по версиям/реестру плюс ревью фактического кода; автоматическая проверка сама по себе не доказывает истинность описания. При изменении функций обновлять соответствующие статьи в том же изменении. Не превращать основную проектную базу со старой историей, логами и будущими требованиями в пользовательский справочник целиком.
- Избранное, история просмотра и локальные предпочтения хранить независимо от индекса, сохранять при миграции по ID; интегрировать с Data Manager/backup без удаления сохранённых статей и пользовательских отметок по ошибке. Не сохранять чувствительные тексты/логи в справочнике. Точная схема, политика истории просмотров и выбор библиотеки — инженерные решения, документировать.

### 5. Визуальный контракт и приёмка
- В #tools добавить компактную карточку «Справочник» с book-open, в едином стиле существующих плиток. Новые экраны #guide, #guidearticle, категории/результаты, избранное и история; #contexthelp — пример overlay (не отдельная обязательная вкладка или переход). Макеты R4 передают согласованные элементы, наследуют R3 CSS и логотип. Тестовые тексты и примеры не заменяют полный набор статей APK.
- Проверить поиск «стабильность», «stability», «стабилность», «P95», «задержка», «эволюция», «прокси», «DoH», описательный запрос, точный аргумент и сообщение об ошибке, RU/EN и офлайн/авиарежим; релевантная статья в результатах, отсутствие совпадений, пустая строка. Проверить открытие, связанные статьи, копирование, избранное, историю, прямые переходы, сохранение после обновления.
- Проверить контекстную помощь из лаборатории, аналитики, DNS, белых списков, маршрутизации, Data Manager и других сложных экранов: краткое объяснение, полная статья, возврат к исходному состоянию при работающем VPN и исследовании. Скриншоты обеих тем/телефон/планшет/ориентации. CI должен обнаружить удалённую статью, неверную ссылку, незаполненный перевод и отсутствующую привязку. Полнота по фактическому реестру функций, не только 8 демонстрационных статей.

## Что заменено и что сохранено
- R4-008 заменяет мобильную-единственную классификацию, третий итоговый вердикт и трёхцветную систему *классов* в A.4/R4-004, A.6.3, A.7.4 и #white/#whiteparams/#whitehistory R3. Исторический факт корректности Wi-Fi «Недостаточно данных» в старой 1824 сохраняется как факт старых требований. Все 120 точных ресурсов, отдельная пользовательская группа, два независимых раунда, предупреждение VPN, детали, история, экспорт, устранение аварий остаются.
- R4-009 дополняет «Инструменты» и все сложные экраны; не заменяет пять вкладок, дизайн-систему, пользовательские настройки или существующие алгоритмы.
- Оба дополнения утверждены, но не реализованы и не испытаны. Никакой новый дефект не закрыт.


## F.3. Передача в разработку

Использовать `NetEvolve_R4_Package.zip`: актуальное ТЗ, CODEX_PROMPT.md, отдельный технический реестр, матрица приёмки, контракт пресетов, оба HTML, оригинальная концепция, исследовательские материалы, инвентарь, progress/resume. Сохранить приложение и данные. Оригинальный R3 HTML подтверждён SHA-256; R4 HTML реконструкция утверждённых концептов, сохранены 36 ключей + 6 новых, проверены браузерные взаимодействия; не доказательство работы Android. Недоступны R3 ZIP, точные десять пресетов, APK, полный аудит и журнал, скриншоты/видео. Не выдумывать. Следующий шаг Codex — baseline и исправление P0, проверка одного Worker; полный объём см. ТЗ и матрицу.

---

# Часть A. Исторический срез требований до NE-R4-008/009 (неизменённые положения действуют)

Ниже — полный оригинальный текст `NetEvolve_Transfer_R4_2026-12-07(1).md` без сокращений и правок. Нумерация его разделов сохранена. Данные о проверках относятся к срезу документа, если в части E явно не указана более поздняя проверка источника. Инструкции об отсутствующих оригиналах в части A описывают перенос; фактическая доступность в текущей сессии обновлена в E.

# NetEvolve — актуальная сводка для переноса в новый чат

**Дата среза:** 07.12.2026, после утверждения концепции Adaptive Engine (NE-R4-007).  
**Состояние:** четвёртый раунд открыт; утверждено 7 пользовательских правок, отдельно ведётся реестр технических дефектов. Реализация R4 ещё не начиналась. Пользователь продолжает тестирование сборки 1824. Эта сводка не является финальным ТЗ R4 и не закрывает раунд.

## 1. Цель и контекст

NetEvolve — развиваемый Android-форк romanvht/ByeByeDPI. Цель: автономное создание, улучшение и тестирование стратегий обхода DPI, накопление опыта по конкретным сетям, управление рабочими стратегиями, DNS Benchmark, диагностика белых списков, мониторинг и аналитика. Разработка существующего проекта через Codex/GitHub, а не создание приложения заново. Текущие этапы — пользователь формулирует замечания и утверждает концепты; ассистент анализирует APK, скриншоты и логи, формирует требования. После явного сообщения «Закончил» нужно собрать единый пакет R4 и промпт для Codex.

Два равноправных главных приоритета **P0**: (1) действительно работающая продвинутая автономная лаборатория, теперь NetEvolve Adaptive Engine; (2) максимально точное воспроизведение утверждённого UI/UX, ориентир 1:1, без самовольного упрощения. Функции должны работать, а не только присутствовать в меню. Не считать раунд завершённым без фактических проверок и доказательств. Сохранить уже работающие функции, пользовательские данные и возможность обновления.

## 2. Исходные данные, устройство и версия

- Устройство пользователя: HUAWEI MatePad Air LTE; Android 12/HarmonyOS — ранее указанный контекст, точный номер прошивки в текущем срезе не проверялся. Нужна поддержка телефона/планшета, портрет/альбом, светлая/тёмная темы. Без обязательного root, облачных вычислений, платных API.
- Сети исследования: ASARTA Wi-Fi, T2 мобильная. Их результаты не смешивать. Ранее мобильная сеть была нестабильна; Speedtest блокировался провайдером; Morphe без обхода/VPN не запускался. Для оценки реального видео требуется отдельный функциональный тест.
- APK: `NetEvolve-R3-1824-debug.apk`, versionName `1.8.2-netevolve-r3`, versionCode 1824, package `io.github.romanvht.byedpi.lab`, minSdk 21, targetSdk 34, compileSdk 36 (по аудиту). Предыдущие сборки: R2 1822 и 1823; 1823 — сравнительная, не текущая.
- SHA-256 APK 1824: `0872259d09cff619001d96fe9c907032cd66a9837ddbc165a670f02866dc1ef7` (перепроверен при переносе). В аудите: ZIP CRC без ошибок, сертификат совпадает с 1823 (это не полная криптографическая проверка APK); все 8 нативных библиотек идентичны 1823. Исходный код и APK в этом чате не модифицировались. Точный HEAD/ветка Git не установлены; не угадывать.
- Контрольная рабочая стратегия пользователя в ASARTA: `-d1 -s6+s -s15+s -s20+s -s30+s`. Исторический ID S14.39. В актуальном скриншоте пользовательское имя содержит 99,2% и (T63); это имя, не новое измерение APK. Исторически видео работало хорошо, превью могли не загружаться. Не выдавать цифры из имени за результат новых тестов.
- Morphe package `app.morphe.android.youtube`. На скриншоте главной общий фильтр: 12 приложений обходят VPN; это не подтверждает индивидуальные стратегии по приложениям. В настройках показан private DNS `one.one.one.one`, прокси 127.0.0.1:1080, IPv6 выключен, автозапуск/автоподключение выключены. Это наблюдаемая конфигурация, а не новые обязательные заводские настройки.
- На двух скриншотах исследований целевой порог 90%, лимит 60 мин, бюджет 9999 проб, автоматический профиль. Эти значения отражают конкретные испытания; обязательный бюджет в новой архитектуре отменён. Не утверждены новые фиксированные дефолты цели/времени.

## 3. Источники истины и актуальные правила дизайна

Главный визуальный эталон — **`NetEvolve_UI_Reference_R3.html`**. Пользователь полностью утвердил весь интерактивный каталог и потребовал стремиться к точному воспроизведению, а не использовать как вдохновение. SHA-256: `b8f37737aafca49c315f2b2defdedaf1a2812bc34fe868a66be431697e8d0b09`. 36 ключей экранов, из них `#references` — галерея исходных эталонов, а не самостоятельная обязательная вкладка APK. В архиве R3 есть `reference/SCREEN_MATRIX.tsv` и оригинальные PNG-референсы; HTML имеет приоритет над обзорными PNG. Утверждённые более поздние изменения R4 имеют приоритет только в затронутых местах (диагностические отчёты, выбор приложения, мониторинг/терминология и обновлённый экран исследования). Остальное не переосмысливать. Все цифры макетов демонстрационные; в APK только реальные данные, пустые состояния, ошибки и статус измерения.

- Логотип — N с орбитами/сигнальным импульсом, градиент cyan/blue/violet. Не заменять на колбу или иной логотип. Референс `неоновый_логотип_netevolve_с_орбитами.png` в R3.
- Тёмная палитра — тёмно-синие/графитовые панели, cyan/emerald акценты. Светлая — ледяные голубые/белые панели, teal/violet. Точные значения и геометрию брать из CSS, а не произвольного приближения. Единая дизайн-система: карточки, типографика, отступы, иконки, графики, состояние выбранного элемента, компактная навигация. Не превращать всё в строки текста/одинаковые растянутые кнопки. Адаптация экрана без ненужных пустот или растяжения элементов.
- 5 вкладок строго: **Главная → Лаборатория → DNS → Белые списки → Инструменты**. Общие настройки через шестерёнку. Русский/английский полностью; никаких оставшихся старых экранов ByeByeDPI. Настройки: «Как в системе» по умолчанию, «Светлая», «Тёмная», ручной выбор сохраняется при обновлении; смена темы не прерывает службы.
- Создание/улучшение: выбран только концепт №2 **Smart Laboratory** (Quick Start и Research Dashboard отвергнуты). Авто-определение сети, понятное имя и иконка приложения, привязанные ресурсы, три компактные метрики параметров, заметный запуск, профессиональные настройки скрыты при первом открытии, история. В улучшении дополнительно исходная команда/вставка/выбор сохранённой. После первичного выбора — запуск одним нажатием. Профессиональные настройки сгруппированы: конфигурация исследования, сетевые параметры, алгоритм оптимизации, история/результаты. Новые условия остановки R4-007 заменить в этой же структуре; не возвращать бюджет проб.

## 4. Реестр утверждённых пользовательских правок R4

Нумерация согласована: вылеты сначала временно именовались R4-001, но пользователь отдельно определил первой правкой объединение отчётов. Поэтому вылеты — в реестре технических дефектов ниже, а не дополнительная пользовательская правка.

| ID | Приоритет | Требование | Статус |
|---|---|---|---|
| NE-R4-001 | P2 | Единая карточка диагностических отчётов | Утверждено |
| NE-R4-002 | P2 | Управление профилями без постороннего перехода | Утверждено |
| NE-R4-003 | P1 | Только 6 актуальных заводских Universal | Утверждено |
| NE-R4-004 | P0 | Визуальная приёмка всех экранов по HTML | Не пройдена; доработка обязательна |
| NE-R4-005 | P1 | Единый эргономичный выбор приложений | Концепт утверждён без изменений |
| NE-R4-006 | P1 | Реальные индикаторы и фоновая аналитика | Не принята; дополнение о названии утверждено |
| NE-R4-007 | P0 | NetEvolve Adaptive Engine | Все 13 разделов концепции утверждены, реализация предстоит |

### R4-001 — диагностические отчёты

В «Инструментах» вместо двух разнесённых плиток «Сохранить сводку» и «Сохранить журнал» — единая карточка «Диагностические отчёты», подзаголовок «Экспорт технических данных приложения», две компактные плитки с иконками: «Сводка / Общее состояние» и «Журнал / Подробные логи». Под ними общая кнопка «Экспортировать полный отчёт» — ZIP из обоих файлов. Сохранить раздельный экспорт, очистку конфиденциальных данных при сохранении полезной диагностики, обе темы. Журнал — события, исключения, аварии и ошибки ядра; сводка — состояние сети, приложения и диагностические показатели. Точный текущий состав сводки 1824 не проверен. Не отправлять отчёты автоматически.

### R4-002 — управление профилями

Функция ручного тестирования стратегий на 1824, по сообщению пользователя, работает отлично; багов в самом тесте не замечено. На видео `SVID_20261207_214333_1.mp4` показан недостаток навигации: из «Тест стратегий» кнопка «Управлять профилями» переводит в «Создание стратегий», затем показывает диалог. Требование: независимый переиспользуемый менеджер профилей поверх вызывающего экрана, без промежуточного перехода; после закрытия остаются аргументы, выбранные списки, результаты и прокрутка. Применить во всех режимах лаборатории и проверить аналогичные переходы. Точную причину кода ещё не установили. Не переписывать рабочий ручной тест без причины; защищать его регрессионными тестами.

### R4-003 — каталог доменов

На скриншоте 14 наборов: новые 6 и старые 8. Оставить ровно 6 актуальных заводских списков (содержимое из `NetEvolve_Round3.zip/presets/`), всего 79 записей, 237 плановых проб при трёх повторах:

| Список | Количество |
|---|---:|
| YouTube Universal | 22 |
| Telegram Universal | 19 |
| Discord Universal | 10 |
| Instagram Universal | 10 |
| Speedtest Universal | 8 |
| Cloudflare Universal | 10 |

Устаревшие Cloudflare, Discord, Googlevideo, Telegram, Youtube, General, Social, Türkiye убрать из обычной выдачи заводских списков. Для первых пяти замены — соответствующие Universal, Googlevideo входит в YouTube. Сохранить пользовательские и изменённые списки, версии, ссылки в историях/привязках; не удалять их по имени. При сбросе восстановить только 6 заводских. Устранить дубли проб по фактической цели и методу, не объединять значимые разные URL-пути. Не трогать DNS и белые списки. Метаданные ресурсов: категория, метод, ожидаемый ответ, критичность, динамичность, версия. Динамические CDN проверять и актуализировать с версионностью; актуальность всех доменов в реальной сети пока не доказана. YouTube: 7 Core, 4 Images, 11 Video. Не переписывать утверждённые списки без основания. Интерфейс: заголовок «Списки доменов» вместо «Настройки», поиск, добавление, компактные карточки с иконкой, названием/числом/категориями, чекбоксом, меню, раскрытием, отдельно пользовательские наборы. Сохранить вставку доменов столбцом, редактирование, импорт/экспорт.

### R4-004 — визуальный аудит и исправления

Сравнение девяти скриншотов 1824 (21:53) с HTML показало частичное соответствие. Это качественная оценка, не измеренный процент совпадения. Наиболее близки главная, инструменты и белые списки. Приоритеты:

| Экран | Наблюдение / нужная доработка |
|---|---|
| Главная | Логотип, волны, круглая кнопка, две колонки и папки уже близки. Общая карточка трёх метрик, аналитика, сетевые индикаторы и оформление папок требуют доработки. Прочерк при отключённом VPN — корректен. |
| Лаборатория | Четыре верхние плитки верны, карточка исследования слишком проста: нужны этап, числовые метрики, лидеры, визуальный прогресс, открыть/остановить, статусы. |
| DNS | Узкая колонка, много отдельных кнопок, недостающая визуальная иерархия; восстановить компактную левую панель, видимые фильтры, резолверы, «Домены и запросы» с шестерёнкой, 4 KPI и точечный график. Скриншот без данных не доказывает отсутствие/качество графика. |
| Белые списки | Центральный янтарный вывод реализован. Иконки, волны, крупные показатели, три состояния и история — довести до эталона. |
| Инструменты | Близки, точечные исправления и R4-001, не переделывать с нуля. |
| Настройки | Старый интерфейс: фирменные карточки, иконки, группировка, системная тема. |
| Папки | Поиск, описания, активная/закреплённая, реальные метрики, оформление; «Нет измерений» вместо демоданных. |
| Создание/улучшение | Smart Laboratory сокращён. Название/иконка приложения вместо package, AUTO, иконки KPI. Улучшение — «Автономная оптимизация», не «Автономный поиск». |
| Профессиональные настройки | Старые поля вложены в карточку, нужны согласованные раскрываемые категории. |
| Исследование | Текст и полоска вместо богатой инфографики. Воспроизвести обновлённый макет Adaptive Engine. |

Сверить каждый применимый экран матрицы `SCREEN_MATRIX.tsv` по HTML/CSS с реальными снимками при сопоставимой ширине и состоянии; обе темы, телефон/планшет, ориентации, состояние пустое/данные/ошибка/работает/остановлено. Не объявлять PASS без доказательств; если среда недоступна — BLOCKED. Тёмная тема, мобильная компоновка и остальные вложенные экраны в текущем визуальном аудите не проверены.

### R4-005 — выбор приложения

Пользователь утвердил предложенный концепт без изменений. Вместо неудобного длинного текстового диалога (без поиска/иконок) — общий компонент выбора, ориентированный на второй пользовательский скриншот фильтра, но улучшенный. Верх: заголовок «Выбор приложения», поиск по имени/пакету, сортировка A–Z/частота использования в NetEvolve, фильтры «Все», «Недавние», «С доменами», возможность показать системные приложения (скрыты по умолчанию). Отдельно «Без приложения / Исследование выбранных доменов». Раздел недавно использованных и остальные без дублей. Карточка: оригинальная иконка из Android, имя крупно, package вторично, привязанный Universal или «Домены не привязаны», подсветка выбранного, радио/чекбокс. Внизу текущий выбор и подтверждение. Запоминать последний выбор. Известные пакеты/форки (Morphe → YouTube Universal, Telegram → Telegram Universal) автоматически предлагают каталог; пользовательские привязки приоритетны; неизвестный — выбрать/создать список. Одиночный выбор для исследования, множественный для маршрутизации и иных соответствующих сценариев. Единый компонент для создания, улучшения, маршрутизации, привязки списков, индивидуальных стратегий. Открывать в контексте вызывающего экрана. Обе темы и адаптивность. Не выдумывать установленный список/иконки в APK.

### R4-006 — мониторинг и аналитика

В 1824 при активном VPN и времени замера 21:56:02 главная показывает 0%/0%/—. Точная причина неизвестна: проверить фактический тракт, активную стратегию, метаданные и ошибки, не считать это доказанным отсутствием сети. Статический аудит обнаружил только фиксированные `example.org` и `www.iana.org`, а не целевые ресурсы; `MonitorCycle` без полноценного контекста стратегии/приложения, `MonitorSettings` ограничен enabled/background/refreshAt, история JSON 7 дней/2050 циклов, нет подтверждённой полноценной агрегации/пассивного трафика. Исполнить R3-007 полностью.

**Окончательная терминология:** «Стабильность» / Stability (замена «Повторяемость проб» во всех пользовательских экранах, историях, графиках и отчётах), «Доступность» / Availability, «Задержка» / Latency (P50 в деталях). Это стабильность сетевых проб, не непосредственно видео. Формулы не меняются относительно финального R3 и R4-006:
- Стабильность = доля всех ресурсов с успехом во всех запланированных повторах полного валидного цикла.
- Доступность = доля ресурсов, успешно отвечавших хотя бы один раз в полном валидном цикле.
- P50/P95 = квантили времени успешных проб, метод явно указан. Отдельно доля успешных проб, доступность по большинству, условная устойчивость среди доступных. Не считать отсутствие замера/ошибку инфраструктуры нулевым качеством. Неполные серии — предварительные или нет данных.

Рекомендуемый заводской профиль: мониторинг и фон включены, до 6 целевых ресурсов с покрытием категорий, 3 повтора, 5 с тайм-аут, 2 параллельных запроса, 60 с между циклами на активном экране, 300 с в фоне, подтверждение ухудшения через 15 с с backoff, ручной refresh. Новый цикл после готовности VPN/смены сети или стратегии. Пауза при отсутствии сети и конфликте с лабораторией, пассивные счётчики при возможности продолжаются. Фоновая работа в пределах ОС/foreground service; Stop прекращает измерения, история сохраняется. Все параметры редактируемы. Запросы обязаны проходить именно через активную стратегию. Контекст: стратегия и её версия, сеть/оператор/профиль, приложение/список/метод. Per-app статистика только при реальной атрибуции.

Визуальный эталон R4: общая карточка «Мониторинг соединения», три кольцевых индикатора, статус, время обновления, refresh, шестерёнка, кнопка «Аналитика соединения». Тап на любой индикатор открывает аналитику: контекст сети/стратегии и статус фона, периоды 1ч/6ч/24ч/7д/30д, 6 KPI (стабильность, доступность, P50, P95, ошибки, длительность), график переключаемой метрики, разбивка по категориям/доменам, трафик, события/ошибки и диагностика/рекомендация, экспорт/настройки. Данные не выдумывать; раздельно активные пробы и доступные реальные агрегаты трафика, не выдавать интенсивность за скорость канала. Сравнение последних 5 валидных циклов с исторической базой сопоставимого контекста, подтверждение ухудшения, без автоматической замены стратегии по умолчанию. Сырые данные 7 дней, агрегаты 90 дней, интеграция с Data Manager. Цветовые стартовые пороги для %: ≥95 зелёный, ≥80 жёлтый, ≥60 оранжевый, ниже красный; задержка ≤50/≤150/≤300/>300 мс; серый нет данных. Пороги рекомендательные, а не подтверждённые свойства любой сети.

## 5. R4-007 — утверждённое основное ядро Adaptive Engine (P0)

Все 13 разделов предыдущей концепции, включая восемь дополнительных механизмов, утверждены пользователем. Это основной исследовательский оптимизатор, не требование заменить без причины существующее рабочее VPN-ядро. Локальная адаптивная статистическая система; тяжёлая нейросеть не нужна. Функциональные механизмы обязательны, конкретные числовые примеры ниже не являются фиксированными лимитами и должны калиброваться экспериментами.

### 5.1. Условия остановки, автономность

Только **два независимых отключаемых пользовательских ограничения**: время и целевая стабильность. При обоих включённых — достигнутая и подтверждённая цель ИЛИ исчерпанное время. Только время — искать лучший результат до дедлайна. Только цель — искать до её подтверждения. Оба выключены — непрерывный поиск до ручной остановки. Не оставлять скрытые общие лимиты проб, кандидатов, поколений или времени. Допустимы технические лимиты отдельного запроса/очереди/параллелизма, защитная пауза при отсутствии сети, перегреве, нехватке ресурсов, ошибке инфраструктуры, исчерпании исследуемого пространства; причина явно видна. Не зацикливать бесполезные пробы. Цель может быть недостижима, нельзя гарантировать успех. При истечении времени сохранить лучший подтверждённый результат, не выдавать предварительный за подтверждённый. Остановка, пауза и возобновление раздельны, состояние сохраняется. Вся лаборатория работает в фоне в пределах Android/Huawei, без гарантии после Force Stop. Сохранять RNG/seed, очередь, этап, состояние обучения, контекст, исходник, результаты; безопасные checkpoints. Не менять активную рабочую стратегию автоматически.

UI целей: два переключателя, время с пресетами 10/30/60/180 мин и ручным вводом, при выключении ∞; стабильность — числовой выбор/ползунок, в макете 50–100 с шагом 0,1%, при выключении «Максимально возможная». Подпись фактического условия завершения. Примеры 60 мин/99% — иллюстрация, окончательный дефолт не согласован. Профессиональные настройки скрыты по умолчанию; допускают параметры алгоритма, фиксированные пользователем аргументы, seed, сетевые профили, но не скрытые общие ограничения исследования.

### 5.2. Архитектура и генерация

Цикл: контекстная база знаний → генератор и эволюционный модуль → валидация/дедупликация → планировщик измерений → многоуровневая оценка → адаптивное принятие решений → новое поколение/подтверждённый результат → обновление знаний. Гибрид: эволюционный поиск, локальная оптимизация, диверсифицированная генерация и поиск на основе опыта. Пример стартовых 100 кандидатов при наличии истории: 30 на основе базы, 30 мутаций, 25 новых направлений, 15 скрещиваний совместимых блоков. Это адаптивные начальные пропорции, не требования к точным числам. На пустой базе стартовые шаблоны и разнообразие. Мутации — изменение значений, добавление/удаление, замена, совместимое скрещивание, допустимая перестановка, упрощение; структурный парсер полного синтаксиса ByeDPI, порядок/кавычки/группы и значения не искажать. Дедупликация семантически эквивалентных команд только там, где эквивалентность доказана; не сортировать произвольно аргументы. Проверка возможностей устройства/ядра, отдельная база несовместимости, не считать неподдерживаемый механизм плохой стратегией. Улучшение начинает с пользовательского оригинала, сравнивает потомков с ним, оригинал неизменен; если лучше не найдено, так и сообщить. Создание — более широкий поиск. Пользователь может добавить собственную стратегию/знания во время работы без сброса всего исследования.

### 5.3. Параллельность и независимость измерений

Основная экономия времени — сетевые тесты, не генерация строк. Независимые Workers с собственным экземпляром тестового ядра, командой, локальным SOCKS-слушателем, сокетами и привязанными результатами; при глобальном нативном состоянии нужна изоляция процессов. Не запускать несколько системных VPN. Обязательное условие: каждый запрос действительно применяет предназначенную стратегию; корректный маршрут без петли через основной VPN и смешивания результатов. Проверить отдельно от обычного VPN, сохранить рабочий пользовательский трафик. Работоспособность нативных экземпляров на Android пока не доказана. Начать с исправления ошибки SOCKS и одного Worker. Адаптивная калибровка: 1 → 2 → 4, при доказанном запасе — исследовать 8; снижение при ухудшении контрольных замеров, росте задержек, нагреве, нагрузке. Общий лимит одновременных запросов, а не число Workers × неограниченные запросы; параллелизм только при отсутствии существенного искажения оценки. Финальное подтверждение одним Worker, независимые циклы. Теоретические ускорения в макете не результаты замеров.

### 5.4. Накопительная память и самообучение

Пять уровней: (1) комбинации/результаты; (2) параметры/значения; (3) взаимодействия и несовместимости; (4) контекстные профили сети/сервиса; (5) опыт операторов генерации/мутации. Запись хранит идентификатор/ревизию стратегии, исходные args, родителя/операцию, оператора/тип и идентификатор сети, приложение/версию доменных списков, версию ядра/алгоритма, возможности устройства, метод/профиль/маршрут, дату, количество и пригодность проб, метрики, причину решения. Опыт ASARTA не считать доказанным для T2, только гипотеза. Снижение веса давних результатов, перепроверка после изменения сети/ядра. Парные эксперименты с изменением одного параметра/логического блока — отличать корреляцию от реального влияния; взаимодействия учитывать отдельно. Лёгкий Multi-Armed Bandit для адаптивного распределения усилий между способами поиска, не исключать новые направления полностью. В базе сохранять валидные отрицательные результаты компактно, чтобы не повторять бесполезные проверки в том же контексте; устаревшие не запрещают ретест. Интегрировать с безопасной политикой хранения.

### 5.5. Отбор и защита перспективных кандидатов

Многоуровневый адаптивный отбор (Successive Halving/Hyperband как принцип, не жёсткая реализация). Сначала валидность и контроль тракта; затем быстрый скрининг по репрезентативным категориям, полный набор, расширенные повторные серии, финальная независимая проверка. Пример: 100 → 30 → 10 → 3 → подтверждённый лидер; скрининг 6 ресурсов ×2, основной 22×2 для YouTube, углублённый 22×3–5, финальный все актуальные ресурсы адаптивно. Не отбрасывать по единственной случайной ошибке; границы и объём гибкие. Все ключевые категории присутствуют уже в скрининге, особенно Core/Images/Video YouTube. Pareto-архив кандидатов с уникальными преимуществами, даже если общий рейтинг ниже. «Второй шанс» пограничным, неопределённым, необычным и малоизученным семействам. Не утверждать гарантии, что ни один хороший вариант не будет пропущен. Числа экономии из иллюстрации не использовать как измеренный эффект.

### 5.6. Контроль пригодности измерений и достоверность

Контроли: прямое соединение (если маршрут действительно прямой), известная рабочая стратегия, текущий лидер; в улучшении обязательно пользовательский оригинал. Сравнение в сопоставимых условиях и периодическая перепроверка. При синхронном ухудшении — диагностировать сеть/тракт и помечать результаты несопоставимыми; не обучаться на них. Классификация проб: реальные успех/подтверждённая недоступность/валидный тайм-аут учитываются; ошибка ядра, отсутствие сети, устаревший endpoint, неполная серия и отмена не превращаются в низкий рейтинг (завершённые валидные измерения можно сохранить отдельно); неподдерживаемый механизм — запись совместимости. Не выдавать `No probes reached the isolated SOCKS listener` за плохую стратегию. Первичный тест доступности собственного listener обязателен.

Система оценки многокритериальная: стабильность, доступность и худшая критическая категория — первичны; P50/P95, разброс задержек, длительная устойчивость соединений, достоверно измеренный throughput — дополнительные важные; сложность аргументов и нагрузка — вспомогательные. Никакое высокое среднее не компенсирует полностью неработающую ключевую категорию. Метрика лаборатории должна быть явно определена и согласована с терминологией R4-006; до кодирования уточнить конкретный протокол целевого подтверждения и минимальные требования по категориям (в утверждённой концепции точные пороги кроме пользовательской цели не заданы). Сетевой HTTP Range 0–2047 не измеряет 4K HDR, MTProto, голос Discord или полную пропускную способность. Использовать соответствующий метод/ожидаемый ответ; при недоступности телеметрии обозначать её как недоступную.

Разделять наблюдаемую стабильность, достоверность и независимо подтверждённый результат. Не завершать поиск после случайной удачной серии. Для иллюстрации при независимых испытаниях с постоянной вероятностью и без ошибок односторонняя 95% нижняя граница p = 0,05^(1/n): 3/3 ≈36,84%, 100/100 ≈97,05%, 299/299 ≈99,00%, 2995/2995 ≈99,90%. В сетях корреляция запросов означает, что механически применять эту формулу к каждому HTTP-запросу некорректно. Финальный протокол заранее фиксировать либо использовать корректный последовательный статистический метод; не повторять до случайного красивого результата. Цель 100% — отсутствие ошибок в достаточно объёмной заранее определённой финальной серии, не гарантия истинных 100%. Точные метод, минимальный объём, критерии независимости и уровень достоверности подлежат инженерной конкретизации/проверке; не выдумывать результаты.

### 5.7. Выход из застоя и дополнительные утверждённые механизмы

При быстром прогрессе развивать перспективное семейство; при медленном — уточнять локальные мутации; при застое/повторах — увеличивать разнообразие/менять семейства; при ухудшении сети — рекалибровка; при приближении к цели — повышать глубину проверок; при исчерпании пространства — сохранить результат и безопасно ожидать изменений. Обязательны все восемь дополнительных идей: архив элитных стратегий разных семейств, генеалогия/объяснение изменений, автоматическое упрощение с повторной проверкой, перенос знаний между сетями как гипотезы, адаптивные интервалы перепроверок, учёт ручных тестов и пользовательской оценки реальной работы (отдельно от автоматических метрик), инъекция стратегии во время исследования, регрессионная проверка лучших при изменении ядра. Не обещать оптимальность и не автоматически заменять пользовательский оригинал.

### 5.8. Визуальный эталон процесса Adaptive Engine (утверждён)

Дополнение к HTML #progress, не новый общий стиль: тёмная панель с заголовком «Автономное исследование», иконкой колбы, статусом, строкой сеть/оператор/каталог. Верхняя карточка: крупный кольцевой лучший результат, целевая стабильность, время, лимит (∞ при отключении), текущий этап. Сетка 3×2 KPI: поколение, проверенные стратегии, пробы, Workers, пропущенные дубликаты, резерв. Карточка «Эволюция результата»: график лучшего подтверждённого результата по поколениям, линия цели, стартовый результат и прирост. «Распределение задач»: прогресс каждого Worker и реальная текущая задача. «Решение оптимизатора»: объяснение причины смены тактики на данных, состояние базы знаний. «Лучшие кандидаты»: ID, оценка и статус предварительный/подтверждённый, меню копирования/сохранения, раскрытие и сравнение. Нижние действия добавить стратегию и безопасно остановить, при остановленном состоянии продолжить. Обе темы и адаптация; при отсутствии данных пустое состояние, при ошибке конкретная диагностика. В оригинальном макете 97,6%, цель 99%, 4 Workers и прочие числа — исключительно демо. Для быстрого запуска сохранить Smart Laboratory. В английском UI полная локализация.

### 5.9. Порядок реализации и измерение эффективности

1) Исправить и подтвердить тестовый тракт. 2) Убрать обязательные общие лимиты. 3) Контроли и пригодность проб. 4) Многоуровневый отбор. 5) База знаний. 6) Эволюция/адаптивные мутации. 7) Проверенный параллелизм. 8) Статистическое подтверждение. 9) Выход из застоя. 10) Визуализация и объяснение решений. Визуальный эталон применять с первого UI-изменения. Параллелизм и остальные механизмы обязательны, но не должны приниматься до проверки. Сравнить новую систему с предыдущим оптимизатором и случайным поиском при одинаковых условиях/времени: время до цели, число проб, лучший подтверждённый результат, ложный отбор/отбраковка, использование опыта, реальная нагрузка. Проверить повторяемые контролируемые тесты и реальные ASARTA/T2 отдельно. Не считать создание классов доказательством работы алгоритма.

## 6. Технические дефекты и результаты проверок 1824

Это отдельный обязательный реестр, не увеличивает количество семи пользовательских правок. Приоритеты из текущего диалога и аудита; точную первопричину не объявлять установленной без доказательств.

### 6.1. P0 — аварии белых списков и измерения задержек (причины подтверждены логами)

Источник: `netevolve-logs.txt`, пять `FATAL EXCEPTION: main` процесса NetEvolve. Время в логе 07.12: 21:20:37, 21:27:00, 21:27:26 — `NetworkOnMainThreadException`; 21:27:56, 21:28:12 — `IllegalFormatConversionException: d != java.lang.Double`.

- Первая ошибка: `NetworkProbe.kt:105` (probeNetwork), :141 (exchange, invokeOnCancellation), :227 (closeQuietly). При тайм-ауте 3000 мс обработчик отмены на `Dispatchers.Main.immediate` закрывает Conscrypt TLS-сокет; закрытие выполняет сетевую запись и выбрасывает исключение. Исправление: сетевые операции, включая освобождение ресурсов при отмене, вынести в корректный IO-контекст, безопасное потокобезопасное идемпотентное закрытие, исключения из cancel-handler не должны завершать приложение; не отключать StrictMode. Тайм-аут — валидный результат пробы при корректном тракте, не авария. Проверить все потребители общего модуля.
- Вторая ошибка: `NetworkDiagnosticsActivity.kt:286` (`LatencyPanel.render()`), публикация из `DiagnosticsModel.kt:126` (согласно предыдущему разбору). Формат `%d` получает Double. Исправить формат ресурсов RU/EN на совместимый дробный или явно преобразовать по утверждённой семантике. Проверить все строки форматирования метрик, null/NaN/нет данных, тесты Android, тайм-аут, Stop, повторный запуск и освобождение сокетов.
- Дополнительные сообщения из разбора журнала: `split cancel` 792, `ss: request too small` 690, `not resolved` 158, `accept: Invalid argument` 61, `ss: bad request` 46, `TCP_MD5SIG: Protocol not available` 19. Это не сами по себе доказательства вылетов или конкретной причины 0% в лаборатории; диагностировать категории и совместимость, не обучаться на сбое инфраструктуры.

### 6.2. P0 — автономное создание/улучшение дают практически нулевые результаты, ошибка SOCKS

Скриншоты 21:53:
- Создание: 96 стратегий, 4532 пробы, 956/3600 секунд, цель 90%, «Остановлено», показанный результат 2/110 (1,8%), доступность 4,5%, стабильность (старое название) 0%, P50 396 мс, сетевой рейтинг 0%. Это показанный результат отдельного блока/кандидата, не доля успеха всех 4532 проб.
- Улучшение: 168 стратегий, 8316 проб, 1942/3600 секунд, цель 90%, «Ошибка тестового тракта», **`No probes reached the isolated SOCKS listener`**, результат 2/110 (1,8%), доступность 4,5%, стабильность 0%, P50 235 мс, сетевой рейтинг 0%. Исходная стратегия пользователя в поле сохранена. Ошибка означает, что приложение сообщило об отсутствии проб на изолированном слушателе; точная первопричина пока не доказана.
- На обзоре лаборатории виден ещё один завершённый запуск: 1 стратегия, 66 проб, 8 секунд при лимите 30 минут и цели 100%, результат в худшей категории прочерк. Причину завершения необходимо выяснить, не смешивать этот запуск с двумя выше.

Приоритетный путь: воспроизвести на известной рабочей команде и тех же списках/сети, сравнить рабочий ручной тест с автономным трактом, подтвердить готовность listener и фактическую маршрутизацию/применение args, разделить ошибки запуска/ядра, DNS, тайм-ауты, сетевые неуспехи и отмены. Заблокировать обучение/оценку на невалидных измерениях, проверить сохранённые результаты 1824 на пригодность до импорта в базу знаний. Затем реализовывать Adaptive Engine. Не увеличивать число Workers до подтверждения корректности одного. Не считать сам факт 96/168 кандидатов доказательством качественной генерации. Ручной тест пользователь оценил положительно — защитить от регрессий.

### 6.3. Другие незакрытые дефекты по статическому аудиту

- **P0. Маршрутизация.** Обследованные `Configuration`, `ByeDpiVpnService`, routing_settings.xml по-прежнему используют единственный args и общий whitelist/blacklist приложений; восемь нативных библиотек не изменились относительно 1823. Отдельные стратегии по приложениям и рабочие профили операторов не обнаружены в изученном тракте. Реализовать фактически, а не только метаданными исследовательских профилей. Одновременная проверка двух приложений с различными стратегиями, автоматическое переключение сетевого профиля, предсказуемое разрешение конфликтов. Один системный VPN на профиль Android; не имитировать функцию несколькими VPN. Реальная атрибуция UID/потока и поддержка ядра требуют инженерной проверки.
- **P0. Парсер.** В R3 ошибка класса `StrategyArguments` при вводе рабочей команды. В 1824 изменена regex `\{list:([^}]+)}` → `\{list:([^}]+)\}`; исправление на устройстве первоначальной ошибки не доказано этим изменением. Полный фактический синтаксис ядра, ясные ошибки, сохранение исходной команды; Android-инструментальные тесты (не только JVM). Сейчас автономное улучшение запускается, но завершилось ошибкой тестового тракта. Не утверждать, что это тот же дефект.
- **P1. Мониторинг.** Два фиксированных общих сайта вместо выбранных ресурсов; отсутствие полноценного контекста и аналитики — см. R4-006.
- **P1. Data Manager.** Обнаружены анализ размеров, диаграмма и ручная `cleanExpiredCache`; автоматическое централизованное обслуживание, пороги, агрегация, защищённая база знаний не подтверждены.
- **P2. Тема.** `app_theme defaultValue=system` в XML, но массив themes_entries и RU/EN показывают только light/dark. Вернуть системный пункт и проверить реакцию на OS day/night без прерывания работы; не считать наличие внутреннего режима выполнением UI.
- **P1. DNS.** Профиль Research совпадает по статическим параметрам; DoQ не реализован, UI и фактический транспорт/экспорт/график ещё проверяются.
- **P1. Белые списки.** Классификатор и история изменены; проверка сети/порогов нужна, вылеты подтверждены. На Wi-Fi скриншот 97/120, 354 мс, 80% на UI, 240/240, группы 24/32, 26/33, 47/55, вывод «Недостаточно данных» соответствует требованию не классифицировать мобильную сеть через Wi-Fi. Не считать это подтверждением работы на T2. Точное округление процента не исследовалось.

## 7. Незакрытые требования предыдущих раундов — не потерять при R4

Полный R3-пакет содержит 11 правок, R2-пакет, предыдущие аудиты и точные пресеты. R4 заменяет только явно изменённые требования. Таблица отражает актуальное состояние, а не повторяет старые планы:

| R3 | Состояние после анализа 1824 и пользовательских проверок |
|---|---|
| 001 Автономное ядро | Не принято; SOCKS-ошибка; заменено архитектурой R4-007 |
| 002 Ручной тест | Пользователь сообщает работает отлично; сохранение/фон/экспорт полностью не доказаны; навигация R4-002 |
| 003 Удаление дублирующей плитки | По коду и скриншоту исправлено; обе темы не проверены |
| 004 Universal | Точные 6 файлов присутствуют, но старые 8 показываются; R4-003 |
| 005 DNS Benchmark | Частично; параметры профиля совпадают, DoQ отсутствует, UI не принят |
| 006 Белые списки | Частично; визуально вывод есть, Wi-Fi-вывод корректен, вылеты и проверка мобильного маршрута открыты |
| 007 Live Monitor | Не принят; R4-006 |
| 008 Data Manager | Частично, полноценная автоматическая очистка и база знаний отсутствуют/не подтверждены |
| 009 Системная тема | Не выполнено меню |
| 010 Smart Laboratory | Частично, R4-004/005/007 |
| 011 HTML 1:1 | Визуальная приёмка не пройдена, R4-004 |

### 7.1. Главная, маршрутизация, библиотека

Главная: сетевой профиль/оператор и состояние, кнопка подключения, активная стратегия с точными args, 3 индикатора, маршрутизация, раскрываемые папки. Папки/стратегии — создание, редактирование, описания, перенос, удаление, поиск, сортировка, фильтр, закрепление. Меню стратегии: применить, закрепить/открепить, переименовать, редактировать, копировать, удалить. Новые стратегии со стабильными ID NE-xxxx и редактируемым именем; не переименовывать существующие пользовательские имена S/T. Режимы маршрутизации: выключено, общий белый/чёрный список, локальные стратегии разных приложений; профили операторов для runtime и исследований, конфликтная политика, автоматическое определение с ручной коррекцией. Изменения не должны влиять на пользовательский трафик без согласия. Фактическая per-app функциональность остаётся P0.

### 7.2. Ручное тестирование и каталоги

Экран «Тест стратегий»: запуск вверху, многострочный ввод одна команда на строку (игнорировать пустые), множественный выбор доменных списков, профиль, результаты по командам и раскрываемые детали: ресурс, успех/всего, задержка, метод и причина ошибки. Счётчики попыток/завершённых/успешных отдельно, Stop, копирование/экспорт, история, фон. Без скрытого генератора в ручном тесте. Сбалансированный профиль по умолчанию: ожидание 1 с, 3 запроса на ресурс, 8 параллельных, тайм-аут 5 с, fake SNI google.com там, где применим. 22×3 = 66 плановых проб YouTube Universal. Остальные заводские стартовые рекомендации (ожидание/повторы/параллельность/тайм-аут): быстрый 1/1/12/3, точный 2/5/4/10, исследовательский 3/10/2/15. Все редактируемые. Эти технические настройки не являются отменённым общим бюджетом автономного исследования. В каталоге точные шесть Universal из R3, мультстрочный ввод во всех доменных полях; отдельные DNS и white наборы.

### 7.3. DNS Benchmark

Источник функционального паритета — `https://github.com/handsomefox/dnsbench` (проверить лицензию и возможности до заимствования). Встроенный инструмент, не просто запуск Termux. Утверждённый UI: компактная левая колонка ~30% на широком экране (пресеты, резолверы, домены и запросы), правая — старт/стоп/сброс, четыре сводки (лучшая медиана, надёжность, выполнено, без ответов), точечный график отдельных запросов с логарифмической шкалой, P50 вертикальной отметкой, P95 отдельным маркером, неуспехи отдельно. Сортировка, раскрытие по доменам, числовые P50/P95, экспорт CSV/JSON, история. У каждого провайдера раскрываемые индивидуальные адреса, чекбоксы, групповой/частичный выбор, счётчик. Видимые фильтры транспорта IPv4/IPv6, UDP/TCP/DoT/DoH/DoQ, категории, крупные/первый адрес, поиск, все/ни одного, пользовательский резолвер. Шестерёнка «Домены и запросы» — список, A/AAAA, повторы/тайм-аут/параллельность/прогрев, сброс. На телефоне настройки за кнопкой. DoQ честно недоступен до фактической реализации; полный паритет остаётся открытым. A/AAAA не равно IPv4/IPv6 транспорта.

Заводской Research профиль из T72–74, по аудиту присутствует в 1824: IPv4 к резолверу, A, DoT; глобальные/конфиденциальные/региональные включены, фильтрация выключена, крупные выключены, первый адрес включён. Повторы 20, тайм-аут 3000 мс, параллельность 1, прогрев 2. DNSBench Research — 18 доменов, файл `dnsbench_research.txt` внутри R3.

| DNS | IP | TLS-имя |
|---|---|---|
| Cloudflare | 1.1.1.1 | cloudflare-dns.com |
| Google | 8.8.8.8 | dns.google |
| Quad9 Unfiltered | 9.9.9.10 | dns10.quad9.net |
| Mullvad | 194.242.2.2 | dns.mullvad.net |
| NextDNS | 45.90.28.0 | dns.nextdns.io |

1800 основных +180 прогревочных =1980. Прогрев не включать в итоговую статистику. Дефолты на чистой установке/сбросе/выборе профиля, не перезаписывать настройки пользователя. P50/P95 отсутствуют при нуле ответов, а не 0 мс. Реальные транспорт/маршрут, проверка TLS, экспорт и Stop. Исторический выбор Cloudflare DoT обоснован прежними замерами; результаты исходных DNS-испытаний — в исследовательском архиве, не считать новым тестом 1824.

### 7.4. Белые списки

Референс исходной функции `https://github.com/Aleksey-Kon/white-list-test`, проверить лицензию. 120 контрольных ресурсов, точные списки из R3: A (контрольная группа РФ) 32, B (прочие РФ) 33, C (нейтральные иностранные) 55. Пользовательские отдельной группой, не участвуют в классификации. Два независимых полных раунда в одном фактическом мобильном маршруте без VPN/прокси. Оценивать контракт ресурса DNS/TCP/TLS/HTTP, не все HTTP-коды автоматически успешны. Начальные калибруемые пороги каждого раунда: «Белые списки не обнаружены» — A≥80%, B≥70%, C≥80%; «Обнаружены признаки белых списков» — A≥85%, B≤40%, C≤20%; иначе дополнительная проверка, затем «Недостаточно данных». Два согласованных результата, полный знаменатель, отдельные инфраструктурные ошибки. Нет сети, все нули, VPN/Wi-Fi, смена маршрута, отмена/неполные/противоречивые серии — недостаточно данных с причиной. Wi-Fi/VPN допустимы только как проверка доступности, не заключение о мобильном операторе. Пороги — стартовые предположения, не доказанный классификатор. UI большая центральная карточка зелёный/красный/янтарный, иконка и объяснение, сводки, группы, раскрытие деталей, редактирование, история. Устранить вылеты.

### 7.5. Управление данными и фоновая очистка

В инструментах «Управление данными»: диаграмма реального объёма по категориям, лимит, анализ освобождаемого пространства, безопасная очистка с предварительным просмотром и подтверждением, независимые сроки хранения, защищённые данные, история, резервная копия БД, журнал очистки. Отдельные операции очистки кэша, удаления истории и полного сброса. Предварительные заводские лимиты 512 МБ управляемых данных, 32 МБ кэша; настраиваемы, защита данных приоритетнее лимита. Учитывать SQLite/WAL/индексы/файлы без двойного подсчёта; физический размер может не уменьшиться после DELETE. Не требовать Room ради формы, использовать подходящую надёжную локальную архитектуру.

| Данные | Рекомендуемый срок |
|---|---|
| Сохранённые стратегии, папки, пользовательские списки, профили, правила, настройки | Бессрочно |
| Закреплённые результаты/исследования | Бессрочно |
| Лучшие подтверждённые | До замены более эффективными; вручную сохранённые не удалять автоматически |
| Сводки создания/улучшения | 180 дней |
| Подробности лаборатории / неудачных кандидатов | 14 / 7 дней |
| Ручной тест / измерение задержек | 30 / 30 дней |
| DNS подробности / сводки | 7 / 90 дней |
| Белые списки | 90 дней |
| Мониторинг исходные / агрегаты | 7 / 90 дней |
| Диагностические логи / временный кэш / журнал очистки | 7 дней / 24 ч / 30 дней |

Настраивать каждую категорию, включая бессрочно. Контрольные точки, активное/незавершённое исследование, сохранённое/закреплённое, данные восстановления и зависимости — защищены. Сохранять компактный опыт стратегий даже при удалении сырых проб; индекс не разращивать бесконечно, архивировать/снижать вес по актуальности. Мониторинг: до 24ч каждый цикл; до 7д исходные+5-минутные агрегаты; 8–30д часовые; 31–90д суточные. Сохранять числители, знаменатели, счётчики, трафик, min/max/sum/count, распределение задержек; не усреднять медианы. Не смешивать контексты/версии. Проверять агрегат до удаления исходника.

Очистка: каждые 24ч в допустимых ОС условиях; 80% лимита профилактика, 100% приоритет, малое свободное место, завершение длительного исследования. Анализ → защита → агрегация → просроченный кэш/логи/подробности → при необходимости наименее ценные незащищённые записи по политике → обслуживание БД → журнал. Если не хватает места, ограничить второстепенную запись/предупредить, не удалять защищённое. Малые транзакции, тяжёлые работы после активных исследований и по возможности на зарядке, не мешать VPN. Журнал: триггер/время/категории/фактически освобождённые байты/ошибки. Версионное резервное копирование, миграции, восстановление, без записи содержимого трафика/паролей/токенов. Проверить искусственное старение, TTL, лимиты, низкое место, зависимые записи и checkpoints, точность агрегации, реальное освобождение и сохранность после обновления.

### 7.6. Инструменты и настройки

Резервная копия импорт/экспорт/сброс, управление данными, диагностика, измерение задержек (DNS/TCP/TLS/HTTP отдельно, история и графики), диагностические отчёты R4-001, управление VPN/прокси, исходный код/лицензии, безопасная остановка приложения. Возврат в вызывающий экран без посторонних переходов. Общие настройки без прежних разделов ByeDPI, «О приложении», фильтра приложений — функциональность перенесена, не удалена. Тема «Как в системе» по умолчанию, ручной режим сохраняется. Полные RU/EN. Лицензии сторонних источников проверить, не считать разрешение на копирование установленным.

## 8. Что проверено, что не подтверждено и что отвергнуто

**Подтверждённое текущим диалогом:** пользовательская проверка ручного теста положительна; навигационный недостаток, 14 доменных списков, нулевые индикаторы, ошибка SOCKS и визуальные расхождения видны в пользовательских материалах; пять аварий и два типа исключений в исходном журнале; APK 1824 и HTML хеши перепроверены при переносе; по предыдущему статическому аудиту все десять файлов пресетов побайтно совпадают (79 Universal +120 white +18 DNS =217 записей, не обязательно 217 различных хостов). Новые элементы кода есть, это не доказательство полноты реализации. 1824 не принята как готовая.

**Не подтверждено:** реальная стабильность автономного ядра, параллельный запуск независимых нативных экземпляров, полнота фонового выполнения и восстановления, реальные измерения мониторинга и DNS, per-app маршрутизация, автоматическая очистка, все 36 экранов/обе темы/телефон, отсутствие регрессий после обновления. Точная причина SOCKS/нулевых метрик и ошибочного перехода пока неизвестна. Отдельные прежние оценки (например, историческая эффективность стратегий) не заменяют новых тестов. Исходная ветка и версия после 1824 неизвестны. В этом чате не запускали APK на Android самостоятельно; физические проверки выполнял пользователь. Новая концепция пока не реализована.

**Отвергнутые/заменённые подходы:** Quick Start и Research Dashboard как основной дизайн; минимализация утверждённой инфографики; два фиксированных общих сайта вместо целевых; сохранение старых заводских дублей; обязательный бюджет проб/поколений и принудительный общий лимит времени; единый усреднённый рейтинг как достаточный критерий; однократный тест/отбор без независимого подтверждения; глобальные выводы о приложении на основании HTTP-проб; обучение на сбоях инфраструктуры; автоматическое применение найденного кандидата без согласия; имитация индивидуальной маршрутизации простым фильтром или несколькими системными VPN. «Стабильность» окончательно заменяет «Повторяемость проб» в UI. Устаревшие варианты не возвращать.

## 9. Следующие действия в новом чате

1. Продолжить открытый раунд R4 с номера **NE-R4-008**, только при новой пользовательской правке; уточнения к существующим ID не увеличивают счётчик. Не просить повторить уже утверждённые требования. До сообщения «Закончил» не считать пакет R4 финальным, принимать новые наблюдения и при необходимости проводить анализ.
2. Сначала исследовать P0 тестового тракта и исправить вылеты. Сравнить ручной тест с автономным на контрольной стратегии. После исправления подтвердить корректный один Worker; лишь затем параллелизм. Не использовать невалидную статистику как обучение.
3. Не потерять незакрытые R1/R2/R3 (маршрутизация, DoQ, Data Manager, системная тема и т.д.). Сохранить положительно проверенный ручной тест и другие рабочие элементы. Пользователь продолжает проверку остальных функций.
4. Когда пользователь сообщит «Закончил», собрать единый R4 ZIP с детальным ТЗ, промптом, оригинальным HTML, утверждёнными новыми макетами/описаниями, матрицей приёмки, файлами пресетов, аудитом и доказательствами. Не перезаписывать HTML-эталон целиком без основания. При несовпадении приоритет у последних утверждённых R4 требований только в изменяемых местах. Если нужен точный исходный код DIL-макетов R4, перенести оригинальные сообщения из этого чата; их отдельная HTML-версия пока не создана.
5. Для Codex: найти фактические branch/HEAD, инструменты сборки, прочитать прежние ТЗ и новый R4. Работать в существующем репозитории, сохранить пользовательские данные, applicationId и подпись, не удалять незакоммиченные изменения; делать вертикальные срезы и регрессионные проверки. Документировать все задачи статусами TODO/IN_PROGRESS/PASS/BLOCKED с доказательствами. Вести `docs/R4_PROGRESS.md` и `docs/R4_RESUME.md` или существующие аналоги (предлагаемые имена; ранее R3_PROGRESS/RESUME); после каждого этапа фиксировать изменения/тесты/блокеры/следующий шаг/commit. При исчерпании лимита Codex возобновлять по этим файлам и git status/log, не повторять выполненное, не объявлять частичный результат готовым. Обычные инженерные изменения в рамках ТЗ не требуют дополнительных согласований; данные не удалять, права не обходить.
6. Критерии итоговой приёмки: все обязательные требования подтверждены тестами; обе P0 цели достигнуты; реальные измерения и корректные статусы, отсутствие известных критических регрессий, работа в фоне/Stop/возобновление, миграции и сохранение данных; реальный APK и скриншоты для всех применимых экранов. Проверить контролируемые endpoints, сравнение оптимизаторов, ASARTA Wi-Fi и T2 mobile отдельно на HUAWEI. Не выдавать эмулятор/HTML за физический тест. Финальный отчёт на русском с матрицей всех правок и артефактами: commit SHA, версия, SHA-256 APK, команды и результаты тестов, отклонения, блокеры и дальнейшие действия. Без подтверждения на устройстве — честный BLOCKED, а не PASS. Цель 100% относится к выполнению требований, не обещание абсолютной эффективности стратегии в любой сети.

## 10. Файлы и референсы для переноса

**Минимальный набор (включён в переносимый архив):**

| Файл | Зачем нужен |
|---|---|
| `NetEvolve_Transfer_R4_2026-12-07.md` | Настоящая актуальная сводка, порядок приоритета и открытые задачи |
| `NetEvolve_Round3.zip` | Полное ранее утверждённое ТЗ, исходный HTML, SCREEN_MATRIX.tsv, 10 точных пресетов, PNG, логотип, R2-пакет, аудиты R2, доказательства R3 |
| `NetEvolve_UI_Reference_R3.html` | Отдельная копия главного UI-эталона для быстрого открытия; также внутри R3 |
| `NetEvolve-R3-1824-debug.apk` | Текущая проверяемая сборка |
| `NetEvolve_Audit_R3_1824.md` | Статический аудит, конкретные программные компоненты и открытые дефекты |
| `netevolve-logs.txt` | Оригинальный лог пяти аварий и сообщений ядра; перед публичной передачей проверить на чувствительные данные |
| `SVID_20261207_214333_1.mp4` | Видео неправильного перехода управления профилями |
| `Screenshot_20261207_213349.webp` | Две отдельные плитки отчётов (R4-001) |
| `Screenshot_20261207_214835_io.github.romanvht.byedpi.lab.webp` | 14 заводских списков (R4-003) |
| `Screenshot_20261207_215304…215359_io.github.romanvht.byedpi.lab.webp` (9 файлов) | Визуальный аудит 1824, включая ошибки создания/улучшения (R4-004, P0 SOCKS) |
| `Screenshot_20261207_215623.webp` | Нулевые индикаторы при активном VPN (R4-006) |
| `Screenshot_20261207_220230_io.github.romanvht.byedpi.lab.webp`, `…220241…` | Неудобный селектор и более удачный фильтр приложений (R4-005) |

**Дополнительная исследовательская база (при необходимости, приложена отдельной папкой):** `ByeByeDPI_Transfer_v2.0.md`, `ByeByeDPI_Registry_v2.0.zip`, `ByeByeDPI_Lab_Codex_Handoff.md`, `ByeByeDPI_Work_2026-12-05.md`, `ByeByeDPI.txt`. Это история исследований/синтаксиса, не замена актуальным требованиям R4. При конфликте приоритет текущей сводки и R3 с явно утверждёнными обновлениями. Для бинарного сравнения дополнительно полезен APK 1823 (включён отдельно как comparison); 1822 можно перенести по необходимости, предыдущий аудит уже внутри R3. Не считать старый APK рабочей целью.

**Новые визуальные референсы R4:** оригинальные интерактивные концепты в сообщениях R4-001, R4-005, R4-006 (с переименованием), R4-007 (цели и процесс Adaptive Engine). Их структура подробно сохранена в разделах 4–5 этой сводки, но точные исходные интерактивные макеты не экспортированы отдельно. Для строгого визуального воспроизведения сохранить соответствующие оригинальные сообщения/их исходники при наличии. Старый HTML R3 приложен без изменений. Не выдавать описания за точные скриншоты новых макетов.

## 11. Стартовое сообщение для нового чата

> Продолжаем проект NetEvolve. Изучи `NetEvolve_Transfer_R4_2026-12-07.md` и приложенные исходники. Четвёртый раунд открыт: утверждено 7 пользовательских правок NE-R4-001–007 и отдельный технический реестр. Текущая сборка 1824. Adaptive Engine утверждён как основное исследовательское ядро. HTML-каталог R3 остаётся обязательным визуальным эталоном с точечными утверждёнными дополнениями R4. Не закрывай раунд и не готовь финальный промпт Codex до моего сообщения «Закончил». Продолжай с новых замечаний, не повторяй выполненные проверки без основания, не теряй незакрытые требования R1–R3. Не изменяй уже утверждённые концепты без запроса. Различай реальные доказательства, предварительные выводы и требования к будущей реализации. Отвечай на русском.

---

Примечание о переносе: сводка составлена из текущего диалога, предыдущего статического отчёта, R3 ТЗ и оригинального журнала. Архитектурные числа, сроки хранения и пороги, которые не подтверждены испытаниями, обозначены как рекомендуемые/иллюстративные. Новых сетевых или runtime-испытаний в ходе подготовки сводки не проводилось. Исходный APK и HTML не менялись.


---

# Часть B. Исходная концепция Adaptive Engine (NE-R4-007)

Полный текст предоставленного `ByeByeDPI.txt`, включая первоначальные визуальные концепты и демонстрационные расчёты. Хранится дословно как исторический источник, а не как параллельное ТЗ. Последующее утверждение и действующие ограничения зафиксированы в A.5; предварительная формулировка в конце этого материала не отменяет утверждение. Код макетов сохранён как цитируемый текст пользователя; ссылки из старого диалога могут не открываться.

````text
# NE-R4-007 — Эволюционное ядро лаборатории NetEvolve

**Приоритет: P0 — критический.**

Предлагаю перейти от обычного генератора комбинаций аргументов к полноценной **адаптивной системе эволюционной оптимизации с накопительной базой знаний**.

Главная идея: каждое исследование должно не просто находить стратегию, но и повышать эффективность всех последующих исследований. Приложение должно постепенно изучать особенности конкретной сети, запоминать полезные комбинации, исключать заведомо бесперспективные направления и самостоятельно менять тактику поиска.

Условно назовём новое ядро **NetEvolve Adaptive Engine**.

Это будет не одна математическая модель, а совокупность взаимодействующих алгоритмов.

## 1. Ограничения исследования

Полностью согласен с отказом от обязательного бюджета проб. Пользователь не должен заранее рассчитывать, сколько запросов потребуется алгоритму для достижения результата.

Оставляем только два пользовательских ограничения.

{@body const [timeOn,setTimeOn]=DIL.useState(true)}
{@body const [goalOn,setGoalOn]=DIL.useState(true)}
{@body const [minutes,setMinutes]=DIL.useState("60")}
{@body const [goal,setGoal]=DIL.useState(99)}
<box theme="light" background="#E8EFFB" radius="xl" padding={3} gap={3}>
  <row align="center">
    <icon name="target" color="#007C79" size="xl"/>
    <title size="lg">Цели исследования</title>
  </row>
  <box background="#F4F9FA" radius="lg" padding={3} gap={3}>
    <row align="center">
      <icon name="timer" color="#007C79"/>
      <box flex={1} gap={1}>
        **Ограничение времени**
        <caption>{timeOn?"Завершить по истечении времени":"Работать без ограничения времени"}</caption>
      </box>
      <checkbox checked={timeOn} onChange={setTimeOn}/>
    </row>
    {#if timeOn}
      <radio-group direction="row" value={minutes} onChange={setMinutes}>
        <radio value="10">10 мин</radio>
        <radio value="30">30 мин</radio>
        <radio value="60">1 час</radio>
        <radio value="180">3 часа</radio>
      </radio-group>
      <row align="center">
        <box flex={1}><input inputType="number" value={minutes} onChange={setMinutes}/></box>
        <caption>минут</caption>
      </row>
    {:else}
      <title color="#007C79" size="xl">∞ Без ограничений</title>
    {/if}
  </box>
  <box background="#F4F9FA" radius="lg" padding={3} gap={3}>
    <row align="center">
      <icon name="activity" color="#007C79"/>
      <box flex={1} gap={1}>
        **Целевая стабильность**
        <caption>{goalOn?"Завершить после подтверждения результата":"Искать максимально эффективную стратегию"}</caption>
      </box>
      <checkbox checked={goalOn} onChange={setGoalOn}/>
    </row>
    {#if goalOn}
      <title color="#007C79" size="2xl" textAlign="center">{goal}%</title>
      <slider min={50} max={100} step={0.1} value={goal} onChange={setGoal} marks={[{value:50,label:"50%"},{value:75,label:"75%"},{value:90,label:"90%"},{value:100,label:"100%"}]}/>
    {:else}
      <title color="#007C79" size="xl">Максимально возможная</title>
    {/if}
  </box>
  <box background="#F4F9FA" radius="lg" padding={3} gap={2}>
    <row><icon name="cpu" color="#007C79"/> **Автономное управление**</row>
    {#each ["Количество стратегий определяется алгоритмом","Количество проб не ограничено заранее","Глубина поиска адаптируется автоматически","Опыт предыдущих исследований учитывается"] as t}
      <row align="center">
        <icon name="check-circle" color="#008E68" size="sm"/>
        <text size="sm">{t}</text>
      </row>
    {/each}
  </box>
  <box background="#DDF1F0" radius="lg" padding={3}>
    <caption>Условие завершения</caption>
    <text color="#007C79" weight="medium">{timeOn&&goalOn?`Подтверждённая цель ${goal}% или истечение ${Number(minutes)>0?minutes:"указанного количества"} минут`:timeOn?`Истечение ${minutes} минут`:goalOn?`Достижение подтверждённой стабильности ${goal}%`:"Только ручная остановка"}</text>
  </box>
</box>

Возможны четыре сценария работы:

| Время | Целевая стабильность | Поведение |
|---|---|---|
| Ограничено | Задана | До подтверждения цели или истечения времени |
| Без ограничений | Задана | До достижения подтверждённой цели |
| Ограничено | Без ограничения | Найти лучшую стратегию за отведённое время |
| Без ограничений | Без ограничения | Непрерывная оптимизация до ручной остановки |

Бюджет проб, максимальное количество поколений и общее количество кандидатов исключаются как обязательные ограничения исследования, в том числе из профессиональных настроек.

Технические ограничения отдельного запроса, количества одновременно открытых соединений и потребления ресурсов устройства при этом остаются необходимыми.

Если сеть недоступна, устройство перегревается или возникает системная ошибка, алгоритм должен безопасно приостанавливаться с сохранением прогресса, а не бесконечно расходовать заряд батареи.

Нужно учитывать, что ни один оптимизатор не может гарантировать существование стратегии с заданной пользователем стабильностью. В таком случае приложение должно продолжать поиск, сохранять лучший подтверждённый результат и не сообщать о достижении цели преждевременно.

## 2. Архитектура нового алгоритма

Предлагаю гибридную систему из восьми взаимосвязанных механизмов.

<box border radius="xl" padding={3} gap={1}>
  <box background="surface" border radius="lg" padding={3} align="center">
    <icon name="database" color="secondary" size="2xl"/>
    **Накопленная база знаний**
    <caption>Опыт предыдущих исследований и особенности сети</caption>
  </box>
  <row justify="center"><icon name="arrow-down" color="secondary"/></row>
  <grid columns={2} gap={2}>
    {#each [{n:"Генератор стратегий",i:"flask-conical",d:"Создание новых комбинаций"},{n:"Эволюционный модуль",i:"dna",d:"Мутации и скрещивание"}] as t}
      <grid-item>
        <box border radius="lg" padding={3} align="center" gap={1}>
          <icon name={t.i} color="secondary" size="xl"/>
          **{t.n}**
          <caption textAlign="center">{t.d}</caption>
        </box>
      </grid-item>
    {/each}
  </grid>
  <row justify="center"><icon name="arrow-down" color="secondary"/></row>
  <box background="surface" border radius="lg" padding={3} align="center">
    <icon name="shield-check" color="secondary" size="xl"/>
    **Валидация и устранение дубликатов**
    <caption>Совместимость аргументов и история проверок</caption>
  </box>
  <row justify="center"><icon name="arrow-down" color="secondary"/></row>
  <box background="surface" border radius="lg" padding={3} align="center">
    **Планировщик параллельных тестов**
    <grid columns={4} gap={2}>
      {#each [1,2,3,4] as n}
        <grid-item>
          <box background="surface-secondary" radius="md" padding={2} align="center">
            <icon name="cpu" color="success" size="xl"/>
            <caption>Поток {n}</caption>
          </box>
        </grid-item>
      {/each}
    </grid>
    <caption>Независимые экземпляры тестового ядра</caption>
  </box>
  <row justify="center"><icon name="arrow-down" color="secondary"/></row>
  <box border radius="lg" padding={3} align="center">
    <icon name="chart-no-axes-combined" color="secondary" size="xl"/>
    **Многоуровневая оценка**
    <caption>Первичный отбор → углублённая проверка → подтверждение</caption>
  </box>
  <row justify="center"><icon name="arrow-down" color="secondary"/></row>
  <box border radius="lg" padding={3} align="center">
    <icon name="brain" color="secondary" size="xl"/>
    **Адаптивное принятие решений**
    <caption>Анализ результатов и выбор следующего направления</caption>
  </box>
  <row justify="center"><icon name="arrow-down" color="secondary"/></row>
  <grid columns={2} gap={2}>
    <grid-item>
      <box border radius="lg" padding={3} align="center">
        <icon name="refresh-cw" color="secondary" size="xl"/>
        **Следующее поколение**
        <caption textAlign="center">Новые кандидаты и обновление базы знаний</caption>
      </box>
    </grid-item>
    <grid-item>
      <box border radius="lg" padding={3} align="center">
        <icon name="trophy" color="success" size="xl"/>
        **Лучшая стратегия**
        <caption textAlign="center">Независимое подтверждение результата</caption>
      </box>
    </grid-item>
  </grid>
</box>

Эта система должна функционировать автономно, без необходимости вмешательства пользователя между этапами.

## 3. Параллельное создание и тестирование стратегий

**Да, это возможно.** Причём генерация аргументов сама по себе относительно дешёвая операция. Основной выигрыш даст параллельное выполнение сетевых измерений.

Но нельзя просто запустить несколько исследований одновременно через один экземпляр ByeDPI. Тогда стратегии могут влиять друг на друга, а результаты станут недостоверными.

### Независимые тестовые экземпляры

<svg viewBox="0 0 360 245" width="100%">
  <rect x="95" y="8" width="170" height="43" rx="8" fill="#007D80"/>
  <text x="180" y="26" textAnchor="middle" fill="#fff" fontSize="12" fontWeight="bold">NetEvolve Scheduler</text>
  <text x="180" y="39" textAnchor="middle" fill="#D5F5EF" fontSize="9">Очередь кандидатов</text>
  <path d="M180 51V68 M47 68H313" stroke="#8298AA" strokeWidth="1.5" fill="none"/>
  {#each [0,1,2,3] as n}
    <path d={`M${47+n*88.66} 68V83`} stroke="#8298AA" strokeWidth="1.5"/>
    <rect x={6+n*88.66} y="83" width="82" height="75" rx="7" fill="#0F777D" fillOpacity=".08" stroke="#0F777D"/>
    <text x={47+n*88.66} y="99" textAnchor="middle" fill="currentColor" fontSize="10" fontWeight="bold">Worker {n+1}</text>
    <text x={47+n*88.66} y="114" textAnchor="middle" fill="#159C90" fontSize="10">NE-000{n+1}</text>
    <text x={47+n*88.66} y="129" textAnchor="middle" fill="currentColor" fontSize="9">SOCKS :{18080+n}</text>
    <text x={47+n*88.66} y="143" textAnchor="middle" fill="currentColor" fontSize="8.5">Свои сокеты</text>
    <path d={`M${47+n*88.66} 158V178`} stroke="#8298AA" strokeWidth="1.5"/>
  {/each}
  <path d="M47 178H313 M180 178V193" stroke="#8298AA" strokeWidth="1.5" fill="none"/>
  <rect x="65" y="193" width="230" height="43" rx="8" fill="#008C70" fillOpacity=".12" stroke="#008C70"/>
  <text x="180" y="210" textAnchor="middle" fontSize="11" fontWeight="bold" fill="currentColor">Одна физическая сеть</text>
  <text x="180" y="224" textAnchor="middle" fontSize="10" fill="currentColor">ASARTA · Wi-Fi</text>
</svg>

Каждый Worker получает собственную стратегию, отдельный SOCKS-порт, независимые соединения, тайм-ауты и результаты. Если нативное ядро использует глобальное состояние, Workers необходимо размещать в отдельных процессах с соответствующими сетевыми разрешениями.

Создавать четыре системных VPN не нужно. Android допускает только одно активное VPN-подключение на пользователя или профиль. Тестовые экземпляры должны работать как независимые локальные прокси. Исходящие сокеты этих прокси необходимо корректно маршрутизировать, исключая зацикливание трафика через основной VPN. <Cite refs={["turn641989search0","turn641989search1"]}/>

### Как изменится скорость работы

{@body const [workers,setWorkers]=DIL.useState(4)}
{@body const [candidates,setCandidates]=DIL.useState(100)}
{@body const [seconds,setSeconds]=DIL.useState(10)}
<card gap={3}>
  <title>Симулятор параллельного тестирования</title>
  <row>
    <label>Количество стратегий</label>
    <spacer/>
    **{candidates}**
  </row>
  <slider min={20} max={500} step={20} value={candidates} onChange={setCandidates}/>
  <row>
    <label>Среднее время проверки стратегии</label>
    <spacer/>
    **{seconds} сек**
  </row>
  <slider min={5} max={60} step={5} value={seconds} onChange={setSeconds}/>
  <label>Одновременных тестовых экземпляров</label>
  <segmented-control value={String(workers)} onChange={v=>setWorkers(Number(v))} options={[1,2,4,8].map(v=>({label:String(v),value:String(v)}))}/>
  <divider/>
  {#each [{n:"Последовательный тест",v:candidates*seconds,c:"#92A3B5"},{n:"Параллельный тест",v:Math.ceil(candidates/workers)*seconds,c:"#008E75"}] as p}
    <box gap={1}>
      <row>
        <text size="sm">{p.n}</text>
        <spacer/>
        **{Math.floor(p.v/60)} мин {p.v%60} сек**
      </row>
      <box background="surface-tertiary" height={13} radius="sm">
        <box background={p.c} height={13} radius="sm" width={`${p.v/(candidates*seconds)*100}%`}/>
      </box>
    </box>
  {/each}
  <grid columns={2}>
    <grid-item>
      <caption>Теоретическое ускорение</caption>
      <title color="success" size="2xl">×{(candidates/Math.ceil(candidates/workers)).toFixed(1)}</title>
    </grid-item>
    <grid-item>
      <caption>Экономия времени</caption>
      <title color="success" size="2xl">{((1-Math.ceil(candidates/workers)/candidates)*100).toFixed(0)}%</title>
    </grid-item>
  </grid>
  <caption>Идеализированный расчёт: без конкуренции за сеть, накладных расходов и дополнительных проверок. Реальное ускорение необходимо измерить.</caption>
</card>

### Адаптивная параллельность

Я бы не задавал постоянное число Workers. Пусть алгоритм самостоятельно определяет оптимальное количество.

| Состояние | Действие |
|---|---|
| Начало исследования | Калибровка на одном Worker |
| Сеть работает стабильно | Увеличение до двух |
| Нет ухудшения качества замеров | Увеличение до четырёх |
| Устройство и сеть имеют запас ресурсов | Экспериментальное увеличение до восьми |
| Растут задержки и ошибки | Уменьшение параллельности |
| Финальная проверка стратегии | Один Worker |
| Нет сети | Приостановка |

Обязательно ограничивать **общее количество одновременных сетевых запросов**, а не только количество стратегий. Иначе четыре Workers с восемью запросами каждый создадут 32 одновременных соединения, которые могут перегрузить сеть.

Особенно важно сначала исправить уже обнаруженную ошибку `No probes reached the isolated SOCKS listener`. Перед увеличением параллельности необходимо доказать, что каждый тестовый запрос действительно проходит через предназначенный для него экземпляр ядра и использует именно его стратегию.

---

## 4. Эволюция стратегий

Обычный случайный перебор неэффективен: пространство возможных комбинаций аргументов слишком велико. Однако и исключительно эволюционный поиск опасен — он может застрять в локальном оптимуме.

Поэтому предлагаю совместить четыре метода.

| Метод | Назначение |
|---|---|
| Эволюционный поиск | Развитие уже перспективных стратегий |
| Локальная оптимизация | Точная настройка отдельных параметров |
| Диверсифицированная генерация | Исследование ранее не проверенных механизмов |
| Поиск на основе опыта | Использование накопленных знаний о текущей сети |

### Первое поколение

Возьмём твой пример со 100 начальными стратегиями. При наличии предыдущей истории я бы распределил их следующим образом:

<row align="center" gap={4}>
  <svg viewBox="0 0 140 140" width="134px">
    {#each [{v:30,c:"#00AE91",o:0},{v:30,c:"#3699DA",o:30},{v:25,c:"#8B6DD7",o:60},{v:15,c:"#E4AB45",o:85}] as p}
      <circle cx="70" cy="70" r="52" stroke={p.c} strokeWidth="17" fill="none" strokeDasharray={`${p.v*3.267-2} 326.7`} strokeDashoffset={-p.o*3.267} transform="rotate(-90 70 70)"/>
    {/each}
    <text x="70" y="69" fill="currentColor" fontWeight="bold" fontSize="30" textAnchor="middle">100</text>
    <text x="70" y="85" fill="currentColor" fontSize="10" textAnchor="middle">стратегий</text>
  </svg>
  <box flex={1} gap={2}>
    {#each [{n:"На основе базы знаний",v:30,c:"#00AE91"},{n:"Мутации лучших",v:30,c:"#3699DA"},{n:"Новые направления",v:25,c:"#8B6DD7"},{n:"Скрещивание совместимых блоков",v:15,c:"#E4AB45"}] as p}
      <row align="center">
        <box size="9px" background={p.c} radius="sm"/>
        <box flex={1}><text size="sm">{p.n}</text></box>
        **{p.v}**
      </row>
    {/each}
  </box>
</row>

Это начальные пропорции, а не жёсткие параметры. При первом запуске, когда база знаний пуста, большую долю займут проверенные стартовые шаблоны и исследование новых направлений.

### Методы мутации

Эволюционный модуль должен понимать структуру стратегии, а не просто манипулировать строкой текста.

| Операция | Назначение |
|---|---|
| Изменение значения | Точная настройка параметра |
| Добавление аргумента | Проверка дополнительного механизма |
| Удаление аргумента | Поиск лишних или вредных компонентов |
| Замена механизма | Исследование альтернативного подхода |
| Скрещивание | Объединение совместимых частей успешных стратегий |
| Перестановка | Проверка допустимого изменения порядка |
| Упрощение | Сокращение стратегии без потери эффективности |

Каждая сгенерированная комбинация должна проходить синтаксическую и семантическую валидацию с учётом возможностей устройства. Перестановки и скрещивание нельзя выполнять вслепую: порядок аргументов ByeDPI может иметь значение.

### Отличие создания от улучшения

| Создание стратегий | Улучшение стратегий |
|---|---|
| Широкое исследование пространства комбинаций | Поиск модификаций исходной стратегии |
| Использование разных семейств механизмов | Сохранение связи с исходными аргументами |
| Допускаются принципиально новые варианты | Сначала небольшие, затем более глубокие изменения |
| Сравнение с контрольными стратегиями | Обязательное сравнение с оригиналом |

При улучшении исходная стратегия всегда сохраняется как контрольная. Если оптимизатор не найдёт ничего достоверно лучше, он должен честно сообщить об этом, а не предлагать ухудшенную комбинацию как успешную модернизацию.

## 5. Самообучение на накопленном опыте

Это, на мой взгляд, потенциально самая ценная функция NetEvolve.

Обычный перебор после каждого запуска начинает практически с нуля. NetEvolve должен использовать результаты всех предыдущих исследований как долговременную память.

### Многоуровневая база знаний

<box gap={2}>
  {#each [{n:"Уровень 1. Стратегии",d:"Полные комбинации аргументов, результаты и история проверок.",i:"database"},{n:"Уровень 2. Параметры",d:"Статистика влияния отдельных аргументов и их значений.",i:"sliders-horizontal"},{n:"Уровень 3. Взаимодействия",d:"Эффективные сочетания параметров, несовместимости и зависимости.",i:"network"},{n:"Уровень 4. Сетевые профили",d:"Закономерности для конкретных операторов, сетей и целевых сервисов.",i:"wifi"},{n:"Уровень 5. Опыт оптимизатора",d:"Какие способы мутации и генерации чаще приводят к улучшению результата.",i:"brain"}] as t,i}
    <row align="center" gap={3}>
      <box background="surface-secondary" radius="lg" size="46px" align="center" justify="center">
        <icon name={t.i} color="secondary" size="xl"/>
      </box>
      <box flex={1} gap={1}>
        **{t.n}**
        <caption>{t.d}</caption>
      </box>
    </row>
    {#if i<4}<divider/>{/if}
  {/each}
</box>

### Пример накопления опыта

Представим, что алгоритм проверил множество вариантов и обнаружил следующие закономерности.

<card gap={2}>
  <title>База знаний · ASARTA · YouTube</title>
  <caption>Условный пример, не результаты реальных измерений</caption>
  {#each [{n:"Комбинация A + B",v:18.4,c:"#00A982",k:42},{n:"Механизм C",v:12.1,c:"#00A982",k:28},{n:"Изменение параметра D",v:5.7,c:"#00A982",k:19},{n:"Комбинация E + F",v:-4.8,c:"#DC6464",k:31},{n:"Механизм G",v:-12.3,c:"#DC6464",k:36}] as p}
    <box gap={1}>
      <row>
        <text size="sm">{p.n}</text>
        <spacer/>
        <text weight="medium" color={p.v>0?"success":"danger"}>{p.v>0?"+":""}{p.v} п. п.</text>
      </row>
      <svg viewBox="0 0 300 13" width="100%">
        <rect x="0" y="0" width="300" height="13" rx="3" fill="#95A3B4" opacity=".12"/>
        <path d="M150 0V13" stroke="#95A3B4" strokeWidth="1"/>
        <rect x={p.v>0?150:150+p.v*7} y="1" width={Math.abs(p.v)*7} height="11" rx="2" fill={p.c}/>
      </svg>
      <caption>{p.k} сопоставимых экспериментов</caption>
    </box>
  {/each}
</card>

Алгоритм повышает вероятность использования перспективных комбинаций и уменьшает вероятность использования неэффективных.

Но здесь есть важное условие: нельзя считать аргумент полезным только потому, что он часто встречается в успешных стратегиях. Он может быть просто сопутствующим параметром, который сам по себе ничего не улучшает.

Для выяснения реального влияния необходимы **парные эксперименты**, в которых между двумя стратегиями изменяется один параметр или один логический блок, а остальные условия остаются сопоставимыми.

### Контекстная память

Каждый результат должен сохраняться вместе с контекстом:

- Оператором и типом сети.
- Целевым приложением и версиями доменных списков.
- Версией сетевого ядра и возможностями устройства.
- Профилем измерения и фактическим маршрутом.
- Датой проверки, количеством проб и достоверностью результата.
- Родительской стратегией и использованной операцией мутации.

Опыт ASARTA нельзя автоматически считать применимым к T2. Его можно использовать как начальную гипотезу, но не как подтверждённое знание.

Также необходимо постепенно уменьшать вес устаревших результатов: характеристики сетевой фильтрации со временем меняются.

### Интеллектуальное распределение усилий

В качестве одного из методов предлагаю использовать **Multi-Armed Bandit** — алгоритм, который постепенно определяет, какие направления поиска приносят больше пользы, сохраняя возможность исследования альтернатив.

Например, если локальные мутации регулярно улучшают результат, оптимизатор выделяет им больше времени. Если улучшений давно нет, он увеличивает долю новых направлений и комбинирования.

Подобные методы используются в задачах последовательного поиска лучшего варианта при наличии шумных измерений. <Cite refs={["turn641989search10","turn641989search13"]}/>

Для первой реализации достаточно лёгкой статистической модели. Обучать тяжёлую нейросеть на планшете не требуется.

## 6. Многоуровневая проверка — как не пропустить золото среди меди

Проверять все стратегии с максимальной точностью сразу — нерационально. Но отбрасывать их после одного неудачного теста тоже нельзя.

Предлагаю адаптированный алгоритм **Successive Halving** — последовательное распределение вычислительных ресурсов в пользу перспективных кандидатов. Аналогичный принцип используется в Hyperband для ускорения поиска оптимальных конфигураций. <Cite refs={["turn641989search2","turn641989search22"]}/>

<box border radius="xl" padding={3} gap={3}>
  <title>Воронка отбора стратегий</title>
  {#each [{n:"Генерация",v:100,w:100,c:"#728CA5",d:"Разнообразные валидные комбинации"},{n:"Первичный отбор",v:100,w:100,c:"#498CC4",d:"Быстрая проверка всех кандидатов"},{n:"Углублённая проверка",v:30,w:75,c:"#308EB8",d:"Полный набор ресурсов"},{n:"Расширенное тестирование",v:10,w:53,c:"#16A99F",d:"Повторные независимые циклы"},{n:"Финалисты",v:3,w:35,c:"#00AD82",d:"Длительная контрольная проверка"},{n:"Победитель",v:1,w:23,c:"#00A76E",d:"Подтверждённый результат"}] as p,i}
    <box align="center" gap={1}>
      <box width={`${p.w}%`} background={p.c} radius="md" padding={2} align="center">
        <title color="#FFFFFF" size="xl">{p.v}</title>
      </box>
      **{p.n}**
      <caption textAlign="center">{p.d}</caption>
      {#if i<5}<icon name="arrow-down" color="secondary" size="sm"/>{/if}
    </box>
  {/each}
</box>
<caption>Пример одного поколения. Количество участников каждого этапа определяется автоматически и не является обязательным лимитом.</caption>

### Уровни оценки

| Этап | Ресурсы | Повторы |
|---|---|---:|
| 0. Валидация | Синтаксис и работоспособность тестового тракта | — |
| 1. Скрининг | 6 репрезентативных ресурсов | 2 |
| 2. Основной тест | Все 22 ресурса YouTube | 2 |
| 3. Углублённый тест | Все 22 ресурса | 3–5 |
| 4. Финальный тест | Все актуальные ресурсы | Адаптивно |
| 5. Подтверждение | Независимые циклы и дополнительные проверки | До достаточной достоверности |

На каждом этапе необходимо охватывать все ключевые категории сервиса. Например, для YouTube нельзя проводить первичный отбор только по доступности основных страниц, игнорируя изображения и видеосерверы.

### Экономия количества проб

При условии, что из 100 стратегий проходят дальше 30, затем 10 и затем 3, получаем следующий иллюстративный расчёт:

<box gap={3}>
  {#each [{n:"Обычная проверка всех стратегий по 110 проб",v:11000,c:"#92A3B5"},{n:"Адаптивный многоуровневый отбор",v:3510,c:"#00A982"}] as p}
    <box gap={1}>
      <row>
        <text size="sm">{p.n}</text>
        <spacer/>
        <text weight="medium" tabularNums={true}>{p.v.toLocaleString("ru-RU")}</text>
      </row>
      <box background="surface-tertiary" radius="sm" height={16}>
        <box height={16} radius="sm" width={`${p.v/11000*100}%`} background={p.c}/>
      </box>
    </box>
  {/each}
  <grid columns={2}>
    <grid-item>
      <caption>Сокращение числа проб</caption>
      <title color="success" size="2xl">68,1%</title>
    </grid-item>
    <grid-item>
      <caption>Отношение объёмов работы</caption>
      <title color="success" size="2xl">×3,13</title>
    </grid-item>
  </grid>
</box>

В расчёт включены дополнительные проверки на каждом этапе, но не окончательное независимое подтверждение. Это пример экономии ресурсов, а не доказательство одинаковой точности обоих методов.

## 7. Защита от ошибочного отбраковывания стратегий

Здесь предлагаю внедрить несколько дополнительных механизмов.

### 7.1. Резерв перспективных кандидатов

Предположим, что стратегия показала слабый общий результат, но продемонстрировала исключительную доступность видеосерверов. Такая стратегия может содержать полезный механизм, даже если в целом проигрывает конкурентам.

<card gap={2}>
  <title>Пример отбора кандидатов</title>
  <table>
    <table-row>
      <table-cell><caption>Стратегия</caption></table-cell>
      <table-cell align="end"><caption>Общее</caption></table-cell>
      <table-cell align="end"><caption>Видео</caption></table-cell>
      <table-cell><caption>Решение</caption></table-cell>
    </table-row>
    {#each [{n:"NE-0041",a:96,b:95,s:"Основная",c:"success"},{n:"NE-0042",a:93,b:91,s:"Основная",c:"success"},{n:"NE-0043",a:74,b:100,s:"В резерв",c:"warning"},{n:"NE-0044",a:65,b:98,s:"В резерв",c:"warning"},{n:"NE-0045",a:31,b:20,s:"Отбор не пройден",c:"secondary"}] as p}
      <table-row>
        <table-cell>**{p.n}**</table-cell>
        <table-cell align="end">{p.a}%</table-cell>
        <table-cell align="end">{p.b}%</table-cell>
        <table-cell><text color={p.c} size="sm">{p.s}</text></table-cell>
      </table-row>
    {/each}
  </table>
  <caption>Демонстрационные результаты.</caption>
</card>

Для этого стоит использовать **Pareto-отбор**: сохранять кандидатов, обладающих уникальными преимуществами по отдельным характеристикам, даже если они не являются лидерами общего рейтинга.

Их полезные компоненты могут использоваться для развития последующих поколений.

### 7.2. Второй шанс

Предлагаю автоматически направлять часть отсеянных стратегий на повторную проверку.

В первую очередь — кандидатов, которые показали необычные результаты, оказались около границы отбора, имеют большую неопределённость оценки или представляют малоизученное семейство.

Это уменьшит вероятность того, что перспективный вариант будет потерян из-за временной нестабильности сети.

### 7.3. Контрольные стратегии

В ходе исследования необходимо периодически тестировать три вида контрольных конфигураций:

- Прямое соединение без обхода.
- Лучшую известную рабочую стратегию.
- Текущего лидера исследования.

Если одновременно ухудшились результаты всех трёх, вероятной причиной является изменение состояния сети, а не качество новых кандидатов.

Такие периоды следует помечать как несопоставимые и при необходимости перепроверять. При улучшении стратегии обязательным контрольным вариантом также становится пользовательский оригинал.

### 7.4. Проверка пригодности сетевых измерений

Все результаты должны иметь один из следующих статусов:

| Статус | Учитывать при обучении? |
|---|---|
| Успешная сетевая проба | Да |
| Подтверждённая недоступность ресурса | Да |
| Корректно измеренный тайм-аут | Да |
| Ошибка тестового ядра | Нет |
| Неподдерживаемый устройством механизм | Только в базе совместимости |
| Устаревший CDN-адрес | Нет, требуется актуализация |
| Потеря сети | Нет |
| Отмена пользователем | Только завершённые валидные измерения |

Это особенно важно в контексте нашей сборки 1824. Если приложение не смогло провести запрос через тестовый SOCKS-сервер, нельзя присваивать стратегии нулевой рейтинг и обучать на этом оптимизатор.

Иначе база знаний постепенно накопит ошибочные выводы.

## 8. Продвинутая система оценки эффективности

Я бы отказался от использования единственного усреднённого рейтинга как основного критерия отбора.

Например, стратегия может отлично обеспечивать работу API YouTube, но полностью блокировать загрузку превью. Высокое среднее значение в таком случае будет скрывать существенную проблему, которую мы уже наблюдали при собственных исследованиях.

### Предлагаемые метрики

| Метрика | Значимость |
|---|---|
| Стабильность | Критическая |
| Доступность | Критическая |
| Доступность худшей категории | Критическая |
| Задержка P50 | Высокая |
| Задержка P95 | Высокая |
| Разброс задержек | Высокая |
| Длительная устойчивость соединений | Высокая |
| Скорость передачи данных | Высокая, если достоверно измерена |
| Сложность аргументов | Дополнительная |
| Потребление ресурсов | Дополнительная |
| Достоверность измерений | Обязательное условие |

### Сравнение стратегий по совокупности характеристик

<card gap={3}>
  <row justify="center" gap={4}>
    <row align="center" gap={1}><box background="#00A982" size="10px" radius="full"/><caption>Стратегия A</caption></row>
    <row align="center" gap={1}><box background="#6989DF" size="10px" radius="full"/><caption>Стратегия B</caption></row>
  </row>
  <svg viewBox="0 0 340 300" width="100%">
    {#each [0.2,0.4,0.6,0.8,1] as level}
      <polygon points={Array.from({length:6},(_,i)=>`${170+105*level*Math.cos((i*60-90)*Math.PI/180)},${150+105*level*Math.sin((i*60-90)*Math.PI/180)}`).join(" ")} fill="none" stroke="#92A3B5" strokeOpacity=".35"/>
    {/each}
    {#each ["Стабильность","Доступность","Изображения","Видео","Задержка","Простота"] as t,i}
      <path d={`M170 150 L${170+105*Math.cos((i*60-90)*Math.PI/180)} ${150+105*Math.sin((i*60-90)*Math.PI/180)}`} stroke="#92A3B5" strokeOpacity=".35"/>
      <text x={170+131*Math.cos((i*60-90)*Math.PI/180)} y={154+131*Math.sin((i*60-90)*Math.PI/180)} fill="currentColor" fontSize="10" textAnchor="middle">{t}</text>
    {/each}
    {#each [{v:[.98,.99,.96,.98,.85,.85],c:"#00A982"},{v:[.96,.97,.45,.99,.92,.72],c:"#6989DF"}] as p}
      <polygon points={p.v.map((v,i)=>`${170+105*v*Math.cos((i*60-90)*Math.PI/180)},${150+105*v*Math.sin((i*60-90)*Math.PI/180)}`).join(" ")} fill={p.c} fillOpacity=".14" stroke={p.c} strokeWidth="2"/>
      {#each p.v as v,i}
        <circle cx={170+105*v*Math.cos((i*60-90)*Math.PI/180)} cy={150+105*v*Math.sin((i*60-90)*Math.PI/180)} r="3" fill={p.c}/>
      {/each}
    {/each}
  </svg>
  <caption>Условное сравнение нормализованных показателей. Стратегия B лучше по отдельным характеристикам, но существенно уступает по загрузке изображений.</caption>
</card>

Алгоритм должен сначала проверять выполнение обязательных требований по критическим категориям. Только затем сравнивать задержку, сложность и дополнительные характеристики.

Это позволит избежать ситуации, когда высокий результат одной категории компенсирует полную неработоспособность другой.

## 9. Статистическая достоверность результата

Это ещё одна принципиально важная проблема.

**100% успешных запросов не означают, что стратегия гарантированно обладает 100% стабильностью.**

Если стратегия прошла три проверки из трёх, это слишком маленькая выборка для уверенного вывода.

{@body const [sample,setSample]=DIL.useState(100)}
<card gap={3}>
  <title>Достоверность безошибочной серии</title>
  <row>
    <label>Количество независимых успешных испытаний</label>
    <spacer/>
    **{sample}**
  </row>
  <slider min={1} max={1000} step={1} value={sample} onChange={setSample}/>
  <grid columns={2}>
    <grid-item>
      <caption>Наблюдаемая успешность</caption>
      <title color="success" size="2xl">100%</title>
    </grid-item>
    <grid-item>
      <caption>Нижняя 95% доверительная граница</caption>
      <title size="2xl" color="secondary">{(Math.pow(0.05,1/sample)*100).toFixed(2)}%</title>
    </grid-item>
  </grid>
  <svg viewBox="0 0 320 147" width="100%">
    {#each [0,25,50,75,100] as p}
      <path d={`M35 ${119-p}H310`} stroke="#92A3B5" strokeOpacity=".3" strokeDasharray="3 3"/>
      <text x="28" y={122-p} fontSize="9" fill="currentColor" textAnchor="end">{p}%</text>
    {/each}
    <polyline points={Array.from({length:200},(_,i)=>{const n=Math.exp(i/199*Math.log(1000));return `${35+i/199*275},${119-Math.pow(.05,1/n)*100}`}).join(" ")} fill="none" stroke="#00A982" strokeWidth="2.5"/>
    <circle cx={35+Math.log(sample)/Math.log(1000)*275} cy={119-Math.pow(.05,1/sample)*100} r="5" fill="#00A982"/>
    {#each [1,10,100,1000] as p}
      <text x={35+Math.log(p)/Math.log(1000)*275} y="135" textAnchor="middle" fontSize="9" fill="currentColor">{p}</text>
    {/each}
  </svg>
  <caption>Односторонняя точная биномиальная граница для серии без единой ошибки. Предполагаются независимые испытания с постоянной вероятностью успеха.</caption>
</card>

| Успешных испытаний без ошибок | Нижняя доверительная граница |
|---:|---:|
| 3 | 36,84% |
| 10 | 74,11% |
| 30 | 90,50% |
| 100 | 97,05% |
| 299 | 99,00% |
| 2 995 | 99,90% |

В реальной сети запросы могут быть коррелированы между собой, поэтому нельзя просто считать сотни запросов к одним и тем же серверам сотнями независимых наблюдений.

Предлагаю разделить оценку на три показателя:

- **Измеренная стабильность** — фактический результат контрольных циклов согласно утверждённому определению метрики.
- **Достоверность** — объём, качество и независимость проведённых измерений.
- **Подтверждённый результат** — достижение цели на отдельной финальной проверке, не использованной для отбора кандидата.

Если пользователь поставил целью 100%, это должно означать отсутствие ошибок в достаточно объёмной финальной серии, а не математическую гарантию вечной безошибочной работы.

Сам финальный протокол проверки должен определяться заранее либо использовать корректные последовательные статистические методы. Иначе постоянное повторение проверок до получения красивого результата создаст систематическое завышение оценки.

## 10. Механизм выхода из локального оптимума

Допустим, приложение нашло стратегию со стабильностью 94%, а пользователь поставил цель 99%.

После нескольких поколений дальнейшего улучшения нет. Обычный эволюционный алгоритм продолжит генерировать похожие стратегии, расходуя время впустую.

NetEvolve должен распознавать такую ситуацию и менять направление поиска.

<svg viewBox="0 0 340 200" width="100%">
  {#each [60,70,80,90,100] as p}
    <path d={`M33 ${165-(p-60)*3.3}H325`} stroke="#92A3B5" strokeOpacity=".3" strokeDasharray="3 3"/>
    <text x="27" y={168-(p-60)*3.3} textAnchor="end" fontSize="9" fill="currentColor">{p}%</text>
  {/each}
  <rect x="126" y="33" width="85" height="132" fill="#E4AB45" opacity=".09"/>
  <path d="M33 145 L52 115 L72 88 L94 65 L116 53 L138 53 L160 53 L182 53 L204 53 L225 42 L245 38 L265 38 L285 36 L325 36" stroke="#00A982" strokeWidth="3" fill="none" strokeLinejoin="round"/>
  <path d="M33 36.3H325" stroke="#00A982" strokeDasharray="4 4" opacity=".6"/>
  <text x="321" y="28" textAnchor="end" fill="#00A982" fontSize="10">Цель 99%</text>
  <text x="169" y="80" textAnchor="middle" fill="#C68C28" fontWeight="bold" fontSize="11">Застой</text>
  <path d="M208 95V58" stroke="#C68C28" strokeDasharray="3 2"/>
  <text x="212" y="107" textAnchor="middle" fontSize="9" fill="currentColor">Смена направления</text>
  <text x="33" y="183" fontSize="10" fill="currentColor">Старт</text>
  <text x="325" y="183" textAnchor="end" fontSize="10" fill="currentColor">Поколения</text>
</svg>
<caption>Пример развития лучшего подтверждённого результата при смене тактики поиска.</caption>

| Состояние поиска | Тактика алгоритма |
|---|---|
| Быстрое улучшение | Развивать перспективное семейство |
| Медленное улучшение | Повысить точность локальных мутаций |
| Длительный застой | Увеличить разнообразие кандидатов |
| Повторение известных комбинаций | Перейти к другим семействам |
| Ухудшение сети | Повторно откалибровать измерения |
| Приближение к цели | Увеличить глубину проверок |
| Исчерпание исследуемого пространства | Сохранить результат и ожидать новых условий или расширения пространства поиска |

## 11. Дополнительные идеи

<box gap={3}>
  {#each [{n:"Архив элитных стратегий",d:"Хранить не только одного победителя, но и несколько лучших стратегий разных семейств. Это обеспечит разнообразие и резервные варианты.",i:"trophy"},{n:"Анализ происхождения",d:"Показывать генеалогию стратегии: из каких кандидатов она получена и какие изменения улучшили результат.",i:"git-branch"},{n:"Автоматическое упрощение",d:"После нахождения эффективной стратегии пробовать удалить лишние аргументы с обязательной повторной проверкой.",i:"filter"},{n:"Перенос знаний между сетями",d:"Использовать опыт других операторов как гипотезу, но заново проверять его в текущей сети.",i:"network"},{n:"Адаптивные интервалы перепроверки",d:"Чаще перепроверять нестабильные и недостаточно изученные стратегии, реже — надёжно подтверждённые.",i:"calendar-clock"},{n:"Дообучение на пользовательских результатах",d:"Учитывать результаты ручного тестирования и пользовательские оценки реальной работы приложений, не смешивая их с автоматическими сетевыми метриками.",i:"brain"},{n:"Инъекция знаний",d:"Позволять пользователю добавить новую стратегию прямо во время исследования. Алгоритм включит её в очередь и использует при развитии последующих поколений.",i:"plus-circle"},{n:"Контроль регрессий",d:"При обновлении ядра перепроверять лучшие сохранённые стратегии и выявлять ухудшения.",i:"shield-check"}] as t}
    <row align="start" gap={3}>
      <box background="surface-secondary" radius="lg" size="40px" align="center" justify="center">
        <icon name={t.i} color="secondary" size="xl"/>
      </box>
      <box flex={1} gap={1}>
        **{t.n}**
        {t.d}
      </box>
    </row>
  {/each}
</box>

## 12. Как должен выглядеть процесс исследования

Вместо существующего текстового отображения предлагаю дополнить утверждённый интерфейс процесса исследования информацией о работе нового ядра.

<box theme="dark" background="#0A151C" radius="xl" padding={3} gap={3}>
  <row align="center">
    <icon name="flask-conical" color="#13EBA0"/>
    <title color="#FFFFFF" size="lg">Автономное исследование</title>
    <spacer/>
    <text color="#13EBA0" size="xs">● Активно</text>
  </row>
  <caption color="#AABDCB">ASARTA · Wi-Fi · YouTube Universal</caption>
  <box background="#152831" radius="lg" padding={3}>
    <row align="center" gap={3}>
      <svg viewBox="0 0 124 124" width="110px">
        <circle cx="62" cy="62" r="52" fill="none" stroke="#30404A" strokeWidth="9"/>
        <circle cx="62" cy="62" r="52" fill="none" stroke="#13EBA0" strokeWidth="9" strokeLinecap="round" strokeDasharray="318.9 326.7" transform="rotate(-90 62 62)"/>
        <text x="62" y="59" fontSize="23" fontWeight="bold" textAnchor="middle" fill="#13EBA0">97,6%</text>
        <text x="62" y="76" fontSize="10" textAnchor="middle" fill="#AABDCB">Лучший результат</text>
      </svg>
      <box flex={1} gap={2}>
        <caption color="#AABDCB">Целевая стабильность</caption>
        <title color="#FFFFFF" size="xl">99%</title>
        <row><caption color="#AABDCB">Время работы</caption><spacer/><text color="#FFFFFF">00:42:18</text></row>
        <row><caption color="#AABDCB">Лимит</caption><spacer/><text color="#13EBA0">∞</text></row>
        <row><caption color="#AABDCB">Текущий этап</caption><spacer/><text color="#26C6EE" size="sm">Оптимизация</text></row>
      </box>
    </row>
  </box>
  <grid columns={3} gap={2}>
    {#each [{n:"Поколение",v:"18"},{n:"Стратегий",v:"1 284"},{n:"Проб",v:"28 460"},{n:"Workers",v:"4 / 4"},{n:"Дубликатов пропущено",v:"327"},{n:"Стратегий в резерве",v:"26"}] as m}
      <grid-item>
        <box background="#152831" radius="md" padding={3} gap={1}>
          <title color="#26C6EE" size="lg">{m.v}</title>
          <caption color="#AABDCB">{m.n}</caption>
        </box>
      </grid-item>
    {/each}
  </grid>
  <box background="#152831" radius="lg" padding={3} gap={2}>
    <title color="#FFFFFF" size="sm">Эволюция результата</title>
    <svg viewBox="0 0 320 136" width="100%">
      {#each [60,70,80,90,100] as p}
        <path d={`M31 ${115-(p-60)*2.5}H310`} stroke="#30404A" strokeDasharray="3 3"/>
        <text x="24" y={118-(p-60)*2.5} fill="#AABDCB" fontSize="9" textAnchor="end">{p}%</text>
      {/each}
      <path d="M31 115 L31 102 L47 86 L63 73 L80 60 L96 55 L113 48 L130 48 L146 39 L162 32 L179 29 L195 29 L211 29 L228 26 L244 25 L260 23 L277 21 L293 21 L310 21 L310 115Z" fill="#13EBA0" opacity=".09"/>
      <polyline points="31,102 47,86 63,73 80,60 96,55 113,48 130,48 146,39 162,32 179,29 195,29 211,29 228,26 244,25 260,23 277,21 293,21 310,21" fill="none" stroke="#13EBA0" strokeWidth="2.5"/>
      <path d="M31 17.5H310" stroke="#26C6EE" strokeDasharray="4 3"/>
      {#each [1,5,9,13,18] as n,i}
        <text x={31+i*69.75} y="130" fill="#AABDCB" fontSize="9" textAnchor="middle">G{n}</text>
      {/each}
    </svg>
    <row><caption color="#AABDCB">Начальный результат</caption><spacer/><text color="#FFFFFF">65,2%</text></row>
    <row><caption color="#AABDCB">Прирост</caption><spacer/><text color="#13EBA0">+32,4 п. п.</text></row>
  </box>
  <box background="#152831" radius="lg" padding={3} gap={3}>
    <title color="#FFFFFF" size="sm">Распределение задач</title>
    {#each [{n:"Worker 01",s:"Первичный отбор",v:75},{n:"Worker 02",s:"Локальная мутация",v:48},{n:"Worker 03",s:"Углублённый тест",v:91},{n:"Worker 04",s:"Проверка резервного кандидата",v:36}] as w}
      <box gap={1}>
        <row>
          <text color="#26C6EE" size="sm">{w.n}</text>
          <spacer/>
          <caption color="#AABDCB">{w.s}</caption>
        </row>
        <box background="#30404A" height={4} radius="full">
          <box background="#13EBA0" height={4} radius="full" width={`${w.v}%`}/>
        </box>
      </box>
    {/each}
  </box>
  <box background="#152831" radius="lg" padding={3} gap={2}>
    <row><icon name="brain" color="#13EBA0"/><title color="#FFFFFF" size="sm">Решение оптимизатора</title></row>
    <text color="#FFFFFF" size="sm">Локальные мутации дают положительный результат. Увеличена доля углублённых проверок. Поиск альтернативных механизмов продолжается.</text>
    <caption color="#AABDCB">База знаний обновлена</caption>
  </box>
  <box background="#152831" radius="lg" padding={3} gap={2}>
    <title color="#FFFFFF">Лучшие кандидаты</title>
    {#each [{n:"NE-1284",v:"97,6%",s:"Подтверждён"},{n:"NE-1271",v:"97,2%",s:"Подтверждён"},{n:"NE-1282",v:"96,8%",s:"Предварительно"}] as p,i}
      <row align="center">
        <text color="#AABDCB">{i+1}</text>
        <box flex={1} gap={1}>
          <text color="#FFFFFF" weight="medium">{p.n}</text>
          <caption color="#AABDCB">{p.s}</caption>
        </box>
        <title color="#13EBA0">{p.v}</title>
        <icon name="ellipsis-vertical" color="#AABDCB"/>
      </row>
      {#if i<2}<divider color="#30404A"/>{/if}
    {/each}
  </box>
  <grid columns={2}>
    <grid-item><box background="#104039" border={{size:1,color:"#13EBA0"}} radius="lg" padding={3} align="center"><text color="#13EBA0"><icon name="plus" inline={true}/> Добавить стратегию</text></box></grid-item>
    <grid-item><box background="#321F26" border={{size:1,color:"#F17676"}} radius="lg" padding={3} align="center"><text color="#F17676"><icon name="square" inline={true}/> Остановить</text></box></grid-item>
  </grid>
</box>
<caption>Новый концепт расширенной визуализации исследовательского процесса. Все данные демонстрационные.</caption>

## 13. Порядок реализации

Не рекомендую поручать Codex одновременно реализовать все перечисленные алгоритмы без промежуточных проверок. Существует риск снова получить большое количество программных компонентов, которые формально присутствуют, но не работают совместно.

| Этап | Задача | Приоритет |
|---|---|---|
| 1 | Исправление и проверка тестового тракта | P0 |
| 2 | Удаление обязательных лимитов проб и времени | P0 |
| 3 | Достоверные измерения и контрольные стратегии | P0 |
| 4 | Многоуровневый отбор | P0 |
| 5 | Накопительная база знаний | P0 |
| 6 | Эволюционный поиск и адаптивные мутации | P0 |
| 7 | Параллельные Workers | P1 |
| 8 | Статистическое подтверждение результата | P0 |
| 9 | Выход из локального оптимума | P1 |
| 10 | Визуализация и объяснение решений | P1 |

Для оценки самого оптимизатора нужно сравнивать его с предыдущей версией и обычным случайным поиском при одинаковых сетевых условиях и времени работы. Основные показатели — время до достижения цели, количество необходимых проб, качество лучшей подтверждённой стратегии и число ошибочно отсеянных перспективных кандидатов.

---

## Итоговая концепция Adaptive Engine

<box border radius="lg" padding={3} gap={2}>
  {#each [{n:"Автономность",d:"Два необязательных пользовательских ограничения."},{n:"Параллельность",d:"Адаптивное количество независимых тестовых экземпляров."},{n:"Эволюция",d:"Мутации, скрещивание, отбор и исследование новых направлений."},{n:"Самообучение",d:"Накопление контекстных знаний о параметрах и их комбинациях."},{n:"Достоверность",d:"Контрольные измерения, статистическая оценка и независимое подтверждение."},{n:"Эффективность",d:"Многоуровневый отбор и защита перспективных кандидатов."},{n:"Прозрачность",d:"Объяснение действий алгоритма и визуализация прогресса."},{n:"Непрерывность",d:"Сохранение состояния, возобновление работы и перенос накопленного опыта."}] as t}
    <row align="start">
      <icon name="check-circle" color="success" size="lg"/>
      <box flex={1} gap={1}>
        **{t.n}**
        <caption>{t.d}</caption>
      </box>
    </row>
  {/each}
</box>

Всё это технически реализуемо локально, без облачных вычислений, тяжёлых нейросетей, платных API и обязательного root-доступа. Однако возможность стабильной работы нескольких экземпляров существующего нативного ядра и реальная эффективность параллелизма требуют экспериментальной проверки на твоём HUAWEI.

Самым ценным нововведением считаю сочетание **накопительной базы знаний, многоуровневого отбора и контроля достоверности**. Параллельность позволит быстрее выполнять исследования, а эти три механизма — получать более качественные результаты за то же время.

**NE-R4-007:** два необязательных ограничения фиксируем как обязательное требование. Остальную архитектуру, пропорции генерации, параметры отбора и новый экран пока рассматриваем как предложенную концепцию для мозгового штурма, а не окончательно утверждённое ТЗ.
````

---

# Часть C. Историческая исследовательская база ByeByeDPI

Полный текст `ByeByeDPI_Work_2026-12-05.md`, включая точные команды, матрицы V0/V1, данные практических тестов и ограничения методики. Срез на 05.12.2026. Старые инструкции запуска тестов и статусы являются историческими, не текущей очередью задач R4.

# ByeByeDPI — передача исследования в ChatGPT Work

**Срез на 5 декабря 2026 г. | Версия 1.0 | Язык работы: русский**

Этот файл — самодостаточная рабочая база для продолжения, а не новая серия тестов. Содержит конфигурации, результаты, экспериментальные ограничения, исходные числовые данные и дальнейший план. Исходные MP4 и скриншоты не вложены; при необходимости пользователь предоставит их отдельно. Сетевые тесты выполняются на устройстве пользователя; Work обрабатывает данные и предлагает следующий эксперимент.

## 0. Инструкция новому чату Work

Прочитай файл целиком. Продолжай с контрольного повторного теста P3 и эксперимента P5 по новому стандарту записи экрана. Не повторяй пройденные этапы без конкретной причины. Не считай P3 окончательным победителем и не выдавай гипотезы за подтверждённые механизмы фильтрации. Приоритет — отсутствие остановок при 2160p60, а не оценка доступности доменов или кратковременные пики скорости. Попроси пользователя указать применённую стратегию, если она не названа при загрузке новой записи. Не запрашивай повторно уже известные модель устройства, ссылку на видео, список ASARTA и результаты прошлых тестов. Обновляй сводную таблицу после каждого опыта, сохраняй неизменяемые исходные замеры и версии стратегий. Не обещай автономно переключать настройки на планшете. Если Work не видит исходный файл, не утверждай, что он обработан.

**Ближайшая задача:** принять две примерно минутные MP4-записи P3 и P5, извлечь статистику с шагом 2 с, сравнить время остановок, буфер и скорость. P4 уже записана, но её команда была предположена по предыдущему шагу — при необходимости подтвердить, что использовалась именно P4. Затем решить, нужны ли P6/P7 и контрольные проверки транспорта.

## 1. Цель, устройство и среда

- Операторы: ASARTA — Wi-Fi; T2 (Т2) — мобильный интернет. До текущего момента данные имеются только для ASARTA. Для T2 сначала провести независимый базовый тест; не переносить автоматически выводы ASARTA.
- Цель: стабильная работа YouTube без вынужденного снижения качества, по возможности без потери скорости; Telegram — отдельное направление; в дальнейшем возможна единая стратегия, только если она реально лучше раздельных.
- Устройство: HUAWEI MatePad Air, DBY2-L09; в диагностике SoC QTI:SM8350 (Snapdragon 888), Android 12 / SDK 31, сборка `12.HUAWEIDBY2-L09.104.2.0.236C10`.
- ByeByeDPI (BBD), пакет на скриншоте `io.github.romanvht.byedpi`. Точная версия приложения и движка не зафиксирована. При необходимости проверить прежде, чем вводить новые флаги.
- YouTube Morphe: `app.morphe.android.youtube`, версия `21.20.405`, плеер `ANDROID_EXOPLAYER_V2` (exo2), подмена клиента `VISIONOS_1_03` / `visionOS 1.03`. Видеоформат 337 VP9 3840×2160@60, в журнале качество 2160p60 HDR. Аудио Opus 251 (P1) и 249 (P2/P3/P4). Viewport на скриншотах 2800×1575. Скорость воспроизведения 1×.
- Эталонный ролик для всех тестов: https://youtu.be/CUcy1-HndSo (ID `CUcy1-HndSo`). Не менять видео, разрешение, клиент, начальную позицию, режим записи между сравниваемыми прогонами. Точную исходную позицию прошлых тестов не записали; для будущих задать 0:00 или другой один фиксированный отрезок.
- Пользователь предпочитает простое выполнение на планшете; ноутбук/ADB возможны, если это существенно выгоднее.

## 2. Протокол встроенного теста BBD

Изначально пользователь прислал экран: ожидание 1, запросов к домену 3, параллельность 20, таймаут 5, SNI `google.com`. Для последующих серий рекомендовано снизить параллельность до 8; фактическое значение в каждом старом логе отдельно не подтверждено.

Текущий согласованный стандарт ASARTA: ожидание между проверками 1; запросов к домену 3; максимум параллельных запросов 8; таймаут ответа 5; SNI фейковых пакетов `google.com`; свой список стратегий включён; только список YouTube ASARTA. Одна строка = одна стратегия. Не добавлять подписи к командам внутри вставляемого блока.

### 2.1. Итоговый список YouTube ASARTA (18 доменов)

11 Core + 7 Video (manifest и 6 CDN), максимум 54/54. Не менять между сериями. Доступность CDN по HTTP-тесту не означает достаточную скорость скачивания видео.

```text
youtube.com
www.youtube.com
m.youtube.com
youtu.be
youtubei.googleapis.com
jnn-pa.googleapis.com
signaler-pa.youtube.com
i.ytimg.com
i9.ytimg.com
yt3.ggpht.com
yt3.googleusercontent.com
manifest.googlevideo.com
rr1---sn-4axm-n8vs.googlevideo.com
rr1---sn-gvnuxaxjvh-o8ge.googlevideo.com
rr1---sn-ug5onuxaxjvh-p3ul.googlevideo.com
rr4---sn-q4flrnsl.googlevideo.com
rr1---sn-8ph2xajvh-5xge.googlevideo.com
rr4---sn-jvhnu5g-c35d.googlevideo.com
```

### 2.2. Временно исключённые CDN (4)

Ни одного успеха в первичной серии (81 запрос на домен) и V1 (39 на домен): 0/120 каждый. Причина неизвестна: устаревшие CDN, маршрутизация, способ теста или фильтрация. Не объявлять окончательно заблокированными. При необходимости исследовать отдельной серией с актуальным CDN из реального воспроизведения.

```text
rr14---sn-n8v7kn7r.googlevideo.com
rr16---sn-axq7sn76.googlevideo.com
rr2---sn-hgn7ynek.googlevideo.com
rr1---sn-xguxaxjvh-gufl.googlevideo.com
```

### 2.3. Telegram Core (9 доменов, отдельная серия)

```text
t.me
telegra.ph
telesco.pe
telegram.org
web.telegram.org
webk.telegram.org
api.telegram.org
cdn.telegram.org
comments.telegram.org
```

В первичной серии ASARTA — 0/729. Встроенный HTTP-тест не проверяет нативное MTProto-соединение. Для оптимизации YouTube Telegram отключён. Первичный тест T2 планируется на исходном общем наборе 31 домен (Core + Video + 4 исключённых CDN + 9 Telegram), если нужна сопоставимость с V0 ASARTA. После базового сравнения разделять задачи. Не выдавать гипотезу о блокировке IP/MTProto за факт.

## 3. История встроенных тестов и выводы

V0: 27 стратегий × 31 домен × 3 = 2511 запросов, лидер №14 51/93 (Core 30/33, Video 21/33, Telegram 0/27). Все стратегии включали `-a1`. Четыре стратегии с нулевым результатом. 6 стратегий набрали ≥45.

V1: 13 × 22 × 3 = 858 запросов; 438 успешных. Две лучшие 54/66. Удаление `-d1` из лидера снизило балл до 3/66. Удаление только `-a1` ничего не изменило в HTTP-тесте. Плотность и позиции split значимы; больше аргументов не всегда лучше. Добавление `-r1+s`, замена части split на disorder, добавление 40/50 и `-a3` дали 51/66 вместо 54/66; разница в одном домене `i9.ytimg.com`, не доказательство причинности.

V2: 11 × 16 × 3 = 528 запросов, 306 успешных. Ошибочно оставлены 4 неработавших CDN, отсутствовали 6 работающих. Поэтому не сопоставлять балл с V1. `i.ytimg.com` и `i9.ytimg.com` — 0/33 каждый. Удаление `-s15+s` лишило доступа к `signaler-pa.youtube.com`, остальные одиночные удаления не ухудшили балл.

V2.1: 9 × 18 × 3 = 486 запросов, 448 успешных. Корректная выборка. Лидер 52/54 без `-s30+s` (включая 1/3 у `i9.ytimg.com`), контроль 51/54. Видеогруппа 21/21 у большинства вариантов. Суммарно V0–V2.1: 60 конфигураций/прогонов, 4383 запроса. Суммарный балл по разным доменным выборкам не является сопоставимой метрикой.

**Интерпретация:**
- `-d1` (начальный Disorder) — наиболее выраженный эффект при одиночном исключении в V1; в одиночку недостаточен.
- `-s1+s` — при удалении в V2.1 три недоответа видеогруппы (manifest и два CDN).
- `-s15+s` — дважды наблюдалось ухудшение `signaler-pa.youtube.com` при удалении.
- `-s20+s` — в V2.1 два CDN стали недоступными при удалении. Сохранять до повторной проверки.
- `-s3+s`, `-s6+s`, `-s9+s`, `-s12+s` — по отдельности их удаление не ухудшило V2.1, совместная избыточность не доказана.
- `-s30+s` — исключение не ухудшило CDN в V2.1, но P3 с ним субъективно лучше P2. Не удалять автоматически в практических тестах.
- `-a` — число фейковых UDP-пакетов по ранее использованной документации ByeDPI. В HTTP-тесте преимуществ `-a1` не видно; P2 субъективно лучше P1. QUIC не подтверждён, причинная связь не установлена. Для точной семантики/ограничений сверить движок BBD.
- TCP Fake (`-f`), OOB (`-o`), Disorder+OOB (`-q`), TLS record split (`-r`), адаптивные переключения (`-A`) не показали явного преимущества в изученных комбинациях. Не обобщать на все стратегии. TTL отдельно не исследован.
- Параметры `+s` относятся к позиции SNI по ранее использованной документации. Сохранены исходные команды; совместимость новых аргументов проверять по версии движка.
- `i9.ytimg.com` нестабилен: V1 лидер 3/3, V2 0/3, V2.1 0/3 за исключением лидера 1/3. Оставить наблюдаемым, не оптимизировать за счёт видеопотока.

### 3.1. V2 — точные конфигурации и оценки (ошибочная выборка)

| ID | Команда | Балл /48 |
| --- | --- | --- |
| V2.00 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 |
| V2.01 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1` | 30 |
| V2.02 | `-d1` | 9 |
| V2.03 | `-d1 -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 |
| V2.04 | `-d1 -s1+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 |
| V2.05 | `-d1 -s1+s -s3+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 |
| V2.06 | `-d1 -s1+s -s3+s -s6+s -s12+s -s15+s -s20+s -s30+s` | 30 |
| V2.07 | `-d1 -s1+s -s3+s -s6+s -s9+s -s15+s -s20+s -s30+s` | 30 |
| V2.08 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s20+s -s30+s` | 27 |
| V2.09 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s30+s` | 30 |
| V2.10 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s` | 30 |

Все 4 исключённых CDN и оба домена миниатюр — 0/3 у каждого варианта. Только `-d1`: 3/3 у `yt3.ggpht.com`, `jnn-pa.googleapis.com`, `yt3.googleusercontent.com`; остальные 0/3. Без `-s15+s` также 0/3 у signaler; остальные домены, кроме шести общих провалов, 3/3. У всех прочих V2 3/3 у десяти оставшихся доменов (включая manifest).

### 3.2. V2.1 — точные конфигурации и оценки

| ID | Команда | Core /33 | Video /21 | Балл /54 |
| --- | --- | --- | --- | --- |
| V2.1.00 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 | 21 | 51 |
| V2.1.01 | `-d1 -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 | 18 | 48 |
| V2.1.02 | `-d1 -s1+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 | 21 | 51 |
| V2.1.03 | `-d1 -s1+s -s3+s -s9+s -s12+s -s15+s -s20+s -s30+s` | 30 | 21 | 51 |
| V2.1.04 | `-d1 -s1+s -s3+s -s6+s -s12+s -s15+s -s20+s -s30+s` | 30 | 21 | 51 |
| V2.1.05 | `-d1 -s1+s -s3+s -s6+s -s9+s -s15+s -s20+s -s30+s` | 30 | 21 | 51 |
| V2.1.06 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s20+s -s30+s` | 27 | 21 | 48 |
| V2.1.07 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s30+s` | 30 | 15 | 45 |
| V2.1.08 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s` | 31 | 21 | 52 |

Детализация: во всех V2.1 `i9.ytimg.com` = 0/3, кроме V2.1.08 (1/3). Все остальные домены — 3/3, за следующими исключениями: V2.1.01 — manifest, rr1---sn-ug5onuxaxjvh-p3ul и rr4---sn-q4flrnsl = 2/3 каждый; V2.1.06 — signaler = 0/3; V2.1.07 — rr1---sn-4axm-n8vs и rr4---sn-q4flrnsl = 0/3 каждый. Этого описания достаточно для восстановления всех 486 результатов по доменам.

### 3.3. V3 — подготовлен, НЕ протестирован, отложен

Комбинированное исключение аргументов. 8 стратегий, 18 доменов, 432 запроса. Цель — проверить, достаточны ли `-d1 -s1+s -s15+s -s20+s` и несколько дополнительных позиций. Не запускать до нахождения стабильного варианта по реальному видео. При возобновлении согласовать UDP и `-s30+s` с результатами P-серии; ниже исторический список, не новая рекомендация.

```text
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s
-d1 -s1+s -s15+s -s20+s
-d1 -s1+s -s3+s -s15+s -s20+s
-d1 -s1+s -s6+s -s15+s -s20+s
-d1 -s1+s -s9+s -s15+s -s20+s
-d1 -s1+s -s12+s -s15+s -s20+s
-d1 -s1+s -s3+s -s9+s -s15+s -s20+s
-d1 -s1+s -s6+s -s12+s -s15+s -s20+s
```

## 4. Практическая серия P — текущий приоритет

Все варианты для ASARTA. P3–P7 используют полную TCP-конфигурацию, P1/P2 — сокращённую. P4–P6 ранее планировались на P2, но после субъективно лучшего P3 план изменён. Ниже только актуальные команды. P4 пока условно идентифицирован по очередности.

| ID | Точная команда | Статус |
| --- | --- | --- |
| P1 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s` | Проверена вручную, остановки по 5–7 с |
| P2 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -a1` | Проверена вручную, лучше P1, но остановки есть |
| P3 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1` | Проверена вручную, субъективно лучшая; нужна запись |
| P4 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a2` | Запись 63,68 с, не прошла; подтвердить команду |
| P5 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a3` | Следующая новая проверка |
| P6 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a5` | Резерв |
| P7 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s` | Контроль без UDP Fake |

### 4.1. Сводные результаты P1–P4

| Показатель | P1 | P2 | P3 | P4* |
| --- | ---: | ---: | ---: | ---: |
| Замеров | 2 | 7 | 17 | 32 |
| Метод | ручной | ручной | ручной | запись/2 с |
| Средний буфер по замерам, с | 3,2745 | 7,92 | 6,7882 | 2,5911 |
| Медиана буфера, с | 3,2745 | 8,54 | 6,30 | 0,262 |
| Мин. буфер, с | 0,809 | 5,07 | 0,770 | 0,162 |
| Макс. буфер, с | 5,74 | 11,1 | 10,8 | 10,1 |
| Макс. наблюдавшаяся скорость, Мбит/с | 0 в двух замерах | 55,1 | 63,8 | 57,5 |
| Последний счётчик кадров (пропущено/всего) | 0/1036 | 0/3264 | 0/4019 | 0/1819 |
| Остановки | да, 5–7 с | да | да | около 31 с и повторная в конце |

*P4 — предполагаемая команда. Данные не позволяют установить истинный максимум скорости или среднюю пропускную способность. Ручные скриншоты сделаны нерегулярно, в разных местах ролика/сессиях; их средние нельзя напрямую сравнивать с равномерным рядом P4. Все стратегии пока не прошли критерий стабильного 4K60. Отсутствие пропусков кадров в выборке говорит, что проблемы декодирования в этих замерах не наблюдались, но не исключает нагрузку устройства в других условиях. Нулевой Bandwidth между загрузками сегментов может быть нормальным; нулевая скорость вместе с неподвижным счётчиком кадров и истощённым буфером/индикатором загрузки — более сильный признак остановки.

Наблюдения пользователя: P1 периодически останавливается на 5–7 секунд; P2 могла загружать более 10 секунд, но иногда тормозила; P3 субъективно лучше, могла загружать/воспроизводить подряд более 15 секунд. Это не означает буфер 15 с: максимум по снимкам 10,8 с. P3 на 8-м снимке явно показывает индикатор загрузки и буфер 0,770 с. P3 также показывала уведомление о таймауте SponsorBlock.

### 4.2. Исходные замеры P1–P3

Порядок — порядок предоставленных скриншотов, а не регулярное время. Не придумывать временные метки. Формат CSV с точкой в дробях; `bandwidth_mbps` — мгновенное значение на экране, `frames_total` — накопленный счётчик в конкретной сессии.

```csv
strategy,sample,bandwidth_mbps,readahead_s,frames_dropped,frames_total
P1,1,0,0.809,0,861
P1,2,0,5.74,0,1036
P2,1,0,9.12,0,1017
P2,2,0,6.09,0,1716
P2,3,10.1,5.07,0,2359
P2,4,0,8.54,0,2722
P2,5,0,11.1,0,2903
P2,6,0,9.67,0,3023
P2,7,55.1,5.85,0,3264
P3,1,0,8.68,0,601
P3,2,0,10.8,0,782
P3,3,51.4,10,0,842
P3,4,43.7,6.3,0,1144
P3,5,0,3.82,0,1500
P3,6,0,5.84,0,1791
P3,7,25.4,4.87,0,1851
P3,8,0,0.77,0,2502
P3,9,53.7,5.72,0,2608
P3,10,9.09,5.05,0,3055
P3,11,41.4,6.09,0,3235
P3,12,0,6.67,0,3356
P3,13,0,7.06,0,3416
P3,14,0,8.11,0,3477
P3,15,0,9.29,0,3657
P3,16,45.5,10.1,0,3717
P3,17,63.8,6.23,0,4019
```

### 4.3. P4 — первая автоматизированная выборка из записи экрана

Исходный файл: `SVID_20261205_191448_1.mp4`, 76 740 234 байта, 63,677789 с, 1280×840, номинально 60 FPS (метаданные повторно проверены ffprobe при подготовке файла). Выборка 0–62 с с шагом 2 с, 32 точки. На отрезке примерно 10–41 с счётчик кадров не растёт, буфер 0,262 с; около 31 с остановки. К концу ещё одна остановка (буфер 0,162 с на 60 и 62 с), точное время возобновления неизвестно. Примерно половина записи занята только основной остановкой. Не считать долю буферизации точной до проверки границ события; конец записи цензурирует вторую остановку. Последний счётчик 0/1819. Таблица ниже — перенос ранее извлечённой из видео выборки, не повторная независимая расшифровка всех 32 кадров.

```csv
time_s,bandwidth_mbps,readahead_s
0,0,3.61
2,57.5,5.39
4,0,5.3
6,0,3.29
8,0,1.28
10,0,0.262
12,0,0.262
14,0,0.262
16,0,0.262
18,0,0.262
20,0,0.262
22,0,0.262
24,0,0.262
26,0,0.262
28,0,0.262
30,0,0.262
32,0,0.262
34,0,0.262
36,0,0.262
38,0,0.262
40,0,0.262
42,0,6.03
44,35.9,5.75
46,0,7.74
48,0,9.56
50,0,10.1
52,0,8.1
54,0,6.1
56,0,4.08
58,23.1,2.07
60,0,0.162
62,0,0.162
```

## 5. Журнал Morphe: проверен, не пригоден для непрерывных замеров

Файл `Вставленный текст(1).txt` — экспорт отладки, около 904 КБ, 3108 строк по предыдущему анализу. В нём нет регулярных значений Bandwidth/Readahead/frames, временных меток событий и длительности буферизации. Есть информация о клиенте, качестве, запросах и таймаутах. Примеры: `StreamingDataRequest: video: CUcy1-HndSo took: 296ms`, клиент `VISIONOS_1_03`; `VideoInformation: Current quality changed to: 2160p60 HDR`; `ReturnYouTubeDislikeAPI` и `SBRequester` — `Read timed out`. 296 мс — получение информации о потоке, не загрузка видео. Таймауты дополнительных сервисов не доказывают причину остановок.

Настройки: Morphe → Прочие → Отладка. Встроенный экспорт доступен. «Журнал буфера протоколов» — protobuf, не видеобуфер. Для штатных измерений отключить журналы отладки, protobuf и трассировку стека; остальные настройки не менять. Экспортировать только при диагностической необходимости, удаляя токены, персональные идентификаторы и другие секреты. Не включать в рабочую базу сырой отладочный журнал целиком.

## 6. Новый стандарт практического тестирования (утверждён)

1. Подключить только Wi-Fi ASARTA (исключить незаметное переключение на T2). Активировать выбранную команду в BBD, перезапустить BBD и Morphe одинаковым способом. Не менять дополнительные настройки между прогонами.
2. Открыть эталонный ролик, вручную установить 2160p60 HDR, 1×. Включить статистику для сисадминов. В Morphe она содержит Bandwidth, Readahead и Dropped frames.
3. Записывать экран штатной функцией HUAWEI. Сохранить одинаковые параметры (1280×840 и номинально 60 FPS как у первой записи, если доступно; микрофон выключен). Для точного теста начинать запись в один и тот же момент относительно запуска видео; отделять стартовую задержку от последующей буферизации. Не перематывать, не ставить паузу вручную, не оставлять сторонние загрузки. Указать случаи ручной паузы/перемотки, если были.
4. Первичный тест — 60 с записи, финальный — 180 с. Если запись завершилась в остановке, фиксировать это как незавершённое событие. После основных прогонов можно провести отдельный тест перемотки на фиксированную позицию.
5. Отправить MP4 с ID стратегии и, если возможно, назвать файл `ASARTA_P3_run01.mp4` и т. п. Желательно указать стартовую позицию ролика, дату/время, изменения сети и настройки. Никаких ручных скриншотов в большом количестве не требуется.
6. Work: прочитать видео метаданные; извлечь кадры с регулярным шагом 2 с (60 с ≈ 30 замеров, 180 с ≈ 90); анализировать только область панели статистики, сохранить временные метки. Если цифры не читаются — помечать пропуски как NA, не подставлять нули. Для определения границ остановок извлекать дополнительные кадры вокруг события, если нужно.
7. Отдельно оценить реальные остановки по индикатору загрузки, неподвижному счётчику кадров и низкому буферу (сравнить соседние кадры); не считать каждый ноль Bandwidth остановкой. Не путать неподвижную сцену, паузу пользователя, смену сессии, проблемы записи и сетевую буферизацию. Сохранять неопределённые события с флагом confidence/notes.

### 6.1. Критерии выбора

Главный — суммарное время остановок после старта и его доля от наблюдаемого времени (rebuffer ratio = сумма секунд остановок / длительность наблюдения × 100%; стартовую задержку и ручные паузы учитывать отдельно с явно указанным знаменателем). Затем число остановок, максимальная длительность, скорость старта, минимум/медиана/среднее буфера по равномерным замерам, восстановление после перемотки, стабильное разрешение и пропуски кадров. Буфер 15–30 с — лишь желательный ориентир, не обязательный критерий плеера; отсутствие остановок важнее. Пиковый Bandwidth — вспомогательная метрика. Среднее мгновенных показаний Bandwidth не равно истинной скорости скачивания: не измерен объём загруженных байтов за интервал.

Для финалистов — минимум два-три повтора по 180 с, желательно чередовать варианты A/B/A или рандомизировать порядок, использовать один участок видео, одинаковую запись экрана, проверять разные моменты нагрузки сети. Учитывать смену CDN/аудиоформата/клиента/сетевого транспорта и кеширование. Запись экрана создаёт дополнительную нагрузку; финального победителя проверить также без записи. Стабильность на одном ролике не гарантирует универсальную стабильность.

### 6.2. Ближайшие действия (не начинать V3 автоматически)

**P3 — контрольный повтор с записью:**
```text
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1
```

**P5 — следующий опыт:**
```text
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a3
```

Два отдельных прогона по ~60 с. P4 с `-a2` имела длительный stall; не продолжать бесконечный перебор по UDP без доказанной пользы. Если P5 хуже/не лучше P3, сравнить P7 (без `-a`) с P3 при одинаковых условиях; P6 — только если есть смысл по результатам. Если выигрыша нет, проверить фактический транспорт TCP/QUIC и состояние сети, клиент Morphe, реальный CDN, базовую пропускную способность Wi-Fi. Базовый тест без BBD (если видео вообще открывается) и тест 1440p60 — полезные диагностические контроли, не замена цели 4K60. Никакой гарантии отсутствия потерь скорости пока нет.

## 7. План автоматизации в Work — BBD Performance Analyzer

Не создан: ранее обсуждался концепт. Реализовать при необходимости, начав с минимального рабочего анализа MP4. Использовать локальную обработку файлов (ffprobe/ffmpeg или OpenCV); извлечь область верхнего левого угла панели, увеличить без потери читаемости, распознать/проверить цифры. Сначала использовать доступное визуальное чтение и ручную верификацию спорных значений; если автоматическое распознавание необходимо, проверить его на выборке с известными данными P4, не считать ошибки распознавания реальными сетевыми событиями. Не предполагать, что ADB logcat содержит телеметрию плеера: это не подтверждено. ADB — резервный вариант автоматизированных скриншотов с ПК без root, если видеозаписи неудобны.

Предлагаемая структура рабочего пространства (логические файлы/папки, не обязательно отдельные проекты): `README.md` (этот документ), `strategies.csv` (ID, версия, оператор, аргументы, статус), `runs.csv` (run_id, strategy_id, carrier, video_id, start_position, duration, resolution, codec, client, transport_if_known, recording_settings, stall_count, stall_seconds, startup_seconds, notes), `samples.csv` (run_id, time_s, bandwidth_mbps, readahead_s, frames_dropped, frames_total, playback_state, confidence, notes), `events.csv` (run_id, start_s, end_s, event_type, censored, confidence), `raw/` (исходники), `reports/` (графики и сравнения), `analyzer/` (скрипты). Вести версионность и не перезаписывать сырые данные. В каждом отчёте отделять измерения, выводы и неизвестное.

## 8. Очередность оставшихся этапов

| Этап | Статус / следующий критерий |
| --- | --- |
| ASARTA V0, V1, V2, V2.1 | Завершены; доступность, не скорость |
| P1–P4 | Проверены; все с остановками; P4 требует подтверждения команды |
| P3 повтор / P5 | Следующие записи, одинаковый протокол |
| P6/P7 и транспорт | По результатам, без лишних экспериментов |
| V3 / оптимизация split | Отложена до стабильного реального видео |
| Финальная ASARTA | Не определена; повторные тесты, 4K60, перемотка, контроль побочных эффектов |
| T2 | Не начата; первоначальный тест, затем собственная практическая серия |
| Telegram | Не решён; отдельно проверить веб и нативный клиент/MTProto, не смешивать метрики |
| Универсальная стратегия | Только если испытания подтверждают работу на обоих операторах и сервисах |

## 9. Источники и оговорки

- V0: исходный TXT `cf269091-6298-491e-9fdd-b29bac8e2f51.txt`; V1: `Вставленный текст.txt`. Оба заново прочитаны программно, баллы пересчитаны. Ниже включены все команды и полные результаты в компактном формате, так что повторная загрузка этих TXT не обязательна.
- V2 и V2.1: данные, вставленные пользователем в переписку; перенесены в раздел 3 с точным описанием отклонений.
- P1–P3: значения из предыдущего анализа предоставленных скриншотов; P4: значения из предыдущего анализа MP4, метаданные MP4 проверены повторно. Все средние/медианы пересчитаны по приведённым числам. Не заявляется независимая повторная расшифровка каждого изображения.
- Отладочный журнал Morphe: предыдущий анализ экспортированного текста; для текущей работы достаточны результаты раздела 5, приватный сырой лог не вложен.
- Справочные ссылки, использованные ранее: https://github.com/hufrea/byedpi и https://github.com/hufrea/byedpi/blob/main/main.c ; справка статистики YouTube https://support.google.com/youtube/answer/7519898?hl=ru . Это ориентиры, не проверка свежей версии в момент составления файла. При новых технических утверждениях сверять актуальную документацию конкретного форка и версии.
- Не переносить в новый чат прежние формулировки «критически важен», «DPI ограничивает длительные соединения» или «UDP Fake доказанно помогает» как универсально доказанные. Это локальные наблюдения или гипотезы. В P4 оценка длительности остановки приблизительная. В P1–P3 не известны регулярные временные метки и общая длительность наблюдения.

## 10. Приложение — исходные результаты V0 и V1

Данные сохранены без избыточного повторения доменных имён. В каждой строке CSV `n/3` означает n успешных запросов из трёх; в матрице указано только n. Команды идут в исходном порядке. Core и Video рассчитаны по группам выше (включая исключённые CDN в Video для V0/V1).

### V0 — 27 стратегий; домены в порядке матрицы

1. `youtube.com`
2. `www.youtube.com`
3. `m.youtube.com`
4. `youtu.be`
5. `youtubei.googleapis.com`
6. `jnn-pa.googleapis.com`
7. `signaler-pa.youtube.com`
8. `i.ytimg.com`
9. `i9.ytimg.com`
10. `yt3.ggpht.com`
11. `yt3.googleusercontent.com`
12. `manifest.googlevideo.com`
13. `rr1---sn-4axm-n8vs.googlevideo.com`
14. `rr1---sn-gvnuxaxjvh-o8ge.googlevideo.com`
15. `rr1---sn-ug5onuxaxjvh-p3ul.googlevideo.com`
16. `rr4---sn-q4flrnsl.googlevideo.com`
17. `rr1---sn-8ph2xajvh-5xge.googlevideo.com`
18. `rr4---sn-jvhnu5g-c35d.googlevideo.com`
19. `rr14---sn-n8v7kn7r.googlevideo.com`
20. `rr16---sn-axq7sn76.googlevideo.com`
21. `rr2---sn-hgn7ynek.googlevideo.com`
22. `rr1---sn-xguxaxjvh-gufl.googlevideo.com`
23. `t.me`
24. `telegra.ph`
25. `telesco.pe`
26. `telegram.org`
27. `web.telegram.org`
28. `webk.telegram.org`
29. `api.telegram.org`
30. `cdn.telegram.org`
31. `comments.telegram.org`

#### V0 — команды (ID соответствует номеру строки)

```text
-f-200 -Qr -s3:5+sm -a1 -As -d1 -s4+sm -s8+sh -f-300 -d6+sh -a1 -At,r,s -o2 -f-30 -As -r5 -Mh -r6+sh -f-250 -s2:7+s -s3:6+sm -a1 -At,r,s -s3:5+sm -s6+s -s7:9+s -q30+sm -a1
-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1
-q2 -s2 -s3+s -r3 -s4 -r4 -s5+s -r5+s -s6 -s7+s -r8 -s9+s -Qr -Mh,d,r -a1 -At,r -s2+s -r2 -d2 -s3 -r3 -r4 -s4 -d5+s -r5 -d6 -s7+s -d7 -a1
-o1 -d1 -a1 -At,r,s -s1 -d1 -s5+s -s10+s -s15+s -s20+s -r1+s -S -a1 -As -s1 -d1 -s5+s -s10+s -s15+s -s20+s -S -a1
-n "google.com" -Qr -f-204 -s1:5+sm -a1 -As -d1 -s3+s -s5+s -q7 -a1 -As -o2 -f-43 -a1 -As -r5 -Mh -s1:5+s -s3:7+sm -a1
-n "google.com" -Qr -f-205 -a1 -As -s1:3+sm -a1 -As -s5:8+sm -a1 -As -d3 -q7 -o2 -f-43 -f-85 -f-165 -r5 -Mh -a1
-d1+s -s50+s -a1 -As -f20 -r2+s -a1 -At -d2 -s1+s -s5+s -s10+s -s15+s -s25+s -s35+s -s50+s -s60+s -a1
-o1 -a1 -At,r,s -f-1 -a1 -At,r,s -d1:11+sm -S -a1 -At,r,s -n "google.com" -Qr -f1 -d1:11+sm -s1:11+sm -S -a1
-d1 -s1 -q1 -a1 -Ar -s5 -o1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1
-f1+nme -t6 -a1 -As -n "google.com" -Qr -s1:6+sm -a1 -As -s5:12+sm -a1 -As -d3 -q7 -r6 -Mh -a1
-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1
-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1
-o1 -a1 -At,r,s -f-1 -a1 -Ar,s -o1 -a1 -At -r1+s -f-1 -t6 -a1
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1
-d1 -d3+s -s6+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,s -r3
-f1 -t5 -n "google.com" -q3+h -Qr -f2 -q1 -r1+s -t15 -q1 -o2 -a1
-n "google.com" -d2:5:2+h -f-3 -r2+sm -o2 -o50+s -r2+s -f-4 -a1
-f-1 -Qr -s1+sm -d3+s -s5+sm -o2 -a1 -As -r1+s -d8+s -a1
-r-1+s -o20+sm -s3:7+sm -d5:3+sm -f300+s -Qr -f-1 -a1
-o2 -O4 -s1 -q1 -a1 -Ar -s5 -o1+s -f1+s -r20+s -a1
-o1 -r-5+se -a1 -At,r,s -d1 -n "google.com" -Qr -f-1 -a1
--fake -1 --ttl 8 --split 1+s --disorder 3+s -a1
-n "google.com" -Qr -f6+nr -d2 -d11 -f9+hm -o3 -t7 -a1
-r5+s -s25+s -a1 -At,r,s -s50 -r5+s -s50+s -a1
-d1 -d3+s -s6+s -d9+s -s20+s -d25+s -s30+s -a1
-d9+s -q20+s -s25+s -t5 -a1 -At,r,s -r1+h -a1
-q1+s -s29+s -s30+s -s14+s -o5+s -f-1 -S -a1
```

#### V0 — полная матрица результатов

```csv
id,core,video,telegram,total,d01,d02,d03,d04,d05,d06,d07,d08,d09,d10,d11,d12,d13,d14,d15,d16,d17,d18,d19,d20,d21,d22,d23,d24,d25,d26,d27,d28,d29,d30,d31
1,15,7,0,22,0,0,0,0,0,3,3,0,3,3,3,3,2,0,0,2,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
2,30,20,0,50,3,3,3,3,3,3,3,0,3,3,3,3,3,3,3,3,3,2,0,0,0,0,0,0,0,0,0,0,0,0,0
3,27,0,0,27,3,3,3,3,3,3,0,0,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
4,24,2,0,26,2,2,2,2,2,3,2,0,3,3,3,2,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
5,30,1,0,31,3,3,3,3,3,3,0,3,3,3,3,1,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
6,9,0,0,9,0,0,0,0,0,3,0,3,1,1,1,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
7,18,0,0,18,0,0,0,0,3,3,0,3,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
8,23,2,0,25,2,2,2,2,0,3,0,3,3,3,3,2,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
9,12,0,0,12,0,0,0,0,0,3,0,3,0,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
10,12,0,0,12,0,0,0,0,0,3,0,3,0,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
11,30,19,0,49,3,3,3,3,3,3,3,3,0,3,3,3,2,2,3,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0
12,30,20,0,50,3,3,3,3,3,3,3,3,0,3,3,3,2,3,3,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0
13,12,0,0,12,0,0,0,0,0,3,0,3,0,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
14,30,21,0,51,3,3,3,3,3,3,3,3,0,3,3,3,3,3,3,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0
15,26,3,0,29,3,2,3,3,3,3,0,3,0,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
16,15,1,0,16,0,0,0,0,3,3,0,3,0,3,3,0,0,0,0,1,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
17,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
18,19,0,0,19,1,0,3,0,3,3,0,3,0,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
19,30,6,0,36,3,3,3,3,3,3,3,3,0,3,3,3,0,0,0,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
20,12,0,0,12,0,0,0,0,0,3,0,3,0,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
21,27,21,0,48,3,3,3,3,0,3,3,3,0,3,3,3,3,3,3,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0
22,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
23,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
24,30,6,0,36,3,3,3,3,3,3,3,3,0,3,3,3,0,0,0,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
25,27,18,0,45,3,3,3,3,3,3,0,3,0,3,3,0,3,3,3,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0
26,12,12,0,24,0,0,0,0,0,3,0,3,0,3,3,0,3,0,0,3,3,3,0,0,0,0,0,0,0,0,0,0,0,0,0
27,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
```

### V1 — 13 стратегий; домены в порядке матрицы

1. `youtube.com`
2. `www.youtube.com`
3. `m.youtube.com`
4. `youtu.be`
5. `youtubei.googleapis.com`
6. `jnn-pa.googleapis.com`
7. `signaler-pa.youtube.com`
8. `i.ytimg.com`
9. `i9.ytimg.com`
10. `yt3.ggpht.com`
11. `yt3.googleusercontent.com`
12. `manifest.googlevideo.com`
13. `rr1---sn-4axm-n8vs.googlevideo.com`
14. `rr1---sn-gvnuxaxjvh-o8ge.googlevideo.com`
15. `rr1---sn-ug5onuxaxjvh-p3ul.googlevideo.com`
16. `rr4---sn-q4flrnsl.googlevideo.com`
17. `rr1---sn-8ph2xajvh-5xge.googlevideo.com`
18. `rr4---sn-jvhnu5g-c35d.googlevideo.com`
19. `rr14---sn-n8v7kn7r.googlevideo.com`
20. `rr16---sn-axq7sn76.googlevideo.com`
21. `rr2---sn-hgn7ynek.googlevideo.com`
22. `rr1---sn-xguxaxjvh-gufl.googlevideo.com`

#### V1 — команды (ID соответствует номеру строки)

```text
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s
-s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1
-s1+s -a1
-d1 -s1+s -a1
-d1 -s1+s -s6+s -s12+s -s20+s -a1
-d1 -s1+s -s2+s -s3+s -s4+s -s5+s -s6+s -s8+s -s10+s -s15+s -s20+s -s30+s -a1
-d1 -s0+sm -a1
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -r1+s -a1
-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -s30+s -a1
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -s40+s -s50+s -a1
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a3
-a0
```

#### V1 — полная матрица результатов

```csv
id,core,video,telegram,total,d01,d02,d03,d04,d05,d06,d07,d08,d09,d10,d11,d12,d13,d14,d15,d16,d17,d18,d19,d20,d21,d22
1,33,21,0,54,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,0,0,0,0
2,33,21,0,54,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,3,0,0,0,0
3,3,0,0,3,0,0,0,0,0,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
4,3,0,0,3,0,0,0,0,0,3,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
5,13,0,0,13,1,0,0,0,3,3,0,0,0,3,3,0,0,0,0,0,0,0,0,0,0,0
6,24,9,0,33,3,3,3,3,3,3,0,0,0,3,3,3,3,0,0,3,0,0,0,0,0,0
7,27,21,0,48,3,3,3,3,3,3,3,0,0,3,3,3,3,3,3,3,3,3,0,0,0,0
8,21,3,0,24,3,3,3,3,0,3,0,0,0,3,3,3,0,0,0,0,0,0,0,0,0,0
9,30,21,0,51,3,3,3,3,3,3,3,3,0,3,3,3,3,3,3,3,3,3,0,0,0,0
10,30,21,0,51,3,3,3,3,3,3,3,3,0,3,3,3,3,3,3,3,3,3,0,0,0,0
11,30,21,0,51,3,3,3,3,3,3,3,3,0,3,3,3,3,3,3,3,3,3,0,0,0,0
12,30,21,0,51,3,3,3,3,3,3,3,3,0,3,3,3,3,3,3,3,3,3,0,0,0,0
13,2,0,0,2,0,0,0,0,0,2,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0
```

## 11. Стартовое сообщение для нового Work-чата

> Используй приложенный файл как основную базу исследования ByeByeDPI. Прочитай его целиком, не повторяй старые тесты. Продолжи с раздела 6.2: обработай новые минутные записи P3 и P5, извлеки телеметрию через 2 секунды, оцени реальные остановки, обнови таблицу и предложи следующий контролируемый эксперимент. Сохраняй точные аргументы, версии и исходные измерения. Приоритет — стабильный YouTube 4K60 на ASARTA, затем T2 и отдельное исследование Telegram. При необходимости создай минимальный повторяемый анализатор и рабочие CSV. Не выдумывай отсутствующие замеры и не считай высокий балл BBD доказательством скорости.

Конец документа.


---

# Часть D. Читаемый визуальный эталон R3

Из `NetEvolve_UI_Reference_R3.html` получен полный текст; SHA-256 полученного файла совпал с хешем в A.3. Оригинальный HTML содержит 36 ключей экранов, включая галерею `references`. В этой базе весь CSS, структура оболочки, навигационный скрипт, названия, привязки, примечания и разметка каждого экрана сохранены в читаемом виде. Данные изображений заменены идентификаторами (см. D.5); для удобства чтения добавлены переносы строк. Это **не байтовая копия и не исполняемый визуальный эталон**. Для визуальной приёмки, проверки логотипа и исходных иллюстраций использовать именно оригинальный HTML с хешем ниже. Все числа в макете — демонстрационные. Более поздние правки R4 применяются по A.4–5.

## D.1. Индекс экранов

Индекс извлечён из объекта `screens` оригинального HTML, не заменяет официальный `SCREEN_MATRIX.tsv` из R3 ZIP. `references` — галерея, не обязательная вкладка приложения.

| Ключ | Заголовок | Родительская вкладка |
|---|---|---|
| `home` | NetEvolve | `home` |
| `folders` | Папки стратегий | `home` |
| `folderedit` | Редактор папки / стратегии | `home` |
| `actions` | Меню стратегии | `home` |
| `routing` | Маршрутизация | `home` |
| `profiles` | Сетевые профили | `home` |
| `analytics` | Аналитика соединения | `home` |
| `monitor` | Настройки мониторинга | `home` |
| `lab` | Лаборатория | `lab` |
| `create` | Создание стратегий | `lab` |
| `improve` | Улучшение стратегии | `lab` |
| `pro` | Профессиональные настройки | `lab` |
| `progress` | Исследование | `lab` |
| `test` | Тест стратегий | `lab` |
| `testsettings` | Профили тестирования | `lab` |
| `domains` | Списки доменов | `lab` |
| `domainedit` | Редактирование доменного списка | `lab` |
| `history` | История исследований | `lab` |
| `dns` | DNS Benchmark | `dns` |
| `dnsparams` | Домены и запросы | `dns` |
| `dnshistory` | История DNS Benchmark | `dns` |
| `white` | Белые списки | `white` |
| `whiteparams` | Ресурсы и параметры теста | `white` |
| `whitehistory` | История белых списков | `white` |
| `tools` | Инструменты | `tools` |
| `data` | Управление данными | `tools` |
| `retention` | Настройки хранения | `tools` |
| `cleanup` | Безопасная очистка | `tools` |
| `ping` | Измерение задержек | `tools` |
| `diagnostics` | Диагностика | `tools` |
| `vpn` | Управление VPN и прокси | `tools` |
| `licenses` | Исходный код и лицензии | `tools` |
| `settings` | Настройки | `home` |
| `theme` | Тема | `home` |
| `language` | Язык | `home` |
| `references` | Исходные эталоны | `home` |

## D.2. CSS — точные исходные стили

Переносы строк добавлены для поиска; значения свойств и селекторы взяты из оригинала.

```css
*{box-sizing:border-box}
body{margin:0;font:14px/1.45 system-ui,-apple-system,Arial,sans-serif;background:#e8edf2;color:#182632}
button,input,textarea{font:inherit}
button{cursor:pointer}
button:focus-visible,summary:focus-visible{outline:2px solid #21bdaa;outline-offset:2px}
h1,h2,h3,p{margin:0}
h3{font-size:15px;line-height:1.35;margin-bottom:5px}
small,.muted{color:var(--muted);font-size:12px}
small{display:block}
strong{font-size:23px;display:block;letter-spacing:-.03em}
b{font-weight:650}
code{font:12px/1.5 ui-monospace,monospace;overflow-wrap:anywhere;display:block;color:var(--muted)}
.shell{max-width:1440px;margin:auto;padding:20px}
.top{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:16px}
.top img{width:44px;height:44px;border-radius:12px}
.top h1{font-size:23px;letter-spacing:-.04em}
.top p{font-size:12px;color:#51636e}
.top button,.selector button{border:1px solid #c5d0da;background:white;color:#243b48;padding:7px 12px;border-radius:8px}
.top button.on,.selector button.on{background:#123d3a;color:white;border-color:#123d3a}
.controls{margin-left:auto;display:flex;gap:5px;flex-wrap:wrap}
.layout{display:grid;grid-template-columns:235px minmax(0,1fr);gap:18px;align-items:start}
.selector{display:grid;gap:5px;max-height:85vh;overflow:auto;position:sticky;top:15px}
.selector h4{font-size:11px;text-transform:uppercase;letter-spacing:.07em;color:#6b7981;margin:10px 0 2px}
.selector button{text-align:left;font-size:12px}
.preview{--bg:#0a151c;--panel:#152831;--sub:#10212a;--border:#30404a;--text:#f4f9fb;--muted:#aabdcB;--accent:#13eba0;--accentbg:#104039;--blue:#26c6ee;--warn:#e9b558;--danger:#f17676;--input:#0a151c;color:var(--text);background:var(--bg);border:1px solid var(--border);border-radius:20px;overflow:hidden;box-shadow:0 12px 30px #15293627;max-width:100%;margin:auto;min-width:0}
.preview.light{--bg:#eaf2ff;--panel:#f8fbff;--sub:#edf4fc;--border:#d2e0eb;--text:#102641;--muted:#526a80;--accent:#007d6c;--accentbg:#dbf7f3;--blue:#087b9e;--warn:#9d6c12;--danger:#ba3a50;--input:#eef4fb}
.preview.phone{max-width:420px}
.apphead{padding:15px 16px;display:flex;gap:10px;align-items:center;border-bottom:1px solid var(--border);background:var(--bg)}
.apphead img{width:30px;height:30px;border-radius:8px}
.apphead h2{font-size:19px;flex:1;letter-spacing:-.025em}
.ic{width:20px;height:20px;flex:none;vertical-align:middle}
.apphead .ic{width:22px;height:22px}
.iconbtn{background:transparent;color:var(--blue);border:0;padding:4px;display:inline-flex;align-items:center}
.content{padding:14px;min-height:520px;display:grid;gap:10px;align-content:start}
.card{background:var(--panel);border:1px solid var(--border);border-radius:13px;padding:13px;display:grid;gap:8px;min-width:0}
.item{width:100%;color:var(--text);display:flex;align-items:center;gap:10px;text-align:left;background:var(--panel);border:1px solid var(--border);border-radius:11px;padding:10px;min-width:0}
.item small{margin-top:2px}
.tileicon{width:36px;height:36px;display:inline-flex;align-items:center;justify-content:center;flex:none;background:var(--accentbg);color:var(--accent);border-radius:10px}
.grow{flex:1;min-width:0}
.trail{color:var(--muted);font-size:16px}
.line{display:flex;align-items:center;justify-content:space-between;gap:10px;min-width:0}
.line>*{min-width:0}
.line .ic{width:16px;height:16px}
.accent{color:var(--accent)}
.warn{color:var(--warn)}
.bad{color:var(--danger)}
.btn{display:inline-flex;align-items:center;justify-content:center;gap:6px;border:1px solid var(--border);background:var(--panel);color:var(--text);border-radius:9px;padding:9px 12px;min-height:39px;font-weight:600}
.btn .ic{width:16px;height:16px}
.primary{background:var(--accentbg);border-color:var(--accent);color:var(--accent)}
.light .primary{background:linear-gradient(100deg,#008f9d,#6758c5);color:white;border-color:transparent}
.danger{color:var(--danger);border-color:var(--danger);background:transparent}
.quiet{background:transparent;color:var(--blue);border-color:transparent;padding:5px}
.full{width:100%}
.chips{display:flex;flex-wrap:wrap;gap:5px;align-items:center}
.end{justify-content:flex-end}
.chip{font-size:12px;border:1px solid var(--border);color:var(--muted);background:var(--sub);padding:5px 8px;border-radius:7px;display:inline-flex;align-items:center;gap:4px}
.chip .ic{width:14px;height:14px}
.chip.selected,.chip:has(input:checked){color:var(--accent);background:var(--accentbg);border-color:var(--accent)}
.disabled{opacity:.45}
.seg{display:flex;gap:3px;background:var(--sub);padding:3px;border-radius:8px;flex-wrap:wrap}
.seg button{flex:1;min-width:0;font-size:12px;border:0;background:transparent;color:var(--muted);padding:8px;border-radius:6px}
.seg button.active{background:var(--accentbg);color:var(--accent)}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(96px,1fr));gap:7px}
.stat{gap:4px;min-width:0;text-align:left}
.stat .ic{color:var(--blue);width:18px;height:18px}
.stat strong{font-size:21px;color:var(--accent);white-space:nowrap}
.stat small{font-size:11px}
.gauges{display:grid;grid-template-columns:repeat(3,1fr);gap:5px}
.gauge{background:transparent;color:var(--text);border:0;text-align:center;padding:0;min-width:0}
.gauge svg{width:100%;max-width:126px;display:block;margin:auto}
.gauge svg path{fill:none;stroke-width:9;stroke-linecap:round}
.track{stroke:var(--border)}
.fill{stroke:var(--accent)}
.gauge text{font-size:19px;text-anchor:middle;fill:var(--text);font-weight:700}
.powerarea{position:relative;display:grid;place-items:center;padding:21px 0;isolation:isolate;min-height:150px}
.waves{position:absolute;inset:18px 0;width:100%;height:100px;z-index:-1;stroke:var(--blue);stroke-width:1;fill:none;opacity:.5}
.power{display:grid;place-items:center;align-content:center;gap:7px;width:132px;height:132px;border-radius:50%;border:2px solid var(--accent);background:radial-gradient(circle,#1c6156,#08342f 62%,#12dca3);color:#eafffa;box-shadow:0 0 0 6px #13eba014,0 0 24px #13eba048,inset 0 0 12px #13eba099}
.light .power{background:radial-gradient(circle at 30% 20%,#2edecf,#087caa 55%,#7356d4);border-color:#46dcca}
.power .ic{width:39px;height:39px}
.split{display:grid;grid-template-columns:1fr 1fr;gap:14px}
.split>div{display:grid;align-content:start;gap:9px}
.smart{max-width:650px;margin:auto;width:100%;display:grid;gap:10px}
.fourtiles{display:grid;grid-template-columns:repeat(4,1fr);gap:7px}
.fourtiles button{background:var(--panel);border:1px solid var(--border);border-radius:10px;color:var(--text);padding:12px 5px;display:grid;justify-items:center;gap:6px;font-size:12px}
.fourtiles .ic{color:var(--accent);width:24px;height:24px}
.bar{height:8px;background:var(--border);border-radius:8px;overflow:hidden;min-width:30px}
.bar i{display:block;background:linear-gradient(90deg,var(--blue),var(--accent));height:100%;border-radius:8px}
.field{display:grid;gap:4px}
.field input,input:not([type=checkbox]):not([type=radio]),textarea{width:100%;color:var(--text);background:var(--input);border:1px solid var(--border);border-radius:8px;padding:9px;min-width:0}
textarea{resize:vertical;font:12px/1.55 ui-monospace,monospace;min-height:66px}
.formgrid{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.choice{display:flex;align-items:center;gap:7px;padding:5px 0}
.choice input,.chip input{accent-color:var(--accent);width:15px;height:15px;margin:0}
hr{width:100%;border:0;border-top:1px solid var(--border);margin:3px 0}
details{background:var(--panel);border:1px solid var(--border);border-radius:9px;overflow:hidden}
summary{cursor:pointer;list-style:none;padding:10px;display:flex;align-items:center;justify-content:space-between;gap:8px;font-weight:600}
summary::-webkit-details-marker{display:none}
summary:after{content:'⌄';color:var(--muted);margin-left:auto}
details[open]>summary:after{content:'⌃'}
.detailbody{padding:10px;border-top:1px solid var(--border);display:grid;gap:8px;font-size:13px}
.dnsgrid{display:grid;grid-template-columns:minmax(205px,31%) minmax(0,1fr);gap:10px}
.dnsgrid>aside,.dnsgrid>div{display:grid;gap:8px;align-content:start}
.dnsgrid aside .card{padding:9px;gap:6px}
.dnsgrid aside h3{font-size:12px}
.dnsgrid aside details{border:0;background:var(--sub)}
.dnsgrid aside summary{padding:5px 7px;font-size:12px}
.dnsgrid aside .choice{padding:0}
.dnsgrid .stat strong{font-size:19px}
.dnsgrid .stats{grid-template-columns:1fr 1fr}
.dnsaxis,.dnsrow summary{display:grid;grid-template-columns:minmax(94px,1.1fr) minmax(70px,2fr) 32px 32px;gap:5px;align-items:center}
.dnsaxis{font-size:10px;color:var(--muted);padding:8px 0}
.dnsaxis>div{display:flex;justify-content:space-between}
.dnsrow{border:0;border-radius:0;border-bottom:1px solid var(--border)}
.dnsrow summary{padding:10px 0;font-size:12px}
.dnsrow summary:after{display:none}
.dnsrow small{font-size:10px}
.dnsrow svg{width:100%;height:42px}
.gridline,.gridlines path{stroke:var(--border);fill:none}
.dot{fill:var(--accent);opacity:.68}
.median{stroke:var(--text);stroke-width:2}
.p95{fill:var(--warn)}
.phoneparams{display:none}
.chart{width:100%;max-height:220px}
.gridlines text{font-size:10px;fill:var(--muted)}
.area{fill:var(--accent);opacity:.12}
.linegraph{fill:none;stroke:var(--accent);stroke-width:2.5;stroke-linejoin:round}
.verdict{text-align:center;display:grid;gap:7px;justify-items:center;padding:7px;color:var(--accent)}
.verdict .ic{width:30px;height:30px}
.verdict strong{font-size:20px}
.successcard{border-color:var(--accent);background:var(--accentbg)}
.storage{display:flex;align-items:center;gap:16px}
.donut{display:grid;place-content:center;text-align:center;flex:none;width:108px;height:108px;border-radius:50%;background:radial-gradient(circle,var(--panel) 55%,transparent 56%),conic-gradient(#13dca0 0 34.4%,#26c6ee 34.4% 57%,#9270ef 57% 72%,#568df0 72% 85%,#e9b558 85% 93.5%,#f17676 93.5%);font-size:25px}
.donut small{font-size:10px}
.key{display:inline-block;width:8px;height:8px;border-radius:3px;margin-right:8px}
.appnav{display:grid;grid-template-columns:repeat(5,1fr);padding:5px;background:var(--panel);border-top:1px solid var(--border);gap:4px}
.appnav button{background:transparent;border:1px solid transparent;color:var(--muted);border-radius:9px;padding:7px 1px;display:grid;justify-items:center;gap:4px;font-size:10px}
.appnav button.active{color:var(--accent);background:var(--accentbg);border-color:var(--accent)}
.appnav .ic{width:19px;height:19px}
.footnote{color:#536775;font-size:12px;padding:10px 4px;line-height:1.5}
.refimg{width:100%;height:auto;border-radius:8px}
.preview.phone .split{grid-template-columns:1fr}
.preview.phone .dnsgrid{grid-template-columns:1fr}
.preview.phone .dnsgrid>aside{display:none}
.preview.phone .phoneparams{display:block;grid-row:2}
.preview.phone .dnsaxis,.preview.phone .dnsrow summary{grid-template-columns:minmax(83px,1fr) minmax(65px,1fr) 24px 24px}
.preview.phone .fourtiles{grid-template-columns:repeat(4,1fr)}
.preview.phone .fourtiles b{font-size:10px}
.preview.phone .stats{grid-template-columns:repeat(auto-fit,minmax(95px,1fr))}
.preview.phone .formgrid{grid-template-columns:1fr 1fr}
.preview.phone .apphead h2{font-size:17px}
.preview.phone .line{flex-wrap:wrap}
.preview.phone .content{padding:10px}
.preview.phone .gauge small{font-size:10px}
@media(max-width:750px){.shell{padding:9px}
.layout{grid-template-columns:1fr;gap:8px}
.selector{position:static;max-height:190px;grid-template-columns:repeat(2,minmax(0,1fr));overflow:auto}
.selector h4{grid-column:1/-1}
.top h1{font-size:18px}
.top .controls{margin-left:0}
.split{grid-template-columns:1fr}
.dnsgrid{grid-template-columns:1fr}
.dnsgrid>aside{display:none}
.phoneparams{display:block}
.content{padding:10px}
}

```

## D.3. Оболочка каталога и навигационный скрипт

CSS и объект экранов вынесены в соседние подразделы; ссылки на изображения заменены идентификаторами.

````html
<!doctype html>
<html lang="ru">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>NetEvolve — эталоны R3</title>
<style>/* CSS: см. отдельный подраздел D.2 */</style>
</head>
<body>
<main class="shell">
<div class="top">
<img src="REFERENCE_ASSET_IMG-01">
<div>
<h1>NetEvolve · Визуальные эталоны R3</h1>
<p>Интерактивный каталог макетов · данные демонстрационные · не рабочее приложение</p>
</div>
<div class="controls">
<button data-theme="dark">Тёмная</button>
<button data-theme="light">Светлая</button>
<button data-device="tablet">Планшет</button>
<button data-device="phone">Телефон</button>
</div>
</div>
<div class="layout">
<aside class="selector">
<h4>Главная</h4>
<button data-go="home" data-menu="home">NetEvolve</button>
<button data-go="folders" data-menu="folders">Папки стратегий</button>
<button data-go="folderedit" data-menu="folderedit">Редактор папки / стратегии</button>
<button data-go="actions" data-menu="actions">Меню стратегии</button>
<button data-go="routing" data-menu="routing">Маршрутизация</button>
<button data-go="profiles" data-menu="profiles">Сетевые профили</button>
<button data-go="analytics" data-menu="analytics">Аналитика соединения</button>
<button data-go="monitor" data-menu="monitor">Настройки мониторинга</button>
<h4>Лаборатория</h4>
<button data-go="lab" data-menu="lab">Лаборатория</button>
<button data-go="create" data-menu="create">Создание стратегий</button>
<button data-go="improve" data-menu="improve">Улучшение стратегии</button>
<button data-go="pro" data-menu="pro">Профессиональные настройки</button>
<button data-go="progress" data-menu="progress">Исследование</button>
<button data-go="test" data-menu="test">Тест стратегий</button>
<button data-go="testsettings" data-menu="testsettings">Профили тестирования</button>
<button data-go="domains" data-menu="domains">Списки доменов</button>
<button data-go="domainedit" data-menu="domainedit">Редактирование доменного списка</button>
<button data-go="history" data-menu="history">История исследований</button>
<h4>DNS</h4>
<button data-go="dns" data-menu="dns">DNS Benchmark</button>
<button data-go="dnsparams" data-menu="dnsparams">Домены и запросы</button>
<button data-go="dnshistory" data-menu="dnshistory">История DNS Benchmark</button>
<h4>Белые списки</h4>
<button data-go="white" data-menu="white">Белые списки</button>
<button data-go="whiteparams" data-menu="whiteparams">Ресурсы и параметры теста</button>
<button data-go="whitehistory" data-menu="whitehistory">История белых списков</button>
<h4>Инструменты</h4>
<button data-go="tools" data-menu="tools">Инструменты</button>
<button data-go="data" data-menu="data">Управление данными</button>
<button data-go="retention" data-menu="retention">Настройки хранения</button>
<button data-go="cleanup" data-menu="cleanup">Безопасная очистка</button>
<button data-go="ping" data-menu="ping">Измерение задержек</button>
<button data-go="diagnostics" data-menu="diagnostics">Диагностика</button>
<button data-go="vpn" data-menu="vpn">Управление VPN и прокси</button>
<button data-go="licenses" data-menu="licenses">Исходный код и лицензии</button>
<h4>Настройки и референсы</h4>
<button data-go="settings" data-menu="settings">Настройки</button>
<button data-go="theme" data-menu="theme">Тема</button>
<button data-go="language" data-menu="language">Язык</button>
<button data-go="references" data-menu="references">Исходные эталоны</button>
</aside>
<div>
<div class="preview">
<header class="apphead">
<button id="back" class="iconbtn">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m12 4-8 8 8 8M4 12h17"/>
</svg>
</button>
<img src="REFERENCE_ASSET_IMG-01">
<h2 id="title">
</h2>
<button class="iconbtn" data-go="settings">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
</button>
</header>
<div class="content" id="content">
</div>
<nav class="appnav">
<button data-go="home" data-nav="home">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 10 12 3 21 10v10h-6v-6H9v6H3Z"/>
</svg>Главная</button>
<button data-go="lab" data-nav="lab">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M9 3h6m-5 0v7L4 20h16l-6-10V3M7 16h10"/>
</svg>Лаборатория</button>
<button data-go="dns" data-nav="dns">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 12a8 8 0 0 1 16 0M8 12a4 4 0 0 1 8 0M12 12v8M9 20h6"/>
</svg>DNS</button>
<button data-go="white" data-nav="white">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3 3 7v5c0 5 5 8 9 10 4-2 9-5 9-10V7Z"/>
</svg>Белые списки</button>
<button data-go="tools" data-nav="tools">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m14 7 3 3 4-4a6 6 0 0 1-8 8l-7 7-3-3 7-7a6 6 0 0 1 8-8Z"/>
</svg>Инструменты</button>
</nav>
</div>
<p class="footnote" id="note">
</p>
</div>
</div>
</main>
<script>const screens=/* Объект screens: см. D.4 */;let current='home',theme='dark',device='tablet';const p=document.querySelector('.preview');function render(id){if(!screens[id])return;current=id;let s=screens[id];document.getElementById('title').textContent=s.title;document.getElementById('content').innerHTML=s.body;document.getElementById('note').textContent=s.note||'Концептуальная детализация экрана; не реализация функций приложения.';document.getElementById('back').style.display=id==='home'?'none':'';document.querySelectorAll('[data-menu]').forEach(x=>x.classList.toggle('on',x.dataset.menu===id));document.querySelectorAll('[data-nav]').forEach(x=>x.classList.toggle('active',x.dataset.nav===s.tab));try{history.replaceState(null,'','#'+id)}catch(e){}}function setTheme(t){theme=t;p.classList.toggle('light',t==='light');document.querySelectorAll('[data-theme]').forEach(x=>x.classList.toggle('on',x.dataset.theme===t))}function setDevice(d){device=d;p.classList.toggle('phone',d==='phone');document.querySelectorAll('[data-device]').forEach(x=>x.classList.toggle('on',x.dataset.device===d))}document.addEventListener('click',e=>{let b=e.target.closest('button');if(!b)return;if(b.dataset.go)render(b.dataset.go);if(b.dataset.theme)setTheme(b.dataset.theme);if(b.dataset.device)setDevice(b.dataset.device);if(b.id==='back')render(screens[current].tab);if(b.closest('.seg')){b.parentElement.querySelectorAll('button').forEach(x=>x.classList.remove('active'));b.classList.add('active')}});setTheme('dark');setDevice('tablet');render(location.hash.slice(1)||'home');</script>
</body>
</html>
````

## D.4. Разметка всех экранов

HTML каждого экрана извлечён из исходного JSON. Добавлены переносы между соседними тегами только для чтения; не использовать этот текст вместо оригинального рендера.

### D.4 — #home: NetEvolve

Родительская вкладка: `home`.

Примечание оригинала: Главная: круглая кнопка, выбранная стратегия, три живых индикатора, маршрутизация и папки. На телефоне — вертикальный порядок; на широком планшете — две колонки.

````html
<div class="split">
<div>
<div class="chips">
<span class="chip">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 8a16 16 0 0 1 20 0M5 12a11 11 0 0 1 14 0m-11 4a6 6 0 0 1 8 0m-4 4h.01"/>
</svg> ASARTA · Wi-Fi</span>
<span class="chip">VPN</span>
<span class="chip accent">24 мс</span>
</div>
<div class="powerarea">
<svg class="waves" viewBox="0 0 600 130" preserveAspectRatio="none">
<path d="M0 65 Q75 0 150 65 T300 65 T450 65 T600 65"/>
<path d="M0 65 Q75 130 150 65 T300 65 T450 65 T600 65"/>
</svg>
<button class="power">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 2v10M6 5a9 9 0 1 0 12 0"/>
</svg>
<b>Запустить</b>
</button>
</div>
<button class="item" data-go="folders">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m8 6-6 6 6 6m8-12 6 6-6 6M14 3l-4 18"/>
</svg>
</span>
<span class="grow">
<b>NE-0042</b>
<small>-d1 -s6+s -s15+s -s20+s -s30+s</small>
</span>
<span class="trail">⌄</span>
</button>
<div class="card ">
<div class="gauges">
<button class="gauge" data-go="analytics">
<svg viewBox="0 0 120 90">
<path d="M22 78 A45 45 0 1 1 98 78" pathLength="100" class="track"/>
<path d="M22 78 A45 45 0 1 1 98 78" pathLength="100" class="fill" stroke-dasharray="98.5 100"/>
<text x="60" y="55">98,5%</text>
</svg>
<small>Повторяемость</small>
</button>
<button class="gauge" data-go="analytics">
<svg viewBox="0 0 120 90">
<path d="M22 78 A45 45 0 1 1 98 78" pathLength="100" class="track"/>
<path d="M22 78 A45 45 0 1 1 98 78" pathLength="100" class="fill" stroke-dasharray="96.7 100"/>
<text x="60" y="55">96,7%</text>
</svg>
<small>Доступность</small>
</button>
<button class="gauge" data-go="analytics">
<svg viewBox="0 0 120 90">
<path d="M22 78 A45 45 0 1 1 98 78" pathLength="100" class="track"/>
<path d="M22 78 A45 45 0 1 1 98 78" pathLength="100" class="fill" stroke-dasharray="86 100"/>
<text x="60" y="55">42 мс</text>
</svg>
<small>Задержка</small>
</button>
</div>
<div class="line muted">
<small>Обновлено 12 сек. назад</small>
<button class="btn quiet" data-go="analytics">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 12h5l3-7 4 14 3-7h5"/>
</svg>Аналитика</button>
</div>
</div>
</div>
<div>
<button class="item" data-go="routing">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>Маршрутизация по приложениям</b>
<small>Локальная · по стратегиям</small>
</span>
<span class="trail">›</span>
</button>
<div class="line">
<h3>Папки стратегий</h3>
<span>
<button class="btn quiet" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M10 3a7 7 0 1 0 0 14 7 7 0 0 0 0-14m5 12 6 6"/>
</svg>
</button>
<button class="btn quiet" data-go="folders">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4v16M4 12h16"/>
</svg>
</button>
<button class="btn quiet" data-go="folders">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 6h16M4 12h16M4 18h16M8 3v6m8 0v6M10 15v6"/>
</svg>
</button>
</span>
</div>
<button class="item" data-go="folders">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>ASARTA</b>
<small>8 стратегий</small>
</span>
<span class="trail">8</span>
</button>
<button class="item" data-go="folders">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>T2</b>
<small>6 стратегий</small>
</span>
<span class="trail">6</span>
</button>
<button class="item" data-go="folders">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Общие</b>
<small>4 стратегий</small>
</span>
<span class="trail">4</span>
</button>
<button class="item" data-go="folders">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Тесты</b>
<small>3 стратегий</small>
</span>
<span class="trail">3</span>
</button>
</div>
</div>
````

### D.4 — #folders: Папки стратегий

Родительская вкладка: `home`.

Примечание оригинала: Папки можно раскрывать, редактировать, заполнять, сортировать. Меню действий — у каждой стратегии.

````html
<div class="card ">
<h3>ASARTA</h3>
<p class="muted">Стратегии для оператора ASARTA</p>
<div class="line">
<small>8 стратегий · Обновлено 07.12</small>
<button class="btn quiet" data-go="folderedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>Изменить</button>
</div>
</div>
<div class="chips">
<button class="btn primary" data-go="folderedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4v16M4 12h16"/>
</svg>Добавить</button>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 6h16M4 12h16M4 18h16M8 3v6m8 0v6M10 15v6"/>
</svg>Сортировка</button>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M10 3a7 7 0 1 0 0 14 7 7 0 0 0 0-14m5 12 6 6"/>
</svg>Фильтр</button>
</div>
<div class="card ">
<div class="line">
<b>NE-0042</b>
<span class="accent">98,5%</span>
<button class="iconbtn" data-go="actions">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
<code>-d1 -s6+s -s15+s -s20+s -s30+s</code>
<small>Медиана 42 мс · активна · закреплена</small>
</div>
<div class="card ">
<div class="line">
<b>NE-0031</b>
<span class="accent">96,2%</span>
<button class="iconbtn" data-go="actions">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
<code>-o1 -a1 -r-5+se</code>
<small>Медиана 46 мс · сохранена</small>
</div>
<div class="card ">
<div class="line">
<b>NE-0027</b>
<span class="accent">94,8%</span>
<button class="iconbtn" data-go="actions">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
<code>-o1+s -d4+s</code>
<small>Медиана 51 мс · сохранена</small>
</div>
````

### D.4 — #folderedit: Редактор папки / стратегии

Родительская вкладка: `home`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Папка</h3>
<label class="field">
<small>Название</small>
<input value="ASARTA">
</label>
<label class="field">
<small>Описание</small>
<input value="Стратегии для оператора ASARTA">
</label>
<button class="btn primary" data-go="folders">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
<div class="card ">
<h3>Стратегия</h3>
<label class="field">
<small>Название</small>
<input value="NE-0042">
</label>
<label class="field">
<small>Аргументы</small>
<textarea>-d1 -s6+s -s15+s -s20+s -s30+s</textarea>
</label>
<label class="field">
<small>Описание</small>
<input value="Контрольная стратегия для YouTube">
</label>
<button class="item" data-go="routing">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>Привязанные приложения</b>
<small>YouTube</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary" data-go="folders">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
````

### D.4 — #actions: Меню стратегии

Родительская вкладка: `home`.

Примечание оригинала: Удаление требует подтверждения; копирование и переименование не меняют аргументы.

````html
<div class="card ">
<h3>NE-0042</h3>
<p class="muted">-d1 -s6+s -s15+s -s20+s -s30+s</p>
<button class="item" data-go="folders">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>
</span>
<span class="grow">
<b>Применить</b>
</span>
<span class="trail">
</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Открепить</b>
</span>
<span class="trail">
</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 3h10l4 4v14H5Zm9 0v5h5M8 12h8m-8 4h8"/>
</svg>
</span>
<span class="grow">
<b>Переименовать</b>
</span>
<span class="trail">
</span>
</button>
<button class="item" data-go="folderedit">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 6h16M4 12h16M4 18h16M8 3v6m8 0v6M10 15v6"/>
</svg>
</span>
<span class="grow">
<b>Редактировать</b>
</span>
<span class="trail">
</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</span>
<span class="grow">
<b>Копировать</b>
</span>
<span class="trail">
</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h14v14H5Z"/>
</svg>
</span>
<span class="grow">
<b>Удалить</b>
</span>
<span class="trail">
</span>
</button>
</div>
````

### D.4 — #routing: Маршрутизация

Родительская вкладка: `home`.

Примечание оригинала: Визуальный эталон требуемой маршрутизации, не утверждение о её реализации в APK.

````html
<div class="card ">
<h3>Режим маршрутизации</h3>
<p class="muted">Определяет, как стратегии применяются к приложениям.</p>
<div class="seg">
<button>Выключена</button>
<button>Общая</button>
<button class="active">Локальная</button>
</div>
</div>
<div class="card ">
<h3>Общая маршрутизация</h3>
<p class="muted">Одна стратегия для выбранных приложений.</p>
<label class="choice">
<input type="radio" name="route"> Белый список — только выбранные</label>
<label class="choice">
<input type="radio" name="route"> Чёрный список — все, кроме выбранных</label>
</div>
<div class="card ">
<h3>Локальная маршрутизация</h3>
<p class="muted">Для каждого приложения — собственная стратегия в текущем профиле.</p>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>
</span>
<span class="grow">
<b>YouTube</b>
<small>NE-0042</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>Telegram</b>
<small>NE-0031</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M3 12h18M12 3c-6 5-6 13 0 18 6-5 6-13 0-18"/>
</svg>
</span>
<span class="grow">
<b>Chrome</b>
<small>NE-0027</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4v16M4 12h16"/>
</svg>Добавить правило</button>
</div>
<button class="item" data-go="profiles">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 8a16 16 0 0 1 20 0M5 12a11 11 0 0 1 14 0m-11 4a6 6 0 0 1 8 0m-4 4h.01"/>
</svg>
</span>
<span class="grow">
<b>Сетевые профили</b>
<small>ASARTA · Wi-Fi / T2 · мобильная сеть</small>
</span>
<span class="trail">›</span>
</button>
````

### D.4 — #profiles: Сетевые профили

Родительская вкладка: `home`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Текущая сеть</h3>
<p class="muted">ASARTA · Wi-Fi</p>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 8a16 16 0 0 1 20 0M5 12a11 11 0 0 1 14 0m-11 4a6 6 0 0 1 8 0m-4 4h.01"/>
</svg>
</span>
<span class="grow">
<b>ASARTA</b>
<small>Автоопределение · 3 правила</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>T2</b>
<small>Мобильная сеть · 2 правила</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4v16M4 12h16"/>
</svg>Добавить профиль</button>
</div>
<div class="card ">
<h3>Настройки профиля</h3>
<label class="field">
<small>Название</small>
<input value="ASARTA">
</label>
<label class="field">
<small>Тип сети</small>
<input value="Wi-Fi">
</label>
<button class="item" data-go="folders">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m8 6-6 6 6 6m8-12 6 6-6 6M14 3l-4 18"/>
</svg>
</span>
<span class="grow">
<b>Стратегия по умолчанию</b>
<small>NE-0042</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="routing">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>Правила приложений</b>
<small>3 приложения</small>
</span>
<span class="trail">›</span>
</button>
</div>
````

### D.4 — #analytics: Аналитика соединения

Родительская вкладка: `home`.

Примечание оригинала: Данные условные. Отдельные ряды для стратегии, сети и приложения; графики строятся по накопленной статистике.

````html
<div class="card ">
<div class="line">
<b>ASARTA · Wi-Fi · NE-0042</b>
<span class="accent">● Мониторинг активен</span>
</div>
<div class="seg">
<button>1 ч</button>
<button>6 ч</button>
<button class="active">24 ч</button>
<button>7 дней</button>
<button>30 дней</button>
</div>
</div>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M3 12h18M12 3c-6 5-6 13 0 18 6-5 6-13 0-18"/>
</svg>
<strong>97,2%</strong>
<small>Доступность</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>
<strong>95,8%</strong>
<small>Повторяемость</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>42 мс</strong>
<small>P50</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>83 мс</strong>
<small>P95</small>
</div>
</div>
<div class="card ">
<h3>Динамика показателей</h3>
<div class="seg">
<button class="active">Доступность</button>
<button>Повторяемость</button>
<button>Задержка</button>
</div>
<svg class="chart" viewBox="0 0 520 156">
<g class="gridlines">
<path d="M40 15H510"/>
<text x="1" y="19">100%</text>
<path d="M40 48H510"/>
<text x="1" y="52">95%</text>
<path d="M40 81H510"/>
<text x="1" y="85">90%</text>
<path d="M40 114H510"/>
<text x="1" y="118">85%</text>
</g>
<path class="area" d="M40 30 70 28 100 32 130 29 160 42 190 58 220 92 250 64 280 41 310 25 340 30 370 35 400 20 430 25 460 28 510 24 V114H40Z"/>
<path class="linegraph" d="M40 30 70 28 100 32 130 29 160 42 190 58 220 92 250 64 280 41 310 25 340 30 370 35 400 20 430 25 460 28 510 24"/>
<g class="gridlines">
<text x="40" y="145">00:00</text>
<text x="180" y="145">08:00</text>
<text x="340" y="145">16:00</text>
<text x="478" y="145">24:00</text>
</g>
</svg>
</div>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>
<strong>4,82 ГБ</strong>
<small>Входящий трафик</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 16V4m-5 5 5-5 5 5M4 16v5h16v-5"/>
</svg>
<strong>286 МБ</strong>
<small>Исходящий</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 12h5l3-7 4 14 3-7h5"/>
</svg>
<strong>2</strong>
<small>Разрывы</small>
</div>
</div>
<div class="card ">
<h3>Анализ результатов</h3>
<p class="accent">Соединение преимущественно стабильное</p>
<p class="muted">Временный рост задержек, затем восстановление. Продолжить наблюдение.</p>
</div>
<div class="chips">
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>Экспорт</button>
<button class="btn " data-go="monitor">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>Настройки мониторинга</button>
</div>
````

### D.4 — #monitor: Настройки мониторинга

Родительская вкладка: `home`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>Автоматический мониторинг</label>
<label class="chip">
<input type="checkbox" checked>Работа в фоне</label>
</div>
<div class="formgrid">
<label class="field">
<small>Интервал, сек.</small>
<input value="60">
</label>
<label class="field">
<small>Контрольных ресурсов</small>
<input value="6">
</label>
<label class="field">
<small>Повторы</small>
<input value="3">
</label>
<label class="field">
<small>Тайм-аут, сек.</small>
<input value="5">
</label>
<label class="field">
<small>Параллельность</small>
<input value="2">
</label>
<label class="field">
<small>Интервал в фоне, сек.</small>
<input value="300">
</label>
</div>
<small>18 проб за цикл · активные пробы приостанавливаются во время лаборатории.</small>
<button class="item" data-go="retention">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6c0-4 18-4 18 0v12c0 4-18 4-18 0ZM3 6c0 4 18 4 18 0M3 12c0 4 18 4 18 0"/>
</svg>
</span>
<span class="grow">
<b>Хранение истории</b>
<small>Исходные 7 дней · агрегаты 90 дней</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary" data-go="analytics">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
````

### D.4 — #lab: Лаборатория

Родительская вкладка: `lab`.

Примечание оригинала: Четыре верхние кнопки. Нижнего дубликата списков доменов нет. При отсутствии активного исследования — состояние «Нет активных исследований».

````html
<div class="fourtiles">
<button data-go="create">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M9 3h6m-5 0v7L4 20h16l-6-10V3M7 16h10"/>
</svg>
<b>Создание стратегий</b>
</button>
<button data-go="improve">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m13 2-9 12h7l-1 8 10-13h-7Z"/>
</svg>
<b>Улучшение стратегии</b>
</button>
<button data-go="test">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>
<b>Тест стратегий</b>
</button>
<button data-go="domains">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
<b>Списки доменов</b>
</button>
</div>
<div class="card ">
<div class="line">
<h3>Создание стратегий</h3>
<span class="accent">● Выполняется</span>
</div>
<small>YouTube · ASARTA · Wi-Fi</small>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>94,8%</strong>
<small>Лучший рейтинг</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>99%</strong>
<small>Целевой порог</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 3h10l4 4v14H5Zm9 0v5h5M8 12h8m-8 4h8"/>
</svg>
<strong>428</strong>
<small>Проверено</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>00:18:42</strong>
<small>Время</small>
</div>
</div>
<div class="bar">
<i style="width:68%">
</i>
</div>
<small>Текущий этап: оптимизация перспективных кандидатов</small>
<h3>Лучшие стратегии</h3>
<div class="line">
<code>NE-0428</code>
<span class="accent">94,8% <svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</span>
</div>
<div class="line">
<code>NE-0316</code>
<span class="accent">92,6% <svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</span>
</div>
<div class="line">
<code>NE-0271</code>
<span class="accent">91,2% <svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</span>
</div>
<button class="btn primary" data-go="progress">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 12h5l3-7 4 14 3-7h5"/>
</svg>Открыть исследование</button>
<button class="btn danger" data-go="progress">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h14v14H5Z"/>
</svg>Остановить безопасно</button>
</div>
````

### D.4 — #create: Создание стратегий

Родительская вкладка: `lab`.

Примечание оригинала: Утверждённый вариант №2 Smart Laboratory. Профессиональные настройки скрыты; 90%, 10 мин — демонстрационная конфигурация, не новые утверждённые заводские значения.

````html
<div class="smart">
<div class="card ">
<div class="line">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M9 3h6m-5 0v7L4 20h16l-6-10V3M7 16h10"/>
</svg>
</span>
<div class="grow">
<b>Автономный поиск</b>
<small>Адаптивный алгоритм NetEvolve</small>
</div>
<span class="chip accent">AUTO</span>
</div>
<hr>
<div class="line">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 8a16 16 0 0 1 20 0M5 12a11 11 0 0 1 14 0m-11 4a6 6 0 0 1 8 0m-4 4h.01"/>
</svg>
<b>ASARTA · Wi-Fi</b>
<small class="accent">Определено автоматически</small>
</div>
</div>
<button class="item" data-go="domains">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>
</span>
<span class="grow">
<b>YouTube</b>
<small>YouTube Universal · 22 домена</small>
</span>
<span class="trail">›</span>
</button>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>90%</strong>
<small>Целевой порог</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>10 мин</strong>
<small>Лимит времени</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>Авто</strong>
<small>Профиль</small>
</div>
</div>
<button class="btn primary full" data-go="progress">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>Начать создание</button>
<button class="item" data-go="pro">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 6h16M4 12h16M4 18h16M8 3v6m8 0v6M10 15v6"/>
</svg>
</span>
<span class="grow">
<b>Профессиональные настройки</b>
<small>Управление параметрами исследования</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="history">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>История исследований</b>
<small>Создание</small>
</span>
<span class="trail">›</span>
</button>
</div>
````

### D.4 — #improve: Улучшение стратегии

Родительская вкладка: `lab`.

Примечание оригинала: Утверждённый вариант №2 Smart Laboratory. Профессиональные настройки скрыты; 90%, 10 мин — демонстрационная конфигурация, не новые утверждённые заводские значения.

````html
<div class="smart">
<div class="card ">
<div class="line">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m13 2-9 12h7l-1 8 10-13h-7Z"/>
</svg>
</span>
<div class="grow">
<b>Автономная оптимизация</b>
<small>Адаптивный алгоритм NetEvolve</small>
</div>
<span class="chip accent">AUTO</span>
</div>
<hr>
<div class="line">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 8a16 16 0 0 1 20 0M5 12a11 11 0 0 1 14 0m-11 4a6 6 0 0 1 8 0m-4 4h.01"/>
</svg>
<b>ASARTA · Wi-Fi</b>
<small class="accent">Определено автоматически</small>
</div>
</div>
<button class="item" data-go="domains">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>
</span>
<span class="grow">
<b>YouTube</b>
<small>YouTube Universal · 22 домена</small>
</span>
<span class="trail">›</span>
</button>
<div class="card ">
<div class="line">
<h3>Исходная стратегия</h3>
<span>
<button class="btn quiet" data-go="folders">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</button>
<button class="btn quiet" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</button>
</span>
</div>
<textarea>-d1 -s6+s -s15+s -s20+s -s30+s</textarea>
</div>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>90%</strong>
<small>Целевой порог</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>10 мин</strong>
<small>Лимит времени</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>Авто</strong>
<small>Профиль</small>
</div>
</div>
<button class="btn primary full" data-go="progress">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>Начать улучшение</button>
<button class="item" data-go="pro">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 6h16M4 12h16M4 18h16M8 3v6m8 0v6M10 15v6"/>
</svg>
</span>
<span class="grow">
<b>Профессиональные настройки</b>
<small>Управление параметрами исследования</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="history">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>История исследований</b>
<small>Улучшение</small>
</span>
<span class="trail">›</span>
</button>
</div>
````

### D.4 — #pro: Профессиональные настройки

Родительская вкладка: `lab`.

Примечание оригинала: Группы профессиональных параметров раскрываются по запросу; все ранее согласованные функции сохраняются. Числа условные.

````html
<div class="card ">
<details>
<summary>Конфигурация исследования</summary>
<div class="detailbody">
<div class="formgrid">
<label class="field">
<small>Целевой порог, %</small>
<input value="90">
</label>
<label class="field">
<small>Лимит времени, мин</small>
<input value="10">
</label>
<label class="field">
<small>Бюджет проб</small>
<input value="1200">
</label>
<label class="field">
<small>Сид генерации</small>
<input value="">
</label>
</div>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m13 2-9 12h7l-1 8 10-13h-7Z"/>
</svg>Случайный сид</button>
</div>
</details>
<details>
<summary>Сетевые параметры</summary>
<div class="detailbody">
<button class="item" data-go="profiles">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 8a16 16 0 0 1 20 0M5 12a11 11 0 0 1 14 0m-11 4a6 6 0 0 1 8 0m-4 4h.01"/>
</svg>
</span>
<span class="grow">
<b>Профиль</b>
<small>Автоматический</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="domains">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Списки доменов</b>
<small>YouTube Universal</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="testsettings">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 6h16M4 12h16M4 18h16M8 3v6m8 0v6M10 15v6"/>
</svg>
</span>
<span class="grow">
<b>Профили тестирования</b>
<small>Сбалансированный</small>
</span>
<span class="trail">›</span>
</button>
</div>
</details>
<details>
<summary>Алгоритм оптимизации</summary>
<div class="detailbody">
<div class="formgrid">
<label class="field">
<small>Размер поколения</small>
<input value="24">
</label>
<label class="field">
<small>Родители</small>
<input value="6">
</label>
<label class="field">
<small>Финалисты</small>
<input value="3">
</label>
<label class="field">
<small>Зафиксированные аргументы</small>
<input value="">
</label>
</div>
<small>Веса рейтинга, допустимые аргументы, ограничение чтения и дополнительные исходные данные.</small>
</div>
</details>
<details>
<summary>История и результаты</summary>
<div class="detailbody">
<button class="item" data-go="retention">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6c0-4 18-4 18 0v12c0 4-18 4-18 0ZM3 6c0 4 18 4 18 0M3 12c0 4 18 4 18 0"/>
</svg>
</span>
<span class="grow">
<b>Срок хранения</b>
<small>По политике данных</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>Экспорт</button>
</div>
</details>
</div>
<button class="btn primary full" data-go="create">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
````

### D.4 — #progress: Исследование

Родительская вкладка: `lab`.

Примечание оригинала: Прогресс — измеренная доля бюджета/этапа, а не процент гарантированного результата; повторное нажатие Stop не сбрасывает исследование.

````html
<div class="card ">
<div class="line">
<h3>Создание стратегий</h3>
<span class="accent">● Выполняется · в фоне</span>
</div>
<small>YouTube · ASARTA · Wi-Fi</small>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>94,8%</strong>
<small>Лучший рейтинг</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>99%</strong>
<small>Цель</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 3h10l4 4v14H5Zm9 0v5h5M8 12h8m-8 4h8"/>
</svg>
<strong>428</strong>
<small>Проверено</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>00:18:42</strong>
<small>Время</small>
</div>
</div>
<div class="bar">
<i style="width:62%">
</i>
</div>
<small>742 / 1200 проб · текущий этап: оптимизация</small>
<details>
<summary>Этапы исследования</summary>
<div class="detailbody">✓ Генерация кандидатов<br>✓ Первичный отбор<br>● Оптимизация<br>○ Финальная проверка</div>
</details>
<h3>Топ-кандидаты</h3>
<div class="card ">
<div class="line">
<b>NE-0428</b>
<span class="accent">94,8%</span>
<button class="iconbtn">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</button>
</div>
<code>-d1 -s6+s -s15+s -s20+s -s30+s</code>
</div>
<div class="card ">
<div class="line">
<b>NE-0316</b>
<span class="accent">92,6%</span>
<button class="iconbtn">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</button>
</div>
<code>-o1+s -d4+s</code>
</div>
<div class="card ">
<div class="line">
<b>NE-0271</b>
<span class="accent">91,2%</span>
<button class="iconbtn">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M8 8h13v13H8ZM3 16V3h13"/>
</svg>
</button>
</div>
<code>-o1 -a1 -r-5+se</code>
</div>
<button class="btn danger full" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h14v14H5Z"/>
</svg>Остановить безопасно</button>
<button class="btn " data-go="history">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>История</button>
</div>
````

### D.4 — #test: Тест стратегий

Родительская вкладка: `lab`.

Примечание оригинала: Кнопка запуска → поле аргументов → списки доменов → результаты в стиле ByeByeDPI. Отдельно показывать ход выполнения и долю успехов.

````html
<button class="btn primary full" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>Начать проверку</button>
<div class="card ">
<h3>Стратегии</h3>
<p class="muted">Одна стратегия на строку.</p>
<textarea rows="4">-d1 -s6+s -s15+s -s20+s -s30+s
-o1 -a1 -r-5+se
-o1+s -d4+s</textarea>
</div>
<div class="card ">
<h3>Выбор доменов</h3>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>YouTube Universal</label>
<label class="chip">
<input type="checkbox" >Telegram Universal</label>
<label class="chip">
<input type="checkbox" >Discord Universal</label>
<label class="chip">
<input type="checkbox" >Instagram Universal</label>
<label class="chip">
<input type="checkbox" >Speedtest Universal</label>
<label class="chip">
<input type="checkbox" >Cloudflare Universal</label>
</div>
<button class="item" data-go="domains">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Управление списками</b>
<small>22 ресурса выбрано · 66 проб на стратегию</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="testsettings">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 6h16M4 12h16M4 18h16M8 3v6m8 0v6M10 15v6"/>
</svg>
</span>
<span class="grow">
<b>Профиль тестирования</b>
<small>Сбалансированный · 3 повтора</small>
</span>
<span class="trail">›</span>
</button>
</div>
<h3>Результаты</h3>
<div class="card ">
<code>-d1 -s6+s -s15+s -s20+s -s30+s</code>
<div class="line">
<div class="bar grow">
<i style="width:72.72727272727273%">
</i>
</div>
<b>48/66</b>
</div>
<details>
<summary>Показать детали</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span class="accent">3/3 · 42 мс</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span class="warn">1/3 · тайм-аут</span>
</div>
</div>
</details>
</div>
<div class="card ">
<code>-o1 -a1 -r-5+se</code>
<div class="line">
<div class="bar grow">
<i style="width:66.66666666666666%">
</i>
</div>
<b>44/66</b>
</div>
<details>
<summary>Показать детали</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span class="accent">3/3 · 42 мс</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span class="warn">1/3 · тайм-аут</span>
</div>
</div>
</details>
</div>
<div class="card ">
<code>-o1+s -d4+s</code>
<div class="line">
<div class="bar grow">
<i style="width:74.24242424242425%">
</i>
</div>
<b>49/66</b>
</div>
<details>
<summary>Показать детали</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span class="accent">3/3 · 42 мс</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span class="warn">1/3 · тайм-аут</span>
</div>
</div>
</details>
</div>
````

### D.4 — #testsettings: Профили тестирования

Родительская вкладка: `lab`.

Примечание оригинала: Сбалансированный профиль — утверждённые заводские настройки. Остальные профили редактируемые.

````html
<div class="card ">
<div class="seg">
<button>Быстрый</button>
<button class="active">Сбалансированный</button>
<button>Точный</button>
</div>
<div class="formgrid">
<label class="field">
<small>Ожидание между проверками, сек.</small>
<input value="1">
</label>
<label class="field">
<small>Запросов к домену</small>
<input value="3">
</label>
<label class="field">
<small>Параллельных запросов</small>
<input value="8">
</label>
<label class="field">
<small>Тайм-аут, сек.</small>
<input value="5">
</label>
<label class="field">
<small>SNI фейк-пакетов</small>
<input value="google.com">
</label>
</div>
<button class="item" data-go="domains">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Доменные списки</b>
<small>YouTube Universal</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить профиль</button>
</div>
````

### D.4 — #domains: Списки доменов

Родительская вкладка: `lab`.

Примечание оригинала: Шесть наборов Universal; пользовательские и изменённые списки сохраняются.

````html
<div class="line">
<h3>Встроенные списки</h3>
<span>
<button class="btn quiet" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M10 3a7 7 0 1 0 0 14 7 7 0 0 0 0-14m5 12 6 6"/>
</svg>
</button>
<button class="btn primary" data-go="domainedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4v16M4 12h16"/>
</svg>Добавить</button>
</span>
</div>
<div class="card ">
<div class="line">
<label class="grow choice">
<input type="checkbox" checked>
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span>
<b>YouTube Universal</b>
<small>22 доменов · Встроенный список</small>
</span>
</label>
<button class="iconbtn" data-go="domainedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
</div>
<div class="card ">
<div class="line">
<label class="grow choice">
<input type="checkbox" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span>
<b>Telegram Universal</b>
<small>19 доменов · Встроенный список</small>
</span>
</label>
<button class="iconbtn" data-go="domainedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
</div>
<div class="card ">
<div class="line">
<label class="grow choice">
<input type="checkbox" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span>
<b>Discord Universal</b>
<small>10 доменов · Встроенный список</small>
</span>
</label>
<button class="iconbtn" data-go="domainedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
</div>
<div class="card ">
<div class="line">
<label class="grow choice">
<input type="checkbox" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span>
<b>Instagram Universal</b>
<small>10 доменов · Встроенный список</small>
</span>
</label>
<button class="iconbtn" data-go="domainedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
</div>
<div class="card ">
<div class="line">
<label class="grow choice">
<input type="checkbox" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span>
<b>Speedtest Universal</b>
<small>8 доменов · Встроенный список</small>
</span>
</label>
<button class="iconbtn" data-go="domainedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
</div>
<div class="card ">
<div class="line">
<label class="grow choice">
<input type="checkbox" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span>
<b>Cloudflare Universal</b>
<small>10 доменов · Встроенный список</small>
</span>
</label>
<button class="iconbtn" data-go="domainedit">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 4h.01M12 12h.01M12 20h.01"/>
</svg>
</button>
</div>
</div>
<div class="card ">
<div class="line">
<b>Выбрано 1 / 6</b>
<span class="accent">22 домена · 66 проб</span>
</div>
</div>
````

### D.4 — #domainedit: Редактирование доменного списка

Родительская вкладка: `lab`.

Примечание оригинала: Содержимое показано фрагментом; заводской список YouTube содержит 22 домена. Не сокращать действительные пресеты при реализации.

````html
<div class="card ">
<label class="field">
<small>Название</small>
<input value="YouTube Universal">
</label>
<label class="field">
<small>Один домен на строку</small>
<textarea rows="14">youtube.com
www.youtube.com
m.youtube.com
youtu.be
youtubei.googleapis.com
jnn-pa.googleapis.com
signaler-pa.youtube.com
i.ytimg.com
i9.ytimg.com
yt3.ggpht.com
yt3.googleusercontent.com
manifest.googlevideo.com</textarea>
</label>
<button class="btn primary" data-go="domains">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
````

### D.4 — #history: История исследований

Родительская вкладка: `lab`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<div class="seg">
<button class="active">Создание</button>
<button>Улучшение</button>
</div>
<button class="item" data-go="progress">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>
</span>
<span class="grow">
<b>YouTube · ASARTA · Wi-Fi</b>
<small>07.12 · Лучший результат 94,8%</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="progress">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>YouTube · T2</b>
<small>06.12 · Завершено по времени</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="progress">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h14v14H5Z"/>
</svg>
</span>
<span class="grow">
<b>YouTube · ASARTA</b>
<small>06.12 · Остановлено пользователем</small>
</span>
<span class="trail">›</span>
</button>
</div>
<button class="item" data-go="retention">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6c0-4 18-4 18 0v12c0 4-18 4-18 0ZM3 6c0 4 18 4 18 0M3 12c0 4 18 4 18 0"/>
</svg>
</span>
<span class="grow">
<b>Срок хранения</b>
<small>По политике Data Manager</small>
</span>
<span class="trail">›</span>
</button>
````

### D.4 — #dns: DNS Benchmark

Родительская вкладка: `dns`.

Примечание оригинала: Утверждённая компоновка DNSBench: слева компактные настройки, справа сводка и точечный график. На узком экране панель параметров скрыта; провайдеры раскрываются. Все точки демонстрационные.

````html
<div class="line">
<small>Сравнение DNS на текущей сети</small>
<button class="btn quiet" data-go="dnshistory">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>История</button>
</div>
<details class="phoneparams">
<summary>Настроить параметры DNS</summary>
<div class="card ">
<h3>ПРЕСЕТЫ</h3>
<div class="chips">
<button class="chip selected">Исследовательский</button>
<button class="chip">Быстрый</button>
<button class="chip">Все DNS</button>
<button class="chip">DoT</button>
</div>
</div>
<div class="card ">
<h3>РЕЗОЛВЕРЫ</h3>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>IPv4</label>
<label class="chip">
<input type="checkbox" >IPv6</label>
</div>
<div class="chips">
<span class="chip">UDP</span>
<span class="chip">TCP</span>
<span class="chip selected">DoT</span>
<span class="chip">DoH</span>
<span class="chip disabled">DoQ</span>
</div>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>Глобальные</label>
<label class="chip">
<input type="checkbox" checked>Конфиденциальность</label>
<label class="chip">
<input type="checkbox" checked>Региональные</label>
<label class="chip">
<input type="checkbox" >Фильтрация</label>
</div>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>Первый адрес</label>
<label class="chip">
<input type="checkbox" >Только крупные</label>
</div>
<input placeholder="Поиск провайдера">
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Cloudflare</b>
</label>
<span class="muted">1/2</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>1.1.1.1</label>
<label class="chip">
<input type="checkbox" >1.0.0.1</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Google</b>
</label>
<span class="muted">1/2</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>8.8.8.8</label>
<label class="chip">
<input type="checkbox" >8.8.4.4</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>NextDNS</b>
</label>
<span class="muted">1/1</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>45.90.28.0</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Mullvad</b>
</label>
<span class="muted">1/1</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>194.242.2.2</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Quad9 Unfiltered</b>
</label>
<span class="muted">1/2</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>9.9.9.10</label>
<label class="chip">
<input type="checkbox" >149.112.112.10</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" >
<b>AdGuard</b>
</label>
<span class="muted">0/1</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" >94.140.14.140</label>
</div>
</div>
</details>
<button class="btn quiet" >+ Свой резолвер</button>
</div>
<div class="card ">
<div class="line">
<h3>ДОМЕНЫ И ЗАПРОСЫ</h3>
<button class="iconbtn" data-go="dnsparams">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
</button>
</div>
<small>18 доменов</small>
<div class="line">
<small>Повторы</small>
<b>20</b>
</div>
<div class="line">
<small>Тайм-аут</small>
<b>3000 мс</b>
</div>
<div class="line">
<small>Параллельность</small>
<b>1</b>
</div>
<div class="line">
<small>Прогрев</small>
<b>2</b>
</div>
<hr>
<span class="accent">1 800 + 180 запросов</span>
</div>
</details>
<div class="dnsgrid">
<aside>
<div class="card ">
<h3>ПРЕСЕТЫ</h3>
<div class="chips">
<button class="chip selected">Исследовательский</button>
<button class="chip">Быстрый</button>
<button class="chip">Все DNS</button>
<button class="chip">DoT</button>
</div>
</div>
<div class="card ">
<h3>РЕЗОЛВЕРЫ</h3>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>IPv4</label>
<label class="chip">
<input type="checkbox" >IPv6</label>
</div>
<div class="chips">
<span class="chip">UDP</span>
<span class="chip">TCP</span>
<span class="chip selected">DoT</span>
<span class="chip">DoH</span>
<span class="chip disabled">DoQ</span>
</div>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>Глобальные</label>
<label class="chip">
<input type="checkbox" checked>Конфиденциальность</label>
<label class="chip">
<input type="checkbox" checked>Региональные</label>
<label class="chip">
<input type="checkbox" >Фильтрация</label>
</div>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>Первый адрес</label>
<label class="chip">
<input type="checkbox" >Только крупные</label>
</div>
<input placeholder="Поиск провайдера">
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Cloudflare</b>
</label>
<span class="muted">1/2</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>1.1.1.1</label>
<label class="chip">
<input type="checkbox" >1.0.0.1</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Google</b>
</label>
<span class="muted">1/2</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>8.8.8.8</label>
<label class="chip">
<input type="checkbox" >8.8.4.4</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>NextDNS</b>
</label>
<span class="muted">1/1</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>45.90.28.0</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Mullvad</b>
</label>
<span class="muted">1/1</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>194.242.2.2</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" checked>
<b>Quad9 Unfiltered</b>
</label>
<span class="muted">1/2</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" checked>9.9.9.10</label>
<label class="chip">
<input type="checkbox" >149.112.112.10</label>
</div>
</div>
</details>
<details>
<summary>
<label class="choice">
<input type="checkbox" >
<b>AdGuard</b>
</label>
<span class="muted">0/1</span>
</summary>
<div class="detailbody">
<div class="chips">
<label class="chip">
<input type="checkbox" >94.140.14.140</label>
</div>
</div>
</details>
<button class="btn quiet" >+ Свой резолвер</button>
</div>
<div class="card ">
<div class="line">
<h3>ДОМЕНЫ И ЗАПРОСЫ</h3>
<button class="iconbtn" data-go="dnsparams">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
</button>
</div>
<small>18 доменов</small>
<div class="line">
<small>Повторы</small>
<b>20</b>
</div>
<div class="line">
<small>Тайм-аут</small>
<b>3000 мс</b>
</div>
<div class="line">
<small>Параллельность</small>
<b>1</b>
</div>
<div class="line">
<small>Прогрев</small>
<b>2</b>
</div>
<hr>
<span class="accent">1 800 + 180 запросов</span>
</div>
</aside>
<div>
<div class="chips end">
<button class="btn " >Сброс</button>
<button class="btn danger" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h14v14H5Z"/>
</svg>Стоп</button>
<button class="btn primary" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>Запустить тест</button>
</div>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>22 мс</strong>
<small>Лучшая медиана</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3 3 7v5c0 5 5 8 9 10 4-2 9-5 9-10V7Z"/>
</svg>
<strong>100%</strong>
<small>Надёжность</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>
<strong>1800/1800</strong>
<small>Выполнено</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 12h5l3-7 4 14 3-7h5"/>
</svg>
<strong>0 из 5</strong>
<small>Без ответов</small>
</div>
</div>
<div class="card ">
<div class="line">
<h3>Задержка каждого запроса</h3>
<span class="muted">CSV · JSON</span>
</div>
<small>Сортировка: по медиане</small>
<div class="dnsaxis">
<span>
</span>
<div>
<span>1</span>
<span>3</span>
<span>10</span>
<span>30</span>
<span>100</span>
<span>300</span>
<span>1 с</span>
</div>
<span>P50</span>
<span>P95</span>
</div>
<details class="dnsrow">
<summary>
<div>
<b>Cloudflare</b>
<small>1.1.1.1 · DoT</small>
</div>
<svg viewBox="0 0 260 40" preserveAspectRatio="none">
<line x1="0" x2="0" y1="0" y2="40" class="gridline"/>
<line x1="41" x2="41" y1="0" y2="40" class="gridline"/>
<line x1="87" x2="87" y1="0" y2="40" class="gridline"/>
<line x1="128" x2="128" y1="0" y2="40" class="gridline"/>
<line x1="173" x2="173" y1="0" y2="40" class="gridline"/>
<line x1="215" x2="215" y1="0" y2="40" class="gridline"/>
<line x1="260" x2="260" y1="0" y2="40" class="gridline"/>
<circle cx="104.0" cy="7" r="2.6" class="dot"/>
<circle cx="109.3" cy="14" r="2.6" class="dot"/>
<circle cx="114.0" cy="21" r="2.6" class="dot"/>
<circle cx="116.3" cy="28" r="2.6" class="dot"/>
<circle cx="119.2" cy="9" r="2.6" class="dot"/>
<circle cx="121.6" cy="16" r="2.6" class="dot"/>
<circle cx="126.8" cy="23" r="2.6" class="dot"/>
<circle cx="131.1" cy="30" r="2.6" class="dot"/>
<line x1="116.3" x2="116.3" y1="4" y2="36" class="median"/>
<path d="M121.4 5h8l-4 7Z" class="p95"/>
</svg>
<b>22</b>
<b>28</b>
</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span>22 мс · 20/20</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span>28 мс · 20/20</span>
</div>
<small>Подробная статистика каждого домена</small>
</div>
</details>
<details class="dnsrow">
<summary>
<div>
<b>Google</b>
<small>8.8.8.8 · DoT</small>
</div>
<svg viewBox="0 0 260 40" preserveAspectRatio="none">
<line x1="0" x2="0" y1="0" y2="40" class="gridline"/>
<line x1="41" x2="41" y1="0" y2="40" class="gridline"/>
<line x1="87" x2="87" y1="0" y2="40" class="gridline"/>
<line x1="128" x2="128" y1="0" y2="40" class="gridline"/>
<line x1="173" x2="173" y1="0" y2="40" class="gridline"/>
<line x1="215" x2="215" y1="0" y2="40" class="gridline"/>
<line x1="260" x2="260" y1="0" y2="40" class="gridline"/>
<circle cx="113.0" cy="7" r="2.6" class="dot"/>
<circle cx="118.4" cy="14" r="2.6" class="dot"/>
<circle cx="123.1" cy="21" r="2.6" class="dot"/>
<circle cx="125.4" cy="28" r="2.6" class="dot"/>
<circle cx="128.3" cy="9" r="2.6" class="dot"/>
<circle cx="130.7" cy="16" r="2.6" class="dot"/>
<circle cx="135.9" cy="23" r="2.6" class="dot"/>
<circle cx="140.2" cy="30" r="2.6" class="dot"/>
<line x1="125.4" x2="125.4" y1="4" y2="36" class="median"/>
<path d="M173.6 5h8l-4 7Z" class="p95"/>
</svg>
<b>28</b>
<b>112</b>
</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span>28 мс · 20/20</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span>112 мс · 20/20</span>
</div>
<small>Подробная статистика каждого домена</small>
</div>
</details>
<details class="dnsrow">
<summary>
<div>
<b>NextDNS</b>
<small>45.90.28.0 · DoT</small>
</div>
<svg viewBox="0 0 260 40" preserveAspectRatio="none">
<line x1="0" x2="0" y1="0" y2="40" class="gridline"/>
<line x1="41" x2="41" y1="0" y2="40" class="gridline"/>
<line x1="87" x2="87" y1="0" y2="40" class="gridline"/>
<line x1="128" x2="128" y1="0" y2="40" class="gridline"/>
<line x1="173" x2="173" y1="0" y2="40" class="gridline"/>
<line x1="215" x2="215" y1="0" y2="40" class="gridline"/>
<line x1="260" x2="260" y1="0" y2="40" class="gridline"/>
<circle cx="128.3" cy="7" r="2.6" class="dot"/>
<circle cx="133.7" cy="14" r="2.6" class="dot"/>
<circle cx="138.3" cy="21" r="2.6" class="dot"/>
<circle cx="140.7" cy="28" r="2.6" class="dot"/>
<circle cx="143.6" cy="9" r="2.6" class="dot"/>
<circle cx="145.9" cy="16" r="2.6" class="dot"/>
<circle cx="151.1" cy="23" r="2.6" class="dot"/>
<circle cx="155.4" cy="30" r="2.6" class="dot"/>
<line x1="140.7" x2="140.7" y1="4" y2="36" class="median"/>
<path d="M183.8 5h8l-4 7Z" class="p95"/>
</svg>
<b>42</b>
<b>147</b>
</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span>42 мс · 20/20</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span>147 мс · 20/20</span>
</div>
<small>Подробная статистика каждого домена</small>
</div>
</details>
<details class="dnsrow">
<summary>
<div>
<b>Mullvad</b>
<small>194.242.2.2 · DoT</small>
</div>
<svg viewBox="0 0 260 40" preserveAspectRatio="none">
<line x1="0" x2="0" y1="0" y2="40" class="gridline"/>
<line x1="41" x2="41" y1="0" y2="40" class="gridline"/>
<line x1="87" x2="87" y1="0" y2="40" class="gridline"/>
<line x1="128" x2="128" y1="0" y2="40" class="gridline"/>
<line x1="173" x2="173" y1="0" y2="40" class="gridline"/>
<line x1="215" x2="215" y1="0" y2="40" class="gridline"/>
<line x1="260" x2="260" y1="0" y2="40" class="gridline"/>
<circle cx="137.8" cy="7" r="2.6" class="dot"/>
<circle cx="143.1" cy="14" r="2.6" class="dot"/>
<circle cx="147.8" cy="21" r="2.6" class="dot"/>
<circle cx="150.1" cy="28" r="2.6" class="dot"/>
<circle cx="153.0" cy="9" r="2.6" class="dot"/>
<circle cx="155.4" cy="16" r="2.6" class="dot"/>
<circle cx="160.6" cy="23" r="2.6" class="dot"/>
<circle cx="164.9" cy="30" r="2.6" class="dot"/>
<line x1="150.1" x2="150.1" y1="4" y2="36" class="median"/>
<path d="M192.1 5h8l-4 7Z" class="p95"/>
</svg>
<b>54</b>
<b>183</b>
</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span>54 мс · 20/20</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span>183 мс · 20/20</span>
</div>
<small>Подробная статистика каждого домена</small>
</div>
</details>
<details class="dnsrow">
<summary>
<div>
<b>Quad9 Unfiltered</b>
<small>9.9.9.10 · DoT</small>
</div>
<svg viewBox="0 0 260 40" preserveAspectRatio="none">
<line x1="0" x2="0" y1="0" y2="40" class="gridline"/>
<line x1="41" x2="41" y1="0" y2="40" class="gridline"/>
<line x1="87" x2="87" y1="0" y2="40" class="gridline"/>
<line x1="128" x2="128" y1="0" y2="40" class="gridline"/>
<line x1="173" x2="173" y1="0" y2="40" class="gridline"/>
<line x1="215" x2="215" y1="0" y2="40" class="gridline"/>
<line x1="260" x2="260" y1="0" y2="40" class="gridline"/>
<circle cx="141.7" cy="7" r="2.6" class="dot"/>
<circle cx="147.1" cy="14" r="2.6" class="dot"/>
<circle cx="151.8" cy="21" r="2.6" class="dot"/>
<circle cx="154.1" cy="28" r="2.6" class="dot"/>
<circle cx="157.0" cy="9" r="2.6" class="dot"/>
<circle cx="159.4" cy="16" r="2.6" class="dot"/>
<circle cx="164.5" cy="23" r="2.6" class="dot"/>
<circle cx="168.8" cy="30" r="2.6" class="dot"/>
<line x1="154.1" x2="154.1" y1="4" y2="36" class="median"/>
<path d="M189.3 5h8l-4 7Z" class="p95"/>
</svg>
<b>60</b>
<b>170</b>
</summary>
<div class="detailbody">
<div class="line">
<span>youtube.com</span>
<span>60 мс · 20/20</span>
</div>
<div class="line">
<span>i.ytimg.com</span>
<span>170 мс · 20/20</span>
</div>
<small>Подробная статистика каждого домена</small>
</div>
</details>
<small>Логарифмическая шкала · мс</small>
<div class="line">
<small class="accent">● Отдельный запрос</small>
<small>│ P50</small>
<small class="warn">▼ P95</small>
</div>
</div>
</div>
</div>
````

### D.4 — #dnsparams: Домены и запросы

Родительская вкладка: `dns`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<button class="item" data-go="domainedit">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Список доменов</b>
<small>DNSBench Research · 18</small>
</span>
<span class="trail">›</span>
</button>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>A</label>
<label class="chip">
<input type="checkbox" >AAAA</label>
</div>
<div class="formgrid">
<label class="field">
<small>Повторы</small>
<input value="20">
</label>
<label class="field">
<small>Тайм-аут, мс</small>
<input value="3000">
</label>
<label class="field">
<small>Параллельность</small>
<input value="1">
</label>
<label class="field">
<small>Прогрев</small>
<input value="2">
</label>
</div>
<p class="accent">5 × 18 × 20 = 1800 основных + 180 прогревочных</p>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>Заводские параметры</button>
<button class="btn primary" data-go="dns">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
````

### D.4 — #dnshistory: История DNS Benchmark

Родительская вкладка: `dns`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<button class="item" data-go="dns">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>ASARTA · DoT</b>
<small>5 резолверов · 1800 запросов</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="dns">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>T2 · DoT</b>
<small>5 резолверов · 1800 запросов</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>Экспорт CSV / JSON</button>
</div>
````

### D.4 — #white: Белые списки

Родительская вкладка: `white`.

Примечание оригинала: Три состояния: не обнаружены (зелёный), обнаружены признаки (красный), недостаточно данных (янтарный). Пример — мобильный маршрут без VPN, а не реальный тест.

````html
<div class="card ">
<h3>Параметры подключения</h3>
<div class="line">
<span>
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 8a16 16 0 0 1 20 0M5 12a11 11 0 0 1 14 0m-11 4a6 6 0 0 1 8 0m-4 4h.01"/>
</svg> T2 · LTE</span>
<span class="accent">Без VPN</span>
</div>
<small>Интернет доступен · маршрут тестирования: мобильная сеть</small>
</div>
<div class="powerarea">
<svg class="waves" viewBox="0 0 600 130" preserveAspectRatio="none">
<path d="M0 65 Q75 0 150 65 T300 65 T450 65 T600 65"/>
<path d="M0 65 Q75 130 150 65 T300 65 T450 65 T600 65"/>
</svg>
<button class="power">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>
<b>Запустить проверку</b>
</button>
</div>
<div class="card successcard">
<div class="verdict">
<span>
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3 3 7v5c0 5 5 8 9 10 4-2 9-5 9-10V7Z"/>
</svg>
</span>
<strong>Белые списки не обнаружены</strong>
<small>Все контрольные группы преимущественно доступны</small>
</div>
</div>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>
<strong>118 / 120</strong>
<small>Доступно</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>397 мс</strong>
<small>Средняя задержка</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>
<strong>98,3%</strong>
<small>Доля доступных</small>
</div>
</div>
<details>
<summary>Контрольная группа РФ <span class="accent">32/32</span>
</summary>
<div class="detailbody">
<div class="line">
<span>vk.ru</span>
<span class="accent">✓ 215 мс</span>
</div>
<small>Раскрываемый список всех ресурсов, статусов и задержек.</small>
</div>
</details>
<details>
<summary>Другие российские ресурсы <span class="accent">31/33</span>
</summary>
<div class="detailbody">
<div class="line">
<span>habr.com</span>
<span class="accent">✓ 215 мс</span>
</div>
<small>Раскрываемый список всех ресурсов, статусов и задержек.</small>
</div>
</details>
<details>
<summary>Нейтральные зарубежные ресурсы <span class="accent">55/55</span>
</summary>
<div class="detailbody">
<div class="line">
<span>github.com</span>
<span class="accent">✓ 215 мс</span>
</div>
<small>Раскрываемый список всех ресурсов, статусов и задержек.</small>
</div>
</details>
<details>
<summary>Пользовательские ресурсы <span class="accent">0</span>
</summary>
<div class="detailbody">
<div class="line">
<span>Нет пользовательских ресурсов</span>
<span class="accent">✓ 215 мс</span>
</div>
<small>Раскрываемый список всех ресурсов, статусов и задержек.</small>
</div>
</details>
<button class="btn full" data-go="whiteparams">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v3m0 12v3M3 12h3m12 0h3M5.6 5.6l2 2m8.8 8.8 2 2m0-12.8-2 2m-8.8 8.8-2 2M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10"/>
</svg>Изменить ресурсы</button>
<button class="item" data-go="whitehistory">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>История тестов</b>
<small>Результаты по сетям и датам</small>
</span>
<span class="trail">›</span>
</button>
````

### D.4 — #whiteparams: Ресурсы и параметры теста

Родительская вкладка: `white`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Контрольные группы</h3>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Контрольная группа РФ</b>
<small>32 ресурса</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Другие российские ресурсы</b>
<small>33 ресурса</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Нейтральные зарубежные ресурсы</b>
<small>55 ресурсов</small>
</span>
<span class="trail">›</span>
</button>
<h3>Пользовательские ресурсы</h3>
<textarea placeholder="example.com
Один ресурс на строку">
</textarea>
<button class="btn primary" data-go="white">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
<div class="card ">
<h3>Состояния результата</h3>
<p class="accent">✓ Белые списки не обнаружены</p>
<p class="bad">! Обнаружены признаки белых списков</p>
<p class="warn">? Недостаточно данных</p>
</div>
````

### D.4 — #whitehistory: История белых списков

Родительская вкладка: `white`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<button class="item" data-go="white">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3 3 7v5c0 5 5 8 9 10 4-2 9-5 9-10V7Z"/>
</svg>
</span>
<span class="grow">
<b>T2 · LTE · без VPN</b>
<small>Белые списки не обнаружены · демонстрация</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="white">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>Wi-Fi · VPN</b>
<small>Недостаточно данных · демонстрация</small>
</span>
<span class="trail">›</span>
</button>
</div>
````

### D.4 — #tools: Инструменты

Родительская вкладка: `tools`.

Примечание оригинала: Все дочерние экраны возвращают во вкладку Инструменты. Остановка приложения — отдельная операция.

````html
<div class="card ">
<h3>Резервная копия настроек</h3>
<p class="muted">Импорт, экспорт и сброс конфигурации</p>
<div class="stats">
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 16V4m-5 5 5-5 5 5M4 16v5h16v-5"/>
</svg>Импорт</button>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>Экспорт</button>
<button class="btn danger" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>Сброс</button>
</div>
</div>
<button class="item" data-go="data">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6c0-4 18-4 18 0v12c0 4-18 4-18 0ZM3 6c0 4 18 4 18 0M3 12c0 4 18 4 18 0"/>
</svg>
</span>
<span class="grow">
<b>Управление данными</b>
<small>База, история, кэш и автоматическая очистка</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="diagnostics">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 12h5l3-7 4 14 3-7h5"/>
</svg>
</span>
<span class="grow">
<b>Диагностика</b>
<small>Проверка работы сети и приложения</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="ping">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>Измерение задержек</b>
<small>Тестирование качества соединения</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="diagnostics">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 3h10l4 4v14H5Zm9 0v5h5M8 12h8m-8 4h8"/>
</svg>
</span>
<span class="grow">
<b>Сохранить сводку без личных данных</b>
<small>Диагностический отчёт</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="vpn">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>Управление VPN и прокси</b>
<small>Параметры сетевого подключения</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="licenses">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m8 6-6 6 6 6m8-12 6 6-6 6M14 3l-4 18"/>
</svg>
</span>
<span class="grow">
<b>Исходный код и лицензии</b>
<small>Информация о проекте</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn danger full" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h14v14H5Z"/>
</svg>Остановить приложение</button>
````

### D.4 — #data: Управление данными

Родительская вкладка: `tools`.

Примечание оригинала: Размеры условные. Лимиты и сроки — предварительные заводские рекомендации NE-R3-008.

````html
<div class="card ">
<div class="storage">
<div class="donut">
<b>186</b>
<small>МБ занято</small>
</div>
<div class="grow">
<small>Лимит управляемых данных</small>
<strong>512 МБ</strong>
<div class="bar">
<i style="width:36.3%">
</i>
</div>
<small>36,3% использовано</small>
</div>
</div>
<hr>
<div class="line">
<span>
<i class="key" style="background:#13dca0">
</i>Лаборатория</span>
<b>64 МБ</b>
</div>
<div class="line">
<span>
<i class="key" style="background:#26c6ee">
</i>Мониторинг</span>
<b>42 МБ</b>
</div>
<div class="line">
<span>
<i class="key" style="background:#9270ef">
</i>Стратегии и настройки</span>
<b>28 МБ</b>
</div>
<div class="line">
<span>
<i class="key" style="background:#568df0">
</i>История тестов</span>
<b>24 МБ</b>
</div>
<div class="line">
<span>
<i class="key" style="background:#e9b558">
</i>Логи</span>
<b>16 МБ</b>
</div>
<div class="line">
<span>
<i class="key" style="background:#f17676">
</i>Кэш</span>
<b>12 МБ</b>
</div>
</div>
<div class="card ">
<h3>Автоматическое обслуживание</h3>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>Автоматическая очистка</label>
</div>
<button class="item" data-go="retention">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6c0-4 18-4 18 0v12c0 4-18 4-18 0ZM3 6c0 4 18 4 18 0M3 12c0 4 18 4 18 0"/>
</svg>
</span>
<span class="grow">
<b>Лимит хранилища</b>
<small>512 МБ · кэш 32 МБ</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="cleanup">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M10 3a7 7 0 1 0 0 14 7 7 0 0 0 0-14m5 12 6 6"/>
</svg>
</span>
<span class="grow">
<b>Анализ хранилища</b>
<small>Оценить освобождаемое пространство</small>
</span>
<span class="trail">›</span>
</button>
</div>
<button class="item" data-go="retention">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>Настройка сроков хранения</b>
<small>Отдельно для каждой истории</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="cleanup">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3 3 7v5c0 5 5 8 9 10 4-2 9-5 9-10V7Z"/>
</svg>
</span>
<span class="grow">
<b>Защищённые данные</b>
<small>Стратегии, настройки, закреплённые записи</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="history">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 12a9 9 0 1 1 3 7M3 4v8h8m1-5v5l4 2"/>
</svg>
</span>
<span class="grow">
<b>Управление историей</b>
<small>Просмотр и удаление выбранных записей</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>
</span>
<span class="grow">
<b>Резервная копия базы</b>
<small>Экспорт и восстановление</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="cleanup">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 3h10l4 4v14H5Zm9 0v5h5M8 12h8m-8 4h8"/>
</svg>
</span>
<span class="grow">
<b>Журнал очистки</b>
<small>Последняя очистка: сегодня</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary full" data-go="cleanup">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Безопасная очистка</button>
````

### D.4 — #retention: Настройки хранения

Родительская вкладка: `tools`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Автоматическое обслуживание</h3>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>Очистка кэша</label>
<label class="chip">
<input type="checkbox" checked>Удаление просроченной истории</label>
<label class="chip">
<input type="checkbox" checked>Агрегация статистики</label>
<label class="chip">
<input type="checkbox" checked>Защита лучших стратегий</label>
<label class="chip">
<input type="checkbox" checked>Защита закреплённых записей</label>
<label class="chip">
<input type="checkbox" checked>Обслуживание при зарядке</label>
<label class="chip">
<input type="checkbox" checked>Уведомления о нехватке памяти</label>
</div>
<div class="formgrid">
<label class="field">
<small>Лимит данных, МБ</small>
<input value="512">
</label>
<label class="field">
<small>Лимит кэша, МБ</small>
<input value="32">
</label>
</div>
</div>
<div class="card ">
<h3>Сроки хранения</h3>
<label class="field">
<small>Сводки лаборатории</small>
<input value="180 дней">
</label>
<label class="field">
<small>Подробности лаборатории</small>
<input value="14 дней">
</label>
<label class="field">
<small>Неудачные кандидаты — подробности</small>
<input value="7 дней">
</label>
<label class="field">
<small>Ручные тесты стратегий</small>
<input value="30 дней">
</label>
<label class="field">
<small>DNS — подробные / сводки</small>
<input value="7 / 90 дней">
</label>
<label class="field">
<small>Белые списки</small>
<input value="90 дней">
</label>
<label class="field">
<small>Измерение задержек</small>
<input value="30 дней">
</label>
<label class="field">
<small>Мониторинг — исходные / агрегаты</small>
<input value="7 / 90 дней">
</label>
<label class="field">
<small>Логи / кэш / журнал</small>
<input value="7 дней / 24 ч / 30 дней">
</label>
<button class="btn primary" data-go="data">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
````

### D.4 — #cleanup: Безопасная очистка

Родительская вкладка: `tools`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Предварительный анализ</h3>
<strong class="accent">38 МБ можно освободить</strong>
<div class="line">
<span>Устаревший кэш</span>
<b>12 МБ</b>
</div>
<div class="line">
<span>Просроченные логи</span>
<b>10 МБ</b>
</div>
<div class="line">
<span>Неактуальные измерения</span>
<b>16 МБ</b>
</div>
<hr>
<p class="accent">✓ Сохранённые стратегии и активные исследования защищены</p>
<button class="btn primary" data-go="data">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Подтвердить очистку</button>
</div>
<div class="card ">
<h3>Журнал очистки</h3>
<small>Здесь отображаются время, категории и реально освобождённое место.</small>
</div>
````

### D.4 — #ping: Измерение задержек

Родительская вкладка: `tools`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Контрольные ресурсы</h3>
<div class="chips">
<label class="chip">
<input type="checkbox" checked>YouTube Universal</label>
<label class="chip">
<input type="checkbox" >Telegram Universal</label>
<label class="chip">
<input type="checkbox" >Discord Universal</label>
<label class="chip">
<input type="checkbox" >Instagram Universal</label>
<label class="chip">
<input type="checkbox" >Speedtest Universal</label>
<label class="chip">
<input type="checkbox" >Cloudflare Universal</label>
</div>
<label class="field">
<small>Повторы</small>
<input value="3">
</label>
<button class="btn primary" >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m7 4 14 8-14 8Z"/>
</svg>Начать измерение</button>
</div>
<div class="stats">
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>42 мс</strong>
<small>Медиана P50</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18m0 4v5l4 2"/>
</svg>
<strong>83 мс</strong>
<small>P95</small>
</div>
<div class="card stat">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 12h5l3-7 4 14 3-7h5"/>
</svg>
<strong>1,2%</strong>
<small>Ошибки</small>
</div>
</div>
<div class="card ">
<h3>Результаты по ресурсам</h3>
<div class="line">
<b>youtube.com</b>
<div class="bar grow">
<i style="width:36%">
</i>
</div>
<span>36 мс</span>
</div>
<div class="line">
<b>youtubei.googleapis.com</b>
<div class="bar grow">
<i style="width:41%">
</i>
</div>
<span>41 мс</span>
</div>
<div class="line">
<b>i.ytimg.com</b>
<div class="bar grow">
<i style="width:49%">
</i>
</div>
<span>49 мс</span>
</div>
<div class="line">
<b>manifest.googlevideo.com</b>
<div class="bar grow">
<i style="width:42%">
</i>
</div>
<span>42 мс</span>
</div>
<svg class="chart" viewBox="0 0 520 156">
<g class="gridlines">
<path d="M40 15H510"/>
<text x="1" y="19">100%</text>
<path d="M40 48H510"/>
<text x="1" y="52">95%</text>
<path d="M40 81H510"/>
<text x="1" y="85">90%</text>
<path d="M40 114H510"/>
<text x="1" y="118">85%</text>
</g>
<path class="area" d="M40 30 70 28 100 32 130 29 160 42 190 58 220 92 250 64 280 41 310 25 340 30 370 35 400 20 430 25 460 28 510 24 V114H40Z"/>
<path class="linegraph" d="M40 30 70 28 100 32 130 29 160 42 190 58 220 92 250 64 280 41 310 25 340 30 370 35 400 20 430 25 460 28 510 24"/>
<g class="gridlines">
<text x="40" y="145">00:00</text>
<text x="180" y="145">08:00</text>
<text x="340" y="145">16:00</text>
<text x="478" y="145">24:00</text>
</g>
</svg>
</div>
<button class="btn " >
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>Экспорт</button>
````

### D.4 — #diagnostics: Диагностика

Родительская вкладка: `tools`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Состояние компонентов</h3>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>Сетевой маршрут</b>
<small>VPN · ASARTA</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 12a8 8 0 0 1 16 0M8 12a4 4 0 0 1 8 0M12 12v8M9 20h6"/>
</svg>
</span>
<span class="grow">
<b>DNS</b>
<small>Системный / фактический маршрут</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M2 12h5l3-7 4 14 3-7h5"/>
</svg>
</span>
<span class="grow">
<b>Сетевое ядро</b>
<small>Состояние службы</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 3h10l4 4v14H5Zm9 0v5h5M8 12h8m-8 4h8"/>
</svg>
</span>
<span class="grow">
<b>Последняя ошибка</b>
<small>Нет актуальных данных</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary" data-go="tools">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>
</svg>Сохранить сводку без личных данных</button>
</div>
````

### D.4 — #vpn: Управление VPN и прокси

Родительская вкладка: `tools`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>Сетевое подключение</h3>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3 3 7v5c0 5 5 8 9 10 4-2 9-5 9-10V7Z"/>
</svg>
</span>
<span class="grow">
<b>Режим</b>
<small>VPN</small>
</span>
<span class="trail">›</span>
</button>
<label class="field">
<small>Прослушиваемый IP</small>
<input value="127.0.0.1">
</label>
<label class="field">
<small>Порт</small>
<input value="1080">
</label>
<button class="item" data-go="routing">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 5h4v4H5ZM15 15h4v4h-4ZM9 7h8v8M7 9v8h8"/>
</svg>
</span>
<span class="grow">
<b>Маршрутизация по приложениям</b>
<small>Настроить</small>
</span>
<span class="trail">›</span>
</button>
<button class="btn primary" data-go="tools">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Сохранить</button>
</div>
````

### D.4 — #licenses: Исходный код и лицензии

Родительская вкладка: `tools`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<h3>NetEvolve</h3>
<p class="muted">Информация о проекте</p>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m8 6-6 6 6 6m8-12 6 6-6 6M14 3l-4 18"/>
</svg>
</span>
<span class="grow">
<b>Исходный код</b>
<small>Репозиторий проекта</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M5 3h10l4 4v14H5Zm9 0v5h5M8 12h8m-8 4h8"/>
</svg>
</span>
<span class="grow">
<b>Лицензии</b>
<small>Сторонние компоненты и уведомления</small>
</span>
<span class="trail">›</span>
</button>
</div>
````

### D.4 — #settings: Настройки

Родительская вкладка: `home`.

Примечание оригинала: Без разделов ByeDPI, «О приложении» и фильтра приложений. Функции перенесены в соответствующие экраны.

````html
<div class="card ">
<h3>Общие</h3>
<button class="item" data-go="language">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M3 12h18M12 3c-6 5-6 13 0 18 6-5 6-13 0-18"/>
</svg>
</span>
<span class="grow">
<b>Язык</b>
<small>Русский / English</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="theme">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M21 13A9 9 0 0 1 11 3a9 9 0 1 0 10 10"/>
</svg>
</span>
<span class="grow">
<b>Тема</b>
<small>Как в системе (по умолчанию)</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" data-go="vpn">
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M12 3 3 7v5c0 5 5 8 9 10 4-2 9-5 9-10V7Z"/>
</svg>
</span>
<span class="grow">
<b>Режим</b>
<small>VPN</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M4 12a8 8 0 0 1 16 0M8 12a4 4 0 0 1 8 0M12 12v8M9 20h6"/>
</svg>
</span>
<span class="grow">
<b>Частный DNS</b>
<small>Системный / выбранный адрес</small>
</span>
<span class="trail">›</span>
</button>
<div class="chips">
<label class="chip">
<input type="checkbox" >IPv6</label>
</div>
</div>
<div class="card ">
<h3>Автоматизация</h3>
<div class="chips">
<label class="chip">
<input type="checkbox" >Автозапуск при включении устройства</label>
<label class="chip">
<input type="checkbox" >Автоподключение при открытии NetEvolve</label>
</div>
</div>
<div class="card ">
<h3>Прокси</h3>
<label class="field">
<small>Прослушиваемый IP</small>
<input value="127.0.0.1">
</label>
<label class="field">
<small>Порт</small>
<input value="1080">
</label>
</div>
<div class="card ">
<h3>Разрешения</h3>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m13 2-9 12h7l-1 8 10-13h-7Z"/>
</svg>
</span>
<span class="grow">
<b>Оптимизация батареи</b>
<small>Настроить</small>
</span>
<span class="trail">›</span>
</button>
<button class="item" >
<span class="tileicon">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="M3 6h7l2 3h9v12H3Z"/>
</svg>
</span>
<span class="grow">
<b>Доступ к файлам</b>
<small>Предоставить доступ при необходимости</small>
</span>
<span class="trail">›</span>
</button>
</div>
````

### D.4 — #theme: Тема

Родительская вкладка: `home`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<label class="choice">
<input type="radio" name="theme" checked> Как в системе (по умолчанию)</label>
<label class="choice">
<input type="radio" name="theme"> Светлая</label>
<label class="choice">
<input type="radio" name="theme"> Тёмная</label>
<button class="btn primary" data-go="settings">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Готово</button>
</div>
````

### D.4 — #language: Язык

Родительская вкладка: `home`.

Примечание оригинала: Не задано.

````html
<div class="card ">
<label class="choice">
<input type="radio" name="lang" checked> Русский</label>
<label class="choice">
<input type="radio" name="lang"> English</label>
<button class="btn primary" data-go="settings">
<svg class="ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
<path d="m4 12 5 5L20 6"/>
</svg>Готово</button>
</div>
````

### D.4 — #references: Исходные эталоны

Родительская вкладка: `home`.

Примечание оригинала: При расхождениях: последние явные требования R3 важнее старых макетов. Логотип — N с орбитами, а не колба. Старые макеты используются только для компоновки и палитры.

````html
<div class="card ">
<h3>Утверждённая тёмная компоновка</h3>
<img class="refimg" src="REFERENCE_ASSET_IMG-02">
</div>
<div class="card ">
<h3>Утверждённая светлая палитра</h3>
<img class="refimg" src="REFERENCE_ASSET_IMG-03">
</div>
<div class="card ">
<h3>Утверждённый обзор пяти вкладок</h3>
<img class="refimg" src="REFERENCE_ASSET_IMG-04">
</div>
<div class="card ">
<h3>Утверждённый логотип</h3>
<img class="refimg" src="REFERENCE_ASSET_IMG-05">
</div>
<div class="card ">
<h3>Утверждённый DNS Benchmark — точный исходный макет</h3>
<img class="refimg" src="REFERENCE_ASSET_IMG-06">
</div>
````

## D.5. Встроенные визуальные ресурсы оригинала

Оригинал содержит 7 вхождений data URI, 6 уникальных изображений. Полезные для текстового поиска CSS и HTML не требуют дублирования больших строк Base64. Поэтому в базе сохранены ссылки-идентификаторы, размеры и контрольные суммы декодированных изображений; сами изображения находятся в неизменённом оригинальном HTML.

| Идентификатор | Формат | Байты | SHA-256 декодированного изображения | Вхождений |
|---|---|---:|---|---:|
| `IMG-01` | webp | 44916 | `0f0ac152e894a9d381cc38eab51f911ef7499d169aab777251b746526b2e1ab1` | 2 |
| `IMG-02` | webp | 169604 | `b94449099be223db369afb0f1608ee05ea7119f2ed4a5bfa256a99770f46149f` | 1 |
| `IMG-03` | webp | 179302 | `dc6779cfc7c8ba32f54ed7002fc8b5ec3235f25ecb45db2b5acd891d1f60e739` | 1 |
| `IMG-04` | webp | 278602 | `25b65cfbbed48d5e0782897e6b82b3f6603d1a47e2348506cd6c18bc4bf5a97d` | 1 |
| `IMG-05` | webp | 77956 | `4b9399106cc51802b8eddd7d51e878b78b4ded2c534a7d54f20a18ca4bf2a159` | 1 |
| `IMG-06` | webp | 78824 | `796074db9faaa34e38ba549e088e25d337ca398fbb22603d5bb2fd824d0c4094` | 1 |

**SHA-256 оригинального HTML:** `b8f37737aafca49c315f2b2defdedaf1a2812bc34fe868a66be431697e8d0b09`. Размер: 1303673 байта. Проверено при создании базы.

---

# Часть E. Инвентаризация исходников и границы достоверности

## E.1. Включённые источники

| Исходник | Объём | SHA-256 исходника | Что включено |
|---|---:|---|---|
| `NetEvolve_Transfer_R4_2026-12-07(1).md` | 92850 Б | `68c990ada504550444ca4ff4a2da672d735ea1e8c2808902384b21184d33eeb8` | Полный текст, A |
| `ByeByeDPI.txt` | 66947 Б | `59cf4d0f6d4380e631e12595c5d0b812a87ef564c0fbc069a53cacee5c57145a` | Полный текст, B |
| `ByeByeDPI_Work_2026-12-05.md` | 48864 Б | `349c570d69c010eb8566705116657ef54235f1ee941a24d031aaf8a6a4eace2a` | Полный текст, C |
| `NetEvolve_UI_Reference_R3.html` | 1303673 Б | `b8f37737aafca49c315f2b2defdedaf1a2812bc34fe868a66be431697e8d0b09` | Читаемая структура/CSS/36 экранов, D; изображения остаются в оригинале |

Первоначально HTML не удавалось получить как оригинальное бинарное вложение. При подготовке этой версии базы он получен через текстовое представление из библиотеки. Совпадение SHA-256 доказывает идентичность полученного файла эталонному хешу из документа переноса. Оригинал не изменялся, приложение не запускалось и визуальный аудит APK не повторялся.

## E.2. Журнал ошибок

В библиотеке найден `netevolve-logs.txt`. Доступное текстовое представление: 75025 байт, SHA-256 `310d93bcadb6880455f48990e62fff95aa968ae04b81649756db1b322f0b9537`. Это не полный ранее описанный журнал: доступный текст охватывает участок приблизительно 21:11:26–21:15:13 07.12 и не содержит пяти аварий 21:20–21:28, указанных в A.6.1. Ранее зафиксированные выводы сохраняются в A.6.1 с их исходной атрибуцией, но независимо перепроверить полный стек исключений в этой сессии нельзя. Сырой журнал не включён в текстовую базу: его доступный фрагмент неполон и требует проверки на чувствительные данные перед передачей.

## E.3. Недоступные оригиналы

В текущих вложениях и результатах поиска не обнаружены доступные оригиналы `NetEvolve_Round3.zip`, полного переносимого ZIP, APK 1824, сравнительного APK 1823, отдельного статического аудита `NetEvolve_Audit_R3_1824.md`, `SCREEN_MATRIX.tsv`, десяти точных файлов пресетов, исходных скриншотов/видео, архивов позднейших исследований и полного исходного кода проекта. Не утверждать, что они отсутствуют у владельца или в другом чате. Их содержание известно лишь в пределах доступных текстовых материалов. Точные пресеты нельзя восстановить подменой историческими списками.

По R4 сохранены текстовые требования и оригинальная концепция R4-007 из предоставленного файла. Отдельные исходные макеты R4-001, 005 и 006 и их точная геометрия не получены. Не выдавать описания за оригинальные изображения.

Для финального пакета Codex и строгой визуальной/функциональной приёмки требуются подлинные оригиналы, перечисленные в A.10, и фактический доступ к репозиторию. Отсутствие оригиналов не означает отмену ни одного требования.

## E.4. Проверки при сборке этой базы

- Полные тексты A, B и C включены дословно; программно проверено их присутствие в итоговом файле.
- Оригинальный HTML проверен по SHA-256; распознаны все 36 ключей экранов и 7 вхождений изображений.
- Данные изображения намеренно не дублированы, чтобы не превращать текстовую базу в массив Base64. Для визуального сравнения необходим оригинал.
- Не проводились новые сетевые замеры, сборка, изменение APK/репозитория, повторный аудит исполнения, пересчёт исторических экспериментов или закрытие дефектов.
- Регламент в разделе 0 — организационная структура этой базы, не новая функциональная правка R4.

**Историческая точка продолжения версии 1.0.0:** NE-R4-008; R4 был открыт. Актуальный статус см. часть F и заголовок.

Конец исходного среза базы 1.0.0; актуальная редакция 1.1.0 — начало документа и часть F.

# Точка продолжения R10

Ветка `netevolve/round9`. Действующее [ТЗ R10](updates/NE-R10-001/NetEvolve_R10_Consolidated_TZ_v1.0.md), [матрица](R9_ACCEPTANCE.tsv), [состояние](R9_PROGRESS.md) и [ворота](R9_RELEASE_GATES.tsv). Исходник 1837 `2a8176994234baed15c49724f532a02e48edcf20`. Локальный BT14 Manual подтверждён владельцем на Huawei 8/8 за 6,684 с (`e09c03ec-9127-4af1-ac33-141dccdec780`). Сохранены точный ручной допуск, preflight и очистка. Это доказательство не используется для допуска Adaptive во внешней сети.

## Текущая задача 01 · этап A

Действует [генеральный план восстановления](updates/NE-R10-001/NetEvolve_R10_Reconstruction_Master_Plan_v1.0.md). `MASTER_01` в [реестре](R9_ACCEPTANCE.tsv) содержит 24 критерия. Задача 01 остаётся первой по приоритету; после исчерпания её доступных работ физические блокеры не запрещают независимые работы 02–06 по очереди. Открытые критерии сохраняются до обязательной приёмки. Диагностическая [APK 1843](R9_PROGRESS.md#тестовая-apk-1843) из `5486c69` содержит BT04 rev.2 и исправления стандартного контроля. APK 1842 остаётся базой последнего полевого воспроизведения. История предыдущей очереди сохранена в Git.

Физические результаты 1842 сохранены в [отчёте](R9_PROGRESS.md#huawei--диагностика-apk-1842). Для `01-A04` и `01-A12` нужен повтор BT04 rev.2 на Huawei и отдельная проверка внешних ресурсов. Для `01-A02` проверить неизменную сеть, успешный прямой контроль, причину отказа worker, новый attempt ID при повторе или запасной endpoint на открытии. Серии без корректного закрытия должны оставаться исключёнными.

Независимый следующий шаг `01-A08`: кандидат отделения shadow-чтения от первого скрининга подготовлен на базе 62ded411; см. новый раздел R9_PROGRESS. Запустить ResearchRunnerTest и ResearchShadowReadTest в Gradle, затем проверить production read-only SQLite, смену epoch/сети и отмену, отрицательный контроль старого поведения и интеграционный BT04. Не засчитывать host harness помощника как полный PASS критерия. После этого отдельно устранить блокирование запуска синхронными операциями epoch/replay, не ослабляя provenance. Жёсткий запрет допуска уже проверяется перед обращением к Memory.

Для физической проверки `01-A02`, `01-A05`, `01-A07` и `01-A10` открыть стандартный режим без пользовательского JSON на Huawei. Сначала короткий анализ нескольких стратегий и создание с Manual 1, затем Manual 2 при достаточном числе кандидатов. Увеличивать до Manual 8 после пригодных результатов в первых прогонах. Сохранять Run ID, версию, сеть, этап и причину остановки, `BEFORE` и `AFTER`, тип отказа и факт перехода от контроля к скринингу, перекрытие задачи двух исполнителей, число валидных/частично отклонённых серий и освобождение ресурсов. При неожиданном завершении сохранить полный диагностический ZIP перед повтором. Подтверждение BT14 Manual 1837 относится к локальному изолированному стенду.

## Повторяемая сборка

В Cloud использовать Gradle Wrapper, сохранённый SDK/NDK и полный SHA через `-PnetevolveSourceCommit`. При ограничении диска временный каталог JVM можно направить в /dev/shm внутри одной shell-сессии. Проверять доставляемый APK командой `python3 scripts/check-r9-apk.py <APK> <Android build-tools 35.0.0> --delivery`. Проверять регистр командами `scripts/check-r9-completion.py --validate`, `--minimum`, `--release`. Не смешивать тестовую сборку инструментария и прохождение на физическом Android.

Облачный выпуск 1838 собран из `03c6f72ee8b789e593ba2fee4fcb576238cc3dfe`. Проверки и SHA-256 перечислены в [R9_PROGRESS](R9_PROGRESS.md#apk-1838).

## После аудита 1838

Коммит `689ccdc` защищает агрегаты Evolution Gate и валидирует обязательные поля fixture-входа. Хостовые доказательства интерфейсного среза APK 1840 сохранены в [отчёте](R9_PROGRESS.md#тестовая-apk-1840). Незавершённый квалифицируемый holdout BT15 сохранён в этапе C задачи 01, запуск после готовности фундамента.

## Доставка APK и автономная разработка (10.12.2026)

Не ждать отдельного разрешения владельца для доступной разработки и исправлений. Физическая приёмка остаётся отдельной задачей Huawei. В ветке кандидата 01-A08 исправлен блокер CI (setup-java SemVer), передача SHA и проверка пригодности подписи, versionCode 1844. Проверить новый Android Lab, затем исправить обнаруженные compile/test ошибки; подписанную совместимую APK выдавать только после проверки --delivery и SHA-256. Синхронный startup epoch/replay остаётся следующим независимым участком. Не заменять существующий ключ подписи. До появления проверенного APK 1844 последней известной доставленной сборкой остаётся 1843.

Следующий CI-блокер: отсутствие sdkmanager на ubuntu-24.04, подтверждённое запусками 48570718589/48570741083; добавлен явный bootstrap SDK с проверкой SHA-256. Проверить следующий прогон, не повторять старый дефект JDK.

CI на 687e897 (48571468498/48571485069) успешно завершил Gradle и создал 1844 CI-only, сертификат не совместим с установленной версией. Не выдавать CI-only как update. Новый постоянный ключ доступен владельцу; необходима миграция с backup/restore и отдельным согласованием разрушительного действия. Новый кандидат 01-A08 исключает DB epoch/replay/write для Standard; Strict ещё требует изоляции startup/replay/write и проверки stale epoch. Запустить новые тесты, проверить artifact локальных инструментов подписи, подготовить миграционный APK только после фактической проверки.

Выдана проверенная миграционная APK 1844 из 687e897, подписана новым постоянным ключом; полная запись SHA/проверок в R9_PROGRESS. Старый APK ещё не мигрирован: проверить резервные копии перед любым удалением и отдельно подтвердить переход; не изменять distributedSignerSha256 до подтверждения. Следующая сборка 1845 включает изменение 7e27631 (Standard не открывает Memory). Следующий шаг: результаты CI 48577930609, затем strict epoch/replay/write, проверка reset/epoch и независимый BT04. Не повторять полный локальный BT14.

1845 из b48d3d6 собрана, подписана новым постоянным сертификатом, выдана; 200/200 host tests, SHA и проверки в R9_PROGRESS. Следующую выдаваемую сборку резервировать с versionCode >=1846. Не менять старый distributedSignerSha256 до подтверждения миграции владельцем. Следующий приоритет Strict Memory startup/replay/write, затем физическая приёмка по действующему плану. Не повторять успешно завершённый CI 1845 без причины.


Новый приоритет владельца: модернизация создания/улучшения, фиксированные 8, скрыть worker-панель, улучшить анимации, выбрать новый топ-10. Контракт и варианты — Laboratory_Fixed8_Top10_Design.md. Кандидат fixed8/UI сохранён, проверить CI и регрессию обоих режимов, включая старые checkpoint, hard blockers, доступность Strict/Standard, hidden worker telemetry, reduced motion. До выбора A/B/C не менять финальную геометрию топ-10. Следующая выдача >=1846; старую 1845 не переподменять. Strict Memory и повторный дорогостоящий preflight остаются незакрытыми участками; оптимизировать после проверки безопасного жизненного цикла.

Интерактивный макет выбора: [NetEvolve_Top10_Design_Preview.html](updates/NE-R10-001/NetEvolve_Top10_Design_Preview.html). Все числа демонстрационные; варианты A/B/C, светлая/тёмная тема, раскрываемые строки. Ожидается выбор владельца.


Владелец выбрал B — Leader Focus и добавил автосохранение по оператору. Новый общий путь сохранения и переключатель реализованы в кандидате; проверить CI, оба режима, повторное сохранение, отключение, неизвестную сеть и перезапуск. Предыдущий CI fixed8 48583823994 имеет 1 устаревшую UI-проверку worker dialog из 203; заменить на проверку отсутствия выбора/панели и fixed8, сохранить другие тесты. Далее завершить Leader Focus и подготовить 1846. Не объявлять новый дизайн/физическую приёмку готовыми до фактической проверки.


1846: Leader Focus реализован, автосохранение подключено, обновлена устаревшая UI-проверка fixed8. Следующее действие: проверить CI именно исходника 1846, исправить любые реальные FAIL, скачать APK, подписать постоянным migration signer локально, проверить package/version/source SHA/ABI/signature/SHA-256 и выдать. До PASS не выдавать 1846 как готовую. Huawei NOT_RUN.


1846 first run HTTP429, retry 205/206 (overbroad worker-control test prefix); fixed assertion to specifically detect legacy worker controls. New strings aligned default RU / values-en. Continue full CI and signing on newest SHA, not prior 2c3b472. Physical NOT_RUN.


CI 48588390038 again blocked by Maven Central HTTP 429. Next commit changes only CI repository endpoint to documented Google-hosted Central mirror and enables Gradle cache. Check new run; if external access still fails, record exact blocker and stop repeated runs. Continue from 1846, no APK issued yet. Preserve full test and signing gates.


1846 issued from 79cb30c (CI 48589463993, 206/206 host tests), signed permanent key matching 1845; hashes and verification in R9_PROGRESS. Next versionCode >=1847. Huawei check: both modes, fixed8 actual admission, initial useful result latency, Leader Focus and collapse/expand, folder auto-save known profile and duplicate, disabled option and unknown network fallback. No destructive migration without verified backup. Independent next technical work: strict Memory startup/replay/write, preflight lifecycle and throughput, preserving hard safety/evidence. Current acceptance statuses unchanged pending physical proof.


1847 WIP: убраны из тела экрана «Продолжить»/«Сброс исследования», сохранены в overflow. Проверить обе формы и текущие тесты. Продолжить новый запрос владельца: единый адаптивный контроль и локальные гипотезы Memory с отдельным уровнем доверия; никакой подмены подписанного evidence и активного challenger без Evolution Gate. 1846 остаётся последней выданной APK.


1847 WIP adaptive foundation committed: new unified ADAPTIVE mode, lightweight local-only SCREENING with explicit PRELIMINARY, full public HTTPS checks for finalists, legacy receipts preserved, two UI actions relocated to toolbar. Next implement separate local hypothesis Memory L1/L2 and nonblocking persistence, then reserve 1847, full CI, sign and deliver. No production steering or L3 without independent gate.


1847 WIP: separate local hypothesis model/DB projection schema4 and local shadow query added; integrate service's nonblocking epoch binding and conflated writer from durable checkpoints next. No active challenger, no L3 from local evidence. UI removal/adaptive control earlier commits retained. CI pending.


1847 candidate integrated: adaptive mode for both lab workflows, no startup full target baseline batch, lightweight actual local control; L1/L2 local hypotheses schema4 and deferred ingestion, local shadow after first screening. Toolbar overflow replaces Continue/Reset body buttons. Next verify CI exact source, correct failures, sign universal APK with existing migration key, record hash/test counts; physical Huawei and Evolution Gate pending. Active steering disabled. Local .nek export excluded. If interrupted writer, next same-epoch bound journal replay; do not enroll old unbound history. No APK 1847 issued yet.


1848 WIP: v5 utility and creation pool algorithm8 saved, 1847 CI successful but not distributed. Next stop/reset only, diagnostic and benchmark bulk cleanup, verify tests including old v4 and algorithm fixtures, reserve 1848 (previousDistributed remains 1846 until actual delivery). No physical acceleration claim. Scoring contract: updates/NE-R10-001/Adaptive_Scoring_v5.md.


1848 WIP: shared changes MUST apply to creation and improvement, not only creation; documented in AGENTS. Both now share v5 and generation pool capacity. Do not remove paired improvement proof. Continue from newest descendant of 80be00f, not original candidate branch; update_ref connector error observed. Complete benchmark history cleanup and CI. 


1848 candidate includes shared v5/NAE8 in both workflows, Stop/Reset UI, diagnostic and benchmark history cleanup. This descendant is the complete candidate. Verify full CI and actual APK before delivery. Last issued 1846; 1847 CI succeeded, not issued. No claim of physical acceleration. Update_ref connector failed; anchor newest commit with dedicated branch, no force push.


Field evidence for 1846 preserved in R9_PROGRESS (5909ec9). Current working branch netevolve/r10-v5-shared-1848; application candidate SHA 39c77c3900c0605865ff761a9e0bc4b8856fc26f, CI 48601247899. Latest 1846 run never reached candidate screening due sequential CONTROL batches; eight-worker local isolation passed quickly. No need to repeat old build tests. Next complete 1848 CI, sign and deliver; physical compare startup and throughput on same network/profile, then address local candidate failure and bounded closing control recovery with evidence. HTTP 400/404 requires resource-level attribution before changing contracts. No raw owner archive in repo. 


1848 verified and issued (39c77c3, 224/224 tests, hashes in R9_PROGRESS). 1849 candidate adds bounded local-preflight failure isolation, candidate-scoped validation failure, same-endpoint adaptive closing direct retry within unchanged 5s validity and updated reservation. Next verify CI exact 1849 revision, fix regressions, sign APK; physical test 1848/1849 startup, throughput, both modes, reset/clear. Keep hard isolation and paired evidence, no active steering. Resource contract and validation throughput analysis pending.


1849 CI 48603430346 compile-test failure fixed (named diagnostic argument). Added adaptive durable wave reservation (both create/improve), streamed atomic JSON and presentation summary cache; no schema/score/proof change, no bypass of budget. Verify new CI, actual 1849 APK/signing before issue. Last delivered 1848. Host/physical performance measurement pending; no claim of actual acceleration. Next resource-specific HTTP 400/404 attribution, finale throughput and memory learning gate.


1850: restore visible Resume research button in both lab modes after Stop/recoverable interruption, no Pause. Preserve same durable Run ID and plan, existing network/evidence gates. Last distributed 1849 (CI 48604918594, 230 tests). Verify 1850 CI; universal scoring and resource-contract correction still pending, do not claim implemented. Owner parity rule applies.


### R10 · lifecycle guard checkpoint

Working candidate `netevolve/r10-1850-lifecycle-guard`, based on `3d34a79c3df76c230998809a8026812ec6af94d5` (1850 CI 48608719089 success). New WIP preserves stopConfirmed/recovery/preflight in both lab views and rejects stale same-mode reset before mutation. Verify exact HEAD Android Lab, then regression of stale dialog, rotation, Stop/Resume/Reset on Huawei. No new APK issued here. MASTER_01 unchanged. `netevolve/chat-r10` is divergent; reconcile its qualified V5/benchmark work separately, no automatic merge. The next available technical priority remains common scorer qualification and resource-contract/throughput analysis, with both modes kept in parity. No active challenger without proof.

Follow-up: guard resume at the TestService boundary and after disk load, not only when drawing controls; check lastResetId and current same-mode identity/outcome. Verify CI for the latest branch SHA; 48610922202 covers initial guard only. No new delivery or criterion promotion.

Durable-reset follow-up: inactive/restored requests now check the latest durable checkpoint under the ResearchStore lock, do not advance marker on stale selection, and return failure through the existing service path. Active owner does not rescan history. Verify new Android host regression plus existing marker/replay/retention tests, and CI on exact latest source. Earlier local policy harness 54 assertions at 912d530c (model stand-ins, not integration); 48611176725 is its CI. No new APK delivered. Reserve monotonic versionCode against actual most recent delivery, including other active branches, before release.


### Huawei diagnostics #18 and diagnostic sampling checkpoint

1849 field evidence analyzed and aggregate-only record saved in R9_PROGRESS. 8/8 local preflight 929 ms, all local controls 1944 ms; long run INFRASTRUCTURE after 6h48m, 32405 measured probes, final 4/145 SOCKS failures, 3315 retained-window omissions. Fix diagnostic sampling: preserve actual protocol failures within 24 detail rows and retain ordinal identity; new JVM tests. Prior lifecycle WIP 934880e passed Android Lab 48611816926. Verify latest CI, investigate retry admission/paired exclusion and validation cost with no Evidence Gate weakening, improve aggregate diagnostic retention and qualify resource contracts. No APK issued here. Physical full acceptance remains open.


Retry attribution WIP on `netevolve/r10-1850-lifecycle-guard`: scheduler owns actual retry start, no stale pending marker from a paired/nonexecuted retry. Verify new CI, including serial/parallel retry and budget denial. Prior three lifecycle CIs successful; 3e936a8 no visible run at start. Continue cumulative diagnostic statistics and bounded search hot path; preserve paired evidence and hard stops. Last delivered 1849; no new APK yet.


Cumulative diagnostic totals WIP: new RESEARCH sessions retain per-phase journaled event/probe counts across eviction in current metadata export; old sessions remain null, no fabricated backfill, no score changes. Verify new CI, including eviction/export and legacy null. Continue safe search hot-path optimization and resource qualification. Retry trace and diagnostic sampling included in branch. No APK issued.


Search hot-path WIP: latest usable cohort assessment for production fixed-slot mode, duplicate raw commands parsed once per generation, old/experimental paths preserved. Verify reference-equivalence tests, retry and cumulative journal tests on latest CI. Need full resource contract qualification, paired validation cost investigation and Huawei proof; no APK issued, acceptance unchanged.


Draft PR #2 https://github.com/Vladimlr-D/ByeByeDPI/pull/2 tracks `netevolve/r10-1850-lifecycle-guard` against shared 1850 base. Local helper harness 6009 assertions passed with stand-in models (not repository integration); no current-source CI visible. New read-only memory diagnostics distinguishes actual L1/L2 counts from attributed external observations and historical unavailable tables. Verify exact latest CI and host SQLite tests; if no run, dispatch existing Android Lab through authorized UI/CLI rather than rerunning older commits. No merge or APK issued. Next local work: resource contract qualification, actual SOCKS fault RCA (archive missing detailed fault samples), paired validation efficiency without proof weakening. Physical and Evolution Gate pending.


Adaptive finalist fault isolation WIP: only complete partial batches with explicitly timed-out SOCKS greeting/connect and valid STANDARD boundaries can be local failures in ADAPTIVE comparison/validation. No score/Memory eligibility or paired retry relaxation. Verify mixed/negative regression and exact source CI, Huawei short test before long load. #18 exact timeout reasons not established. Continue resource diagnostics and paired cost analysis.


Paired futility shadow WIP: deterministic optimistic final lower-bound ceiling at the existing registered interim look, reports when IMPROVED is impossible and remaining batch count, no scheduler behavior change. Verify randomized bound, valid/invalid look and existing paired tests, then assess real field shadow evidence. Do not equate impossibility of IMPROVED with proof of DEGRADED; no early stop/learning change without approval of validated policy. Current branch PR #2; new CI not visible. Resource qualification remains open.


Resource attribution WIP: full-control BATCH resource aggregate for first 128 frozen targets, exact public factory asset ordinal when available, custom targets anonymous. No raw target export or HTTP success rule change. Verify aggregate, privacy and Android compilation; actual endpoint qualification requires new field evidence. PR #2. Keep version 1850 WIP, no APK.

Resource catalog follow-up: optional parser guarded, one-time map projection, later exact match for same ordinal. Verify Android compilation and diagnostic regression on latest HEAD.

Local Memory projection WIP: cache validated assessment+proof only within immutable localHypothesesAt call and same-report versioned scope, preserve all gates/identity and negative knowledge. New regression; 192902 standalone assertions for paired bound/resource helper copies passed, not Android CI. PR #2, latest source requires full CI; resource attribution and mixed-timeout fixes await Huawei. No APK issued.


1851 reserved for test APK at owner request. Gradle and APK contract updated together; previous distributed 1849 and signer policies unchanged. Verify exact current HEAD Android Lab, then local signing and binary checks; no issued APK yet. Branch `netevolve/r10-1850-lifecycle-guard`, draft PR #2. Full Android CI not observed for post-934880e commits; manual dispatch required if push does not trigger.

1851 build blocker: no Actions run appeared after atomic version reservation b8a0c21. Workflow Android Lab (448172915) is active and declares workflow_dispatch. Connector lacks workflow dispatch action, local git DNS and Android SDK unavailable. Owner can use Actions → Android Lab → Run workflow → branch `netevolve/r10-1850-lifecycle-guard`. Then check run head SHA matches final remote HEAD and complete local signing/binary verification before delivery. No new APK exists from this work; do not substitute the older CI artifact. This contents-API checkpoint also tests the alternative push path.


1851 WIP scheduler index: incremental attempt/phase/profile/generation lookup and max paired ordinal; checkpoint remains authoritative, rebuild on list replacement. Verify new index tests plus existing resume/replay/paired tests; CI absent. No release or criterion promotion. Next optimize diagnostic eviction without altering retention/atomic durability.

Diagnostic retention WIP: stable linear eviction, exact former order; mixed-run filtered export removes non-attributable aggregate totals. Verify random order/byte-limit/retention/privacy tests. No durability/limit change. Current 1851 candidate not delivered.

1851 checkpoint: scheduler-index and linear diagnostic-eviction helper copies compiled and ran locally (20000 assertions PASS with stand-in models). Run-scoped export excludes foreign explicit IDs for both owner/non-owner and nulls unassignable totals. Latest integration/CI not verified; no APK. Next verify exact HEAD and existing Android tests before further high-risk scheduler/scorer change.

1851 build checkpoint: source includes da39c23 and manual-dispatch artifact parity (public signing tools uploaded on workflow_dispatch as well as push). No new CI on earlier HEAD; exact latest run required. Owner UI: https://github.com/Vladimlr-D/ByeByeDPI/actions/workflows/android.yml → Run workflow → netevolve/r10-1850-lifecycle-guard. Do not install CI-only APK directly; verify compatible permanent signer and binary. No APK issued.

1851 CI recovery: owner screenshot confirms GitHub Actions was disabled at fork level and has now been enabled. Android Lab is visible again; no Run workflow button on workflow page, and android.yml is absent on master (contents API 404). Keep default branch untouched. This recovery checkpoint triggers push CI on the actual working branch, with all current source changes and signing-tool upload parity. Verify the resulting run SHA, build/test and final signed APK before delivery.


1851 delivered: source e0f4b2aa9a6304936a72db219aa11b6ab14c3ffd, CI 48704966813 SUCCESS, 255 tests pass, signed APK SHA256 de109b5872cebf7ce5b51d0a830047e42a4ae9528c3563437d013e1ba501f246, 10519012 bytes, permanent signer 871bacfa9c2573f398d073d4863f7b2c1f9cce7416ff2c2aedb16b4ebd889b8a. See R9_PROGRESS for exact verification. Next build >=1852 with previousDistributedVersionCode=1851. Owner physical test: short creation/improvement, resume/reset, diagnostic archive, then longer workload; no acceptance closure yet. Actions restored. PR #2 stays draft.


1852 WIP: full-coverage algorithm 9 and owner-approved redesign contract saved. Previous 1851 delivered; do not reinterpret historical algorithm 8 screening. Next unified laboratory mode selector and settings layout, analytical Top10, tests, exact-source CI and signing. No APK yet.

1852 WIP unified laboratory entry and Simple/Expert form saved. Verify both mode navigation, draft restoration and existing lifecycle host regressions. Table redesign next. No APK yet.

1852 WIP analytical table and unified form complete first implementation pass. Exact-source Android CI required; inspect host test evidence, fix failures before signing. Reference styling adapted to existing theme and scrollable compact layout. Filters/sort and additional expert controls not yet implemented. No APK yet.

1852 WIP first UI iteration: filters, compact table, tablet two-column expert layout, single-repeat stability disclosure. Exact current HEAD CI in progress; inspect regression and screenshots before issuing APK. No APK issued. Remaining visual refinement and additional real goal/budget/compare actions after CI/owner testing.

1852 exact candidate adds comparison-scope safeguard for full-catalog adaptive screening. Push CI for earlier UI checkpoints was observed running; require latest exact-source push CI and signed APK verification. MASTER_01 remains 24 PARTIAL / 0 COMPLETE/PASS (19 NOT_RUN, 3 FAIL, 2 BLOCKED).

1852 design-first WIP: table interactions/sort/search/selection/CSV/live/save implemented; prior c574ada CI passed. No APK until design complete. Next refine tablet layout and actual expert settings, add host tests and final regression. MASTER_01 unchanged.

1852 settings WIP adds real score priorities, optional bounded probe/generation limits and per-series summary with no fictional ETA, preserving fixed8/confirmation. Next responsive workspace polish and visual/interaction tests. No APK. Remaining unsupported mockup controls should not be fabricated.

1852 WIP workspace navigation and baseline selection implemented. Inspect compact/tablet layout and actual view interaction before final APK. All edits retained in PR #2. No APK, no acceptance promotion.

1852 scoped palette/KPI/interaction polish saved. Still requires real host visual inspection, manual batch-save and design regression before APK. Current branch PR #2. No release.

1852 responsive/explicit manual batch-save refinements saved. Next exact-source host visual and regression checks, then compatible signed APK. Physical device acceptance still pending.

1852 candidate: responsive layout and functional interaction fixtures added, CI requested on exact source. Inspect host snapshots and tests before release. If visual or test defects remain, fix rather than deliver. Physical validation remains open.

1852 owner tablet requirement fixed: responsive layout policy and API31 Huawei-like host checks (1024×674 landscape, 674×1024 portrait), no hardcoded device model. Exact device dp/font scale unknown. Verify latest CI, screenshots and compatible signed APK; do not claim physical acceptance.

1852 final visual fix: prior host screenshot revealed no ranked rows above fold and stale checkpoint crowding settings. Compact tablet header and reposition controls, first-row viewport assertion. Build latest exact source before release; older ee5f1ba CI is not sufficient. No APK issued yet.


1852 signed test APK issued in chat: source 398ea47e97aefa40891a67f112cf8ac34b765272, CI 48724100135 SUCCESS, 270/270 tests; SHA256 fdc8eba4aa5634beca186b2f5b4be45d14c8bc7d738fc7cf084876e5a1a9522a, 10592740 bytes, same permanent signer as 1851. See R9_PROGRESS for binary/visual verification. Next physical acceptance on Huawei: both orientations, Simple/Expert, table selection/sorting/save, short creation/improvement, resume/reset, diagnostic archive. Old checkpoints retain old screening policy; new run uses full catalog. Next version >=1853. Acceptance remains open; no production promotion.

1853 WIP: #20 port reuse root defect corrected in pool reservation; bounded allocation retry before process start, tests pending CI. Next mandatory one-repeat screening for all profiles with algorithm versioning; preserve strict confirmation. Then live dashboard and stage/progress fixes. Branch netevolve/r10-1850-lifecycle-guard, PR #2. No APK yet; physical acceptance unchanged.

1853 WIP: algorithm 10 progressive depth and version reservation saved; port retry earlier. Next localized screening transport handling, live progress and dashboard inline Top10. CI on exact latest source required before signing. Old checkpoints retain original algorithm; start new research to exercise 10.

1853 WIP: adaptive screening mixed SOCKS timeouts now use existing bounded local retry/exclusion path without accepting invalid evidence. All-invalid safeguards retained; persistent resource 29 requires physical evidence. Next live per-attempt progress and inline dashboard. No APK yet.

1853 WIP: corrected aggregate stage and live probe telemetry, no change to scoring or committed probe accounting. Next inline Top10 dashboard and removal of duplicate rail items. CI required, no APK yet.

1853 WIP: all requested source changes now committed (port allocation, staged depth, localized timeout handling, live telemetry, inline dashboard, rail cleanup). Exact-head CI + screenshot inspection, resolve failures, sign APK with existing key. Device acceptance remains open and underlying resource29 timeout may persist. No APK yet.

1853 exact candidate adds worker-exit select correction and separate per-resource rejected-probe diagnostics (initiative). Run final CI, inspect Huawei inline snapshot and sign only on success. Prior port/depth CI passed; no physical acceptance. MASTER_01 unchanged (24 PARTIAL, 0 COMPLETE/PASS). No APK yet.

1853 checkpoint: latest implementation source 3f854e707ef4e765d1bfdf478784670e51f0738e, exact push CI https://github.com/Vladimlr-D/ByeByeDPI/actions/runs/48730998090 still executing. Previous component CI successful; local exact helper harness 200200 assertions PASS. This docs-only checkpoint [skip ci] does not alter source. Next check exact CI, verify artifacts and inspect 1853-huawei-inline-top snapshot, fix failures if any; sign with same 1852 certificate and issue verified APK 1853 only after success. No physical acceptance.

1853 signed test APK verified and presented in chat (source 3f854e707ef4e765d1bfdf478784670e51f0738e, CI 48730998090 SUCCESS, 278/278 tests, SHA256 951ea3923785bb1a1849cd9a75fea68624f3219c26399d3b3244c73d25e796c8, same permanent signer as 1852; see R9_PROGRESS). Current branch netevolve/r10-1850-lifecycle-guard, PR #2 draft, prior delivery documentation commit 12a5d007ca18108123bbeec2c7467f6f0eb21719. Next physical test: install over 1852 without uninstall; start a new short Creation run with same network/profile to exercise algorithm10; verify actual eight-worker admission, first usable result, live progress, inline Top10, and bounded resource29 retry/exclusion; then Improvement with original preserved, stop/cleanup, export full ZIP on unexpected failure before retrying. Independent next development: address long mid-word Russian labels in inline ranking at medium tablet widths using existing shared layout and tests; audit remaining resource-level diagnostic contract/runner evidence without claiming resource29 resolved. No repeat of passing exact-source CI for documentation-only changes. Next candidate versionCode >=1854; previous distributed=1853. Keep MASTER_01 unchanged (24 PARTIAL, 0 COMPLETE/PASS; 19 NOT_RUN, 3 FAIL, 2 BLOCKED), no active challenger or merge without gates.

Huawei #21 received for 1853. [Field analysis](R9_PROGRESS.md#1853--huawei-diagnostic-21-2026-12-11) saved at 84486af6f12414ea3a7cf37df9303570aed2c11e. Actual eight-worker start and cleanup passed in this run; 31 full series rejected, 899 target probes / zero committed, one local-control failure. Resource 29 deadline in every complete series, no catalog attribution or external route attestation. Do not request repetition of unchanged 1853. Next priority 01-A02/A04/A12: trace exact frozen resource attribution, controlled production-path tests for valid partial evidence vs local transport failure, isolate persistent resource fault and avoid whole-batch retry cascades without relaxing strict/paired gates, denominators, or memory protection. No arbitrary removal of targets. Keep 01-A05/A07/A11 partially evidenced, not PASS; all 24 MASTER_01 remain PARTIAL. Next APK >=1854 after regression and signing. No code change in #21 analysis checkpoint.

1854 WIP: public catalog attribution no longer relies on selected list IDs; exact unique public URL matching and resource-level stage counters added. Next implement bounded repeated screening timeout retry policy, keep Evidence Gate unchanged; run exact-source CI after version reservation. No APK, no physical result yet.

1854 WIP: algorithm 11 scoped mandatory-only preliminary evidence implemented with raw optional timeout still INVALID, strict/paired and local Memory gates unchanged. Next add explicit UI/CSV scope and diagnostic counters; verify controlled production runner and CI, reserve version 1854. Underlying resource29 identity and external failure not proven resolved. No APK.

1854 candidate source ready for exact Android CI: algorithm 11 mandatory-only preliminary scope, explicit optional unresolved UI/export and separate diagnostics, full mandatory denominator, strict/paired/Memory gates intact. Verify compilation/host regressions and artifact identity before any signed delivery. Existing old algorithm 10 checkpoints remain unchanged; new run necessary. No APK delivered yet; independent repeated mandatory timeout policy remains open.

1854 exact implementation SHA 7557dcf44a58e632a2d24a0e45670ae0ddaff961; CI 48745742063 [in progress at checkpoint](https://github.com/Vladimlr-D/ByeByeDPI/actions/runs/48745742063). Check completed job and XML; fix any compile/test failures, then verify source/binary identity, sign with existing permanent 1853 signer, verify ZIP/signature/ABI/version/source and deliver only after success. No APK 1854 issued; previous distributed 1853. Do not repeat 1853 field test. After verified release, new run algorithm11 on same network/profile; compare preliminary count, explicit optional unknown, true catalog mapping and no false confirmation or Memory contamination. Remaining mandatory timeout retry optimization and full comparison/validation scope require separate evidence and work. No promotion/merge. MASTER_01 unchanged.

1854 signed APK verified and delivered; implementation 7557dcf44a58e632a2d24a0e45670ae0ddaff961, CI 48745742063 SUCCESS, 281/281 host tests, APK SHA256 cff64c71b55f9b62e6ffd49255f6b12efb28345ddc5b8502258e885d5c323b47, same permanent signer as 1853. See R9_PROGRESS for artifact and signing recipe. Next candidate >=1855, previous distributed 1854. Await owner physical #22 with new algorithm11 run on original network/profile; no uninstall, no repeat 1853. Check scoped preliminary rating/optional unknown, catalog mapping, independent confirmation and unchanged baseline in improvement. Independent development: audit repeated mandatory deadline scheduling and full comparison/validation scope while preserving strict/paired gates, budgets, no hidden target removal. MASTER_01 unchanged; no merge or promotion.

1854 field archive d04a5e7e-f68f-496c-bd47-c615e6f04bf2 from Huawei JNY-LX1 Android10 API29: two CREATE pre-run UI NPEs in StaticLayout/SwitchCompat.makeLayout, zero research events. 1855 WIP: all three lab MaterialSwitch controls use explicit no internal thumb text and non-null empty ON/OFF; both-mode API29/34 measure/layout regression added. Version reserved 1855, previous distributed 1854. Check exact-source CI, resolve any issues, sign and deliver with permanent signer only after PASS. Physical first test open creation and improvement forms before running fresh algorithm11. No uninstall/reset; no claim that network timeout is resolved. No APK 1855 issued yet. MASTER_01 unchanged; no merge.

1855 initial CI 48762844498: 282/283 tests passed; both new API29/34 switch layout tests passed, unrelated existing oversized import negative test failed with host Java heap space OOM. Increased snapshot-enabled Gradle Test worker heap to 1536m and set maxParallelForks=1, no production or test assertion changes. Check new exact CI; do not sign until every test passes. Version remains 1855 (not yet distributed), previous distributed 1854. Preserve full test scope and import limits. Physical Huawei form entry still open. MASTER_01 unchanged.

1855 exact source ac3ec4f22ad176157dd41742a7ab47e9cc3bc4d1, [CI 48766215233](https://github.com/Vladimlr-D/ByeByeDPI/actions/runs/48766215233) in progress. Resume by checking completed job, download all artifacts, verify ZIP SHA/CRC, all XML including both API29/34 tests and oversized import. Sign only on full PASS with existing owner key (actual 1853/1854 cert SHA256 871bacfa9c2573f398d073d4863f7b2c1f9cce7416ff2c2aedb16b4ebd889b8a reverified), binary/package/source/ABI/alignment/signature and payload identity, then deliver direct signed 1855 APK. Previous distributed 1854. Preserve data, do not repeat 1854 or uninstall. Physical form entry remains unverified. No new production changes in heap fix; MASTER_01 unchanged.

1855 signed hotfix delivered, exact source ac3ec4f22ad176157dd41742a7ab47e9cc3bc4d1, CI 48766215233 SUCCESS, all 283 host tests PASS including both API29/34 switch layout and oversized import. Signed APK SHA256 d5e1cd97c27291ff27aaafd0b263d99297c137bc83c2ce1e0239b1158d6f98b2, same permanent signer as 1854, details/recipe R9_PROGRESS. Next version >=1856, previous distributed1855. First physical check on JNY-LX1 Android10: open both modes; if successful run fresh algorithm11 creation same network/profile then improvement as appropriate. Export full diagnostic. Preserve all data. No claim of physical crash fix, no repeat1854. Independent work: audit bounded mandatory deadline retries and comparison/validation scope without weakening evidence gates. MASTER_01 unchanged; draft PR2, no merge.

1855 new Huawei field report b2e0b073-fd9f-4776-bebf-c169945b8d4b on DBY2-L09 API31: 8/8 local isolation and start, 181/232 observed, 0 accepted, stopped after 849.9s, eight TLS/HTTP durations ~795–800s against 5s deadline, all cleanup/checkpoint succeeded but stale terminal liveProgress=8. CPU sleep/shared stall hypothesis, not proof; exact catalog mapping now works through ordinal25, #29 not reached. 1856 WIP: finite renewable partial wake lease only for active pool, suspend delta diagnostic, gross overrun invalid IO and stop without retry, cancellation-safe journal dispatch and transient cleanup before suspension, four targeted tests. Version reserved1856, previous distributed1855, Algorithm11 unchanged. Verify exact push CI and all test XML, sign with same permanent cert only after PASS, deliver. Physical retest fresh run on same API31/network/profile; compare CPU suspend delta, deadline overrun and actual first complete batches, terminal counters and Memory. API29 physical form entry remains separately open. No reset/uninstall; no merge. If overrun persists awake, investigate blocking TLS/ProbeSocket close and independent bounded worker cleanup; no evidence relaxation. MASTER_01 unchanged.

1856 signed test APK verified and delivered; exact source 9e8e6ecf8dc78f4e33ba61e35be321e98886b5bf, CI 48827569268 SUCCESS, 287/287 host tests, APK SHA256 5d0304a07f62bb9ac8ddb9db91af2bbbd8f2fdc6c09fc8d98849dccf22f134c3, same permanent signer as 1855. Details and signing recipe R9_PROGRESS. Next version >=1857, previous distributed1856. Physical fresh Algorithm11 creation run on DBY2-L09 API31 same network/profile; note screen state and export full diagnostics after stop or completed first generation. Check lease acquisition/end, cpuSuspendSinceRunStartMs, deadline integrity, actual accepted batches/top10, worker cleanup and final active counters, no invalid Memory ingestion. Separate API29 form-entry physical check remains open. If large overrun despite CPU awake, inspect vendor TLS/blocking IO, socket close executor and bounded worker cleanup; no hidden evidence relaxation. No uninstall/reset/repeat1855. MASTER_01 unchanged, draft PR2 no merge.

1856 field archive c27020e3, three API31 runs (542.486s,7.664s,23335.584s): 24/24 ready and cleaned, wake acquired/ended, sleep delta 0–1ms, final counters zero, 20 gross execution overruns (max23308872ms vs3000ms); one full preliminary 29-probe zero-success batch accepted; 4 full SOCKS_CONNECT failures catalog youtube_universal-29, actual frozen category unknown. 1857 WIP independent socket execution timer/closers with bounded slot quarantine and explicit invalid evidence, abort sibling work on shared fatal fault, accurate terminal count and primary reason, actual optional role telemetry. Local preliminary Kotlin/JVM harness PASS; final exact-source CI required. Version1857 previous distributed1856; preserve data/Algorithm11/strict controls. Check CI/XML, sign only on PASS with permanent signer. Physical fresh API31 run with screen awake first, record screen state, then controlled background test; no overnight repeats on1856. If all in-process threads freeze despite wake lease, investigate OS process scheduling/freeze telemetry and user battery constraints; not solved by watchdog alone. API29 physical check separately open. MASTER_01 unchanged; draft PR2, no merge.

1857 exact implementation bbabf0b0417af1803bc6722f7c598b1943fe224d, CI [48932079132](https://github.com/Vladimlr-D/ByeByeDPI/actions/runs/48932079132) in progress at checkpoint. Exact executor blob matched local harness; real socket cancellation, stuck work quarantine/recovery, eight simultaneous watchdog deadlines even when caller event loop blocked all PASS on host. Check full CI and XML; fix any compilation/regression failures, only then sign with permanent certificate and issue APK. No 1857 APK distributed. CPU wake lease unchanged; whole-process freeze remains unverified. Next field run short and supervised on API31 original network/profile, fresh algorithm11; check timeout/cleanup, actual optionalForScoring for #29, final counters and primary reason. MASTER_01 unchanged; no merge.

1857 signed test APK verified and delivered; exact source bbabf0b0417af1803bc6722f7c598b1943fe224d, CI48932079132 SUCCESS, 292/292 host tests, APK SHA256 1601a6d005108f4227cf70da9f856060e53c47f94cca6bd03657fd4b68900d00, same permanent signer as1856. Details R9_PROGRESS. Next version>=1858 previous distributed1857. Short supervised fresh Algorithm11 creation API31 same network/profile screen on first, export full diagnostics after first completed generation or clear stall. Inspect actual optionalForScoring #29, raw versus terminal count, independent deadline/cleanup fault, primary reason, valid ranking; background test only after foreground. No overnight runs or uninstall/reset. Whole-process freeze unresolved, stuck IO quarantine not proof of OS-wide deadline. API29 entry separately open. Independent audit of resource contracts and full comparison/validation scope without lowering evidence gates. MASTER_01 unchanged, draft PR2 no merge.

Owner decision 2026-12-13: use `R10.<versionCode> • N.A.E. <CURRENT_ALGORITHM>` for system versionName starting next build >=1858 (example R10.1858 • N.A.E. 11 if unchanged algorithm). Implement derived version and CI validation together with next normal development changes; preserve identity/signature/versionCode/data and separate historical upstream origin. Requirements recorded in AGENTS.md; 1857 remains delivered unchanged. No new APK or acceptance status change in this checkpoint.

1857 latest field report 1b67d906, 158.110s, 8/8 ready/local/cleanup, 131/232 raw, zero committed, 2 TLS overruns117638/124846ms vs10000ms, 3 secondary capacity unavailable, 3 cancelled; cpu suspend0, terminal counts agree, #29 not reached. 1858 WIP: independent executor milestone trace on timeout/execution fault and capacity admission cause; freeze before publication and capture caller resume separately. Same fail-closed classification, no timer guarantee claimed. Owner-approved derived versionName R10.1858 • N.A.E. 11, generated algorithm constant, binary version check and separate diagnostic debug flag. Three new tests; verify exact-source CI and signed APK compatibility with1857 before delivery. Fresh short field test, compare timer/worker/close/publish/resume marks to configured deadline, check actual optional role and valid ranking; no overnight repeats/reset. Physical cause and useful strategy acceptance open. MASTER_01 unchanged, no merge.

# NetEvolve R7 — единый пакет для Codex

Передать архив целиком + CODEX_PROMPT.md отдельно (он уже есть внутри). Работать в существующем репозитории, продолжить R6 и реализовать NE-R7-001–005. Сначала README, prompt, ТЗ, BASELINE, матрицы, protocol/visual; затем распаковать history/NetEvolve_R6_Package.zip и его вложенные R5/R4. Оригинальные пакеты не изменены. R6 завершён только частично, R7 не реализован. 61 критерий R7 (55 исходных + 6 уточнений INC-R6-0533); 62 исходных R6; 162 исходные записи R4/R5. Это не число уникальных тестов. R6_EVIDENCE_LEDGER — scope доказательств, не фактическая матрица Codex (получить её из repo). Оригинальные сценарии и отчёты BT01/BT01B в evidence, а не новые команды для ещё не существующего registry. 

Ревизия R7.1 заменяет исходный пакет R7 только по требованиям; пять правок неизменны. При уже начатой разработке не перезапускать этапы и не затирать progress.

## Файлы
- requirements/INC_R6_0533.md — новый инцидент и обязательные уточнения.
- requirements/NetEvolve_TZ_R7.md — норматив объединённой разработки.
- requirements/BASELINE_1829.md — проверенный baseline и ограничения.
- requirements/ACCEPTANCE_MATRIX_R7.tsv — критерии, все TODO.
- requirements/ACCEPTANCE_MATRIX_R6_original.tsv — исходная матрица, сохранена без изменений.
- requirements/COVERAGE_BACKLOG_R4_R5_original.tsv — прежние записи, включая supersession review.
- requirements/R6_EVIDENCE_LEDGER.tsv — сопоставление имеющегося evidence, не закрытие критериев.
- protocol/R7_EXTENSION.md — дополнение к R6, проектные требования, не новый реализованный API.
- reference/NetEvolve_UI_Addendum_R7.html и VISUAL_CONTRACT_R7.md — визуальное дополнение (демо).
- NetEvolve_Project_Knowledge.md v1.4.1 — норматив + неизменённая v1.3.0.
- docs/R7_PROGRESS.md и R7_RESUME.md — исходные шаблоны, обновлять реальными данными разработки.
- evidence/ — оригинальные входные данные, локальная проверка целостности и браузерный smoke.
- history/ — неизменённый полный R6 архив, вложенные R5/R4.

## Обновление источников проекта
Заменить прежнюю активную базу знаний (v1.3.0 или v1.4.0) на NetEvolve_Project_Knowledge.md v1.4.1. Добавить NetEvolve_UI_Addendum_R7.html. Не удалять NetEvolve_UI_Reference_R5.html, NetEvolve_App_Benchmark_R6.html, ByeByeDPI_Work_2026-12-05.md. Итого 5 основных источников. ZIP не надо отдельно добавлять в источники проекта. Не заменять прежние визуальные эталоны новым дополнением.

Ограничения: actual HEAD, APK bytes и построчная актуальная матрица Codex не предоставлены. Проверены архивы и HTML mock, не Android. Точные action IDs новых операций определяются при реализации, не выдумывать совместимые сценарии. Неутверждённые R5 идеи не расширяют scope. Инженерные параметры уточняются в рамках контракта; документировать отклонения.

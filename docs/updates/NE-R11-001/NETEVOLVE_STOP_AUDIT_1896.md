# Остановки NetEvolve R11.1886–1896

База 1f73039a222a37377f51e803bff86902b6bb0d47, ветка netevolve/stop-audit-1896. При сверке PR #2 и netevolve/r10-1850-lifecycle-guard указывали на c6546fc4642a974fd332ecb3684b330ce5874e65. Основная ветка e006142. Данные ниже взяты из опубликованных записей. Частные архивы не открывались. Повторный экспорт одной сессии не даёт нового наблюдения.

| Сбой | Доказательство | Правка | Проверка | Открыто |
|---|---|---|---|---|
| 1886 | [125 из 152 отметок](NETEVOLVE_STOP_CROSSCHECK.md), максимум +40 мс, ноль принятых, checkpoint без причины | Сохранять неизвестное | test_order_and_missing_data | Нет финального кода |
| 1887 A и B | [147/152 и 127/133](NETEVOLVE_STOP_CROSSCHECK.md), максимум +5 мс, SOCKS_BATCH и LOCAL_CONTROL_FAILED соответственно | Раздельные коды | Сверка итогов | Механизм обоих отказов |
| 1888 | [125/133](NETEVOLVE_STOP_CROSSCHECK.md), до +7 мс, без HTTP-статуса, итог SOCKS_BATCH | Отделить неизвестный объём от нуля | test_unrelated_exit_and_partial_probe | Ответ за пределами наблюдения приложения |
| 1889 | [Одновременное опоздание](NETEVOLVE_ANDROID_TIMER_TRACE.md) +1175/+1075 мс, сон 0 мс | Два независимых отклонения | test_legacy_and_late | Причина задержки, нужна синхронная трасса планировщика |
| 1890–91 | [1890](../../R9_RESUME.md), [1891](NETEVOLVE_FAULT_TRACE_CAPTURE.md), несовпадение цели. Длина 231 не доказывает тождество | Только собственные поля checkpoint | test_neighbours_and_template | Связь сторон и метка |
| 1892 | [231 байт, OTHER_TARGET_METHOD_VERSION](NETEVOLVE_FAULT_TRACE_CAPTURE.md), 232 замера | Отдельная категория | Сверка опубликованной классификации | Метод, версия или оба |
| 1893 A | [EXACT → METHOD_ONLY](NETEVOLVE_FAULT_TRACE_CAPTURE.md), последующее отклонение, завершение TIME, 1334 замера | Оставить в контексте | test_reused_attempt_and_correlation | Где менялась строка |
| 1893 B | [43 байта](NETEVOLVE_FAULT_TRACE_CAPTURE.md), нет метки, 145 замеров | Длина не определяет шаблон | test_neighbours_and_template | Нет классификатора в этом журнале |
| 1894 | [AFTER DIRECT](NETEVOLVE_FAULT_TRACE_CAPTURE.md), бюджеты 4000 и 491 мс, 1885 сохранено, 145 не принято | Разделить initial и retry | test_control_cli проверяет структуру | Нет причины тайм-аута или доказательства конкретного шага DNS/TCP |
| 1895 | [Полный запрос, TARGET_MISMATCH, ABSENT, BUILTIN_HTTP_MATCH](https://github.com/Vladimlr-D/ByeByeDPI/blob/6af618f04b3a738ce5f404b44d04f1f1d866e66f/docs/updates/NE-R11-001/NETEVOLVE_FAULT_TRACE_CAPTURE.md), 43 байта, запись EXACT, клиент получил 0, сохранено 203 | Разделить шаблон, метку и порядок | test_neighbours_and_template | Не установлены отправитель и место изменения |
| 1896 | [AFTER WORKER](https://github.com/Vladimlr-D/ByeByeDPI/blob/d65e59af9d0490292206916c301935abcc140f97/docs/updates/NE-R11-001/NETEVOLVE_1896_FIELD_REPORT.md), DESTINATION_HTTP, нет статуса, 0 байтов, 4001/4000 мс, возврат 4003, сохранено 4118, отклонено 87, журнал 401 и пропущено 75 | Отделить срок от источника отсутствия ответа | test_control_cli | Нет независимого сигнала другой стороны. readOrder при отказе не проверен |
| Обрыв журнала | Нет закрытия или checkpoint | Раздельные признаки, история Android отдельно | test_unrelated_exit_and_partial_probe | Для доказательства остановки процесса нужна общая метка. UUID DiagnosticSessions.owner и ReliabilityRuntime.segment независимы |
| Ложное отнесение в аудите ZIP | Пустые ключи либо новая ATTEMPT с повторным ключом давали 1 вместо 0 | Исключить пустые ключи, учитывать порядок, сеанс, запуск, сегмент и новую попытку | test_unlinked, test_reused_attempt_and_correlation | Исторические пропуски не восстановимы |

## Воспроизведение

Из корня репозитория на Python 3, без сети, зависимостей или Android.

```sh
python3 -B -m unittest -v scripts.test_stop_audit scripts.test_research_archive_audit
python3 -B scripts/check-r9-completion.py --validate
python3 -B scripts/audit-research-archive.py export.zip --stop text
python3 -B scripts/audit-research-archive.py export.zip --stop json
```

[Тесты на точном коде](https://github.com/Vladimlr-D/ByeByeDPI/blob/20d8a036dfdb12a3b63635cbd8ae96aac8072272/scripts/test_stop_audit.py). test_unlinked падает на 1f73039, повторный ключ падает на 219bd6d, оба с AssertionError 0 != 1. На 20d8a03 прошли 15/15, включая восемь прежних тестов. CLI получил искусственные ZIP с SHA256SUMS через обе формы вывода, фазы VALIDATION и COMPARISON по BenchmarkResearchLoopback. Это проверяет вход анализа. В среде отсутствовали Android SDK, adb и эмулятор. Реальные входы Android «Создание» и «Улучшение» не проверены. Изменений Android и подтверждённых дефектов его таймеров, жизненного цикла или сохранения на этих данных нет. R11-10 остаётся BLOCKED.

Оба варианта --stop выбирают последний сеанс RESEARCH либо указанный через --session и --build. В итог не попадают исходные идентификаторы. Прежний общий отчёт без --stop сохраняет старые поля, включая идентификаторы, и предназначен для локальной работы. Контрольные суммы обязательны. Повреждение JSON необязательной истории не мешает чтению основного журнала. Поле missingSlots учитывает также дифференциальную выгрузку, его нельзя складывать с omitted и byteLimit. Повреждённые строки без идентификатора учитываются консервативно для всего файла.

Время упорядочивается по seq с проверкой elapsedMs. Последовательность отражает запись событий, не время сетевого действия. Границы ±10 мс и ≥100 мс для обоих таймеров выбраны только для группировки, точные отклонения доступны. contextOnly не объясняет итог. confirmedDecisionCause обозначает непосредственное основание отказа. rootCause остаётся UNKNOWN без независимого доказательства. Отсутствие attemptId на checkpoint не компенсируется ближайшей попыткой. Для старого формата без данных по запуску или часам атрибуция ограничена.

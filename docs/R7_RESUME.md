# Продолжение R7.1

Ветка netevolve/round7. Открыть R7_PROGRESS.md, R7_ACCEPTANCE.tsv и docs/updates/NE-R7-001-005/requirements/INC_R6_0533.md. Исторические результаты сверять с матрицей R6 и ZIP в приватной копии пакета.

## Следующий контроль

1. На Huawei установить 1830 поверх 1829 обычным обновлением. Сверить прежние стратегии, каталоги, профили, Memory и историю.
2. В «Инструменты → Диагностические отчёты → Диагностические сессии» начать отдельную сессию. Через App Benchmark запустить BT01B, BT12 и BT03. Экспортировать полные ZIP. BT03 делает три последовательных локальных теста, BT12 проверяет контролируемые серии. Полевой трафик проверяется отдельно.
3. При успешном коротком контроле запустить небольшое создание или улучшение в ASARTA, убедиться в наличии локального контроля, внешних проб и исходной оценки. Остановить через интерфейс и проверить checkpoint, отчёт и отсутствие активного процесса. Повторить на T2 в отдельной сессии.
4. После коротких внешних испытаний повторить длительный контроль в ASARTA на одном исполнителе с горизонтом 85 мин 10 с и согласованной остановкой. Если возникает сбой, сохранить полную диагностическую сессию с terminal, очисткой и checkpoint. Переход на уровень 2 зависит от доказательства этого тракта.
5. Реализовать проверяемый активный монитор, внешний адаптер .netest, сравнение и хранение сессий, остальные действия BT02–16. Статусы сохранять отдельно от R6.

## Сборка и тесты

В Cloud используется существующий Gradle Wrapper, SDK 36, NDK 27.1.12297006 и JDK 21 из /workspace/work/toolchain. Перед сборкой установить те же переменные среды, что в R6_RESUME.md. Сохранять XML после каждого отдельного прогона.

```bash
./gradlew --no-daemon --offline --continue --max-workers=2 -PnetevolveSourceCommit="$(git rev-parse HEAD)" \
  :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew --no-daemon --offline --max-workers=2 -PnetevolveUiSnapshots \
  -PnetevolveRobolectricSdk=/workspace/work/toolchain/robolectric-sdk :app:testDebugUnitTest \
  --tests '*AndroidAuditFlowsTest' --tests '*AndroidBenchmarkFlowTest'
./gradlew --no-daemon --offline --max-workers=2 -PnetevolveUiSnapshots \
  -PnetevolveRobolectricSdk=/workspace/work/toolchain/robolectric-sdk :app:testDebugUnitTest --tests '*AndroidUiSnapshotTest'
```

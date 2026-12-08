# Продолжение NetEvolve R8

Ветка `netevolve/round8`. Начать с [R8_PROGRESS.md](R8_PROGRESS.md), [R8_ACCEPTANCE.tsv](R8_ACCEPTANCE.tsv) и [ТЗ v1.5.0](updates/NE-R8-001-015/NetEvolve_R8_Consolidated.md). Не переносить статус отдельного теста на весь критерий.

1. Установить 1831 поверх 1830 на Huawei без очистки данных. Сверить стратегии, пользовательские каталоги, профили, базу Memory и историю исследований.
2. До запуска исследования дважды открыть «Лаборатория → Создание стратегий», вернуться назад, повторить после холодного старта и при отключённой сети, проверить портретную и альбомную ориентации. При сбое открыть «Инструменты → Диагностика → Собрать полный отчёт» после перезапуска. Указать время и версию. При доступном ADB добавить атрибутированный стек Android. Экспорт не реконструирует приватные данные или несобранный стек.
3. Запустить BT01, BT01B, BT12 и локальный BT03. Экспортировать отдельные результаты. Согласовать независимый HTTPS endpoint с контрольными объектами и хешами до внешней приёмки. Провести короткие испытания одного исполнителя отдельно в ASARTA и T2, фиксируя маршрут, причины отказа, контрольный объект, числа проб, checkpoint и подтверждённую очистку. Продолжить endurance 85 мин 10 с с согласованным бюджетом только после короткой проверки.
4. Реализовать production-парное измерение и проверку полного ответа с аттестацией маршрута. Закрыть BT04/05/06 с одним исполнителем, затем тестировать 2/4/8. Фиксированный уровень выше допуска остаётся блокированным.
5. Независимо от устройства продолжить Confidence L0–L3 и безопасный обмен V2 с подтверждённым форматом, Flight Recorder и Reliability Center, историю/инкрементальный экспорт, встроенные исполняемые сценарии и matched NAE-BT. За основу брать имеющиеся парсер, Measurement, ResearchStore, бенчмарк и Memory, без параллельных хранилищ того же назначения.
6. Для визуальной приёмки открыть все пять вкладок на планшете и телефоне в RU/EN, обеих темах, системной теме и ориентациях. Сравнить с сохранёнными HTML R5/R6/R7 и проверить новые состояния. Хостовые рендеры не являются скриншотами физического APK.

## Команды облачной проверки

```sh
root=/workspace/work/toolchain
export JAVA_HOME="$root/jdk" ANDROID_HOME="$root/android" ANDROID_USER_HOME="$root/android-user" GRADLE_USER_HOME="$root/gradle"
export JAVA_TOOL_OPTIONS="-Duser.home=$root/java-user"
source_commit=$(git rev-parse HEAD)
./gradlew --no-daemon --offline --continue --max-workers=2 -PnetevolveSourceCommit="$source_commit" :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew --no-daemon --offline --max-workers=2 -PnetevolveSourceCommit="$source_commit" -PnetevolveUiSnapshots -PnetevolveRobolectricSdk="$root/robolectric-sdk" :app:testDebugUnitTest --tests '*AndroidAuditFlowsTest' --tests '*AndroidBenchmarkFlowTest'
./gradlew --no-daemon --offline --max-workers=2 -PnetevolveSourceCommit="$source_commit" -PnetevolveUiSnapshots -PnetevolveRobolectricSdk="$root/robolectric-sdk" :app:testDebugUnitTest --tests '*AndroidUiSnapshotTest'
bash scripts/native-readiness-smoke.sh
node scripts/check-native-round2.mjs
python3 scripts/check-strategy-icu.py
```

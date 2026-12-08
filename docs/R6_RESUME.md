# Возобновление NetEvolve R6

Рабочая ветка `netevolve/round6`. Проектные исходники ранее проверенного APK 1828 в `3f011f0`. Документы R6 в `docs/updates/NE-R6-001/`.

## Следующая проверка

1. Установить APK 1829 обычным обновлением поверх локальной версии 1828 на Huawei. Сверить прежние настройки, папки, выбранные стратегии, маршрутизацию, каталоги, исследования и Adaptive Memory.
2. В «Инструменты → Бенчмарк приложения» экспортировать JSON реестра, импортировать `01_Fixture_Smoke.netest`, запустить после предпросмотра, экспортировать полный ZIP. Сверить три результата с контрольными значениями и сверить суммы. Повторить с `02_Core_Regression.netest` при свободном тестовом тракте, сравнить фактические args, PID, маршрут и остановку.
3. В ASARTA Wi-Fi и T2 mobile по отдельности выполнить физические контроли S14.39 и S56.4, ручной сценарий `04_Morphe_Manual.netest` и сопоставимые ручные измерения. Сценарий с включённым активным мониторингом остаётся заблокирован до реализации проверяемого адаптера маршрута. Сверить Android-фон, отмену, смерть процесса, повторный запуск и оболочку обеих тем.
4. После проверок завершать открытые разделы `R6_ACCEPTANCE.tsv` и `R6_COVERAGE.tsv`. Приоритет — измеренный маршрут активного мониторинга, внешние фоновые тесты, воспроизведение допустимых сырых результатов, диагностика по заранее одобренному плану и сквозные проверки прежних функций. Проверка одного worker обязательна до увеличения параллельности.

## Команды Cloud

Из текущего checkout. Сохранять XML после каждого вызова Gradle.

```bash
toolchain=/workspace/work/toolchain
export JAVA_HOME="$toolchain/jdk"
export ANDROID_HOME="$toolchain/android"
export ANDROID_USER_HOME="$toolchain/android-user"
export GRADLE_USER_HOME="$toolchain/gradle"
export JAVA_TOOL_OPTIONS="-Duser.home=$toolchain/java-user"
source_commit="$(git rev-parse HEAD)"
./gradlew --no-daemon --offline --max-workers=2 -PnetevolveSourceCommit="$source_commit" \
  :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew --no-daemon --offline --max-workers=2 -PnetevolveSourceCommit="$source_commit" \
  -PnetevolveUiSnapshots -PnetevolveRobolectricSdk="$toolchain/robolectric-sdk" :app:testDebugUnitTest \
  --tests '*AndroidAuditFlowsTest' --tests '*AndroidBenchmarkFlowTest'
./gradlew --no-daemon --offline --max-workers=2 -PnetevolveSourceCommit="$source_commit" \
  -PnetevolveUiSnapshots -PnetevolveRobolectricSdk="$toolchain/robolectric-sdk" :app:testDebugUnitTest \
  --tests '*AndroidUiSnapshotTest'
bash scripts/native-readiness-smoke.sh
node scripts/check-native-round2.mjs
python3 scripts/check-strategy-icu.py
```

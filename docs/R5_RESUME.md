# Продолжение R5

1. Открыть `R5_PROGRESS.md` и `R5_ACCEPTANCE.tsv`. Утверждённое ТЗ, DNS-эталоны и первичные критерии лежат в `docs/updates/NE-R5-001-008/`. Работать в `netevolve/round5`, сверив дерево и последние коммиты.
2. Первый блокирующий шаг — подтвердить один изолированный worker на Android и сравнить S14.39 в ручном тесте, автономном исследовании, мониторинге и Morphe. Для включённого VPN отдельно завершить переключение с подтверждением фактического запуска и откатом. Для DNS сверить отличия из трёх сопоставлений в архиве скриншотов.
3. Проверить App/AndroidTest APK и JVM/Robolectric. Сгенерировать скриншоты хост-рендера, хранить их как отдельный тип доказательства. Сценарии с фактическим ядром, мобильными сетями и изображениями с устройства требуют Huawei.
4. При нехватке диска удалять только регенерируемые промежуточные файлы или запускать обычные JVM-тесты и Robolectric отдельно. Результаты промежуточных сборок сохранены в `work/toolchain` текущей Cloud-среды.


## Команды проверки

Из каталога репозитория в текущей Cloud-среде:

```bash
toolchain=/workspace/work/toolchain
JAVA_HOME="$toolchain/jdk" ANDROID_HOME="$toolchain/android" ANDROID_USER_HOME="$toolchain/android-user" GRADLE_USER_HOME="$toolchain/gradle" JAVA_TOOL_OPTIONS="-Duser.home=$toolchain/java-user" ./gradlew --no-daemon --offline --continue --max-workers=2 -PnetevolveUiSnapshots   -PnetevolveRobolectricSdk="$toolchain/robolectric-sdk" :app:testDebugUnitTest   :app:assembleDebug :app:assembleDebugAndroidTest
JAVA_HOME="$toolchain/jdk" bash scripts/native-readiness-smoke.sh
node scripts/check-native-round2.mjs
python3 scripts/check-strategy-icu.py
```

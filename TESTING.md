# Сборка и проверки

На Linux нужны JDK 21, Android SDK Platform 36, Build Tools 35.0.0, NDK 27.1.12297006 и CMake 3.22.1. Используйте Gradle Wrapper 8.14.3 c проверкой SHA-256. Установка в отдельный каталог SDK и отдельный `ANDROID_USER_HOME` изолирует настройки и debug-ключ от других проектов.

```sh
git submodule update --init --recursive
sdkmanager 'platforms;android-36' 'build-tools;35.0.0' 'ndk;27.1.12297006' 'cmake;3.22.1'
./gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
"$ANDROID_HOME/build-tools/35.0.0/aapt" dump badging app/build/outputs/apk/debug/app-universal-debug.apk
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify app/build/outputs/apk/debug/app-universal-debug.apk
```

Debug пригоден для установки после проверки подписи. Release собирается без ключа. Конфигурация закрепляет версии инструментов и исходников. Побайтовое совпадение APK между Linux-средами и независимыми debug-ключами не проверено.

## Результаты в Cloud

- Сборка прошла с Temurin 21.0.13.1+2. CI закреплён на Temurin 21.0.9+10. Выполнены `:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:assembleRelease`, `:app:assembleDebugAndroidTest`. JVM: 1 тест, 0 ошибок.
- Универсальный debug APK содержит `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`. Проверены `aapt dump badging`, `apksigner verify` и `zipalign -P 16 -c 4`. SHA-256 локального APK — `3b727b6cc81b4942cc9dc3425744bedb6c49568705e1c5c442c87d506a15629f`.
- `aapt dump xmltree` подтвердил манифестный сервис `:test_native` в debug APK. Инструментальные тесты собраны, запуск на Android и прогоны ASARTA/T2 ещё не проведены.
- `.github/workflows/android.yml` прошёл actionlint 1.7.7. Запуск на GitHub требует публикации ветки.

## Изоляция ядра

- На Linux собран ByeDPI `ba532298` через GCC без изменений исходников. Два процесса пересылали запросы через разные loopback SOCKS-порты к локальному HTTP-серверу. После SIGKILL тестового процесса его endpoint перестал отвечать, рабочий сохранил доступ, а повторный запуск тестового процесса занял тот же порт.
- `NativeIsolationTest` проверяет аналогичный сценарий с Android-сервисами и локальным TCP-ресурсом. Запускать на чистой установке Lab с выключенным автозапуском рабочего режима. Команда для подключённого устройства: `./gradlew :app:connectedDebugAndroidTest`.
- Проверка чтения экспорта оригинала добавлена в `ExampleInstrumentedTest`.

## План устройств

- Проверить реальный Android SDK планшета, установить пакет Lab рядом с оригиналом и проверить импорт его экспорта, запуск VPN/Proxy и штатный тестировщик.
- Проверить изоляцию двух процессов на локальных ресурсах и смену сети, остановку приложения и отзыв VPN. Записать, какой endpoint принял поток и на какой сети.
- Проверить физические ASARTA и T2 отдельными сериями. Зафиксировать версии, сеть, конфигурацию, объём, повторы и ошибки.
- Для статистики и классификации применять контролируемые данные с известным ответом. Для DNS/TCP/TLS/HTTP использовать локальные контролируемые сервисы. Отдельно проверять миграции, остановку и восстановление.

## Панель и DNS Benchmark

- JVM-проверки охватывают нормализацию домена, проверку ввода, nearest-rank P50/P95 и пустую выборку.
- `DashboardSmokeTest` проверяет переходы между страницами Lab, открытие DNS Benchmark, выбор приложений и резервное копирование.
- На устройстве проверить узкую и широкую компоновку, пустое состояние и ранее сохранённые результаты, переходы к настройкам и VPN. В DNS проверить публичный домен, имя без записи, недоступную сеть, отмену, смену сети и содержимое CSV.
- Для сборки панели проверены три JVM-теста, идентификатор APK, новый launcher, четыре ABI, debug-подпись и 16-КиБ выравнивание APK. SHA-256 APK панели — `c111e46228fb549aaa3492b421d553305f2a514d8aa9cbf28192ca65637d3dd5`.

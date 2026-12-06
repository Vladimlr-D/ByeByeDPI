# Сборка и проверки

На Linux нужны JDK 21, Android SDK Platform 36, Build Tools 35.0.0, NDK 27.1.12297006 и CMake 3.22.1. Используйте Gradle Wrapper 8.14.3 c проверкой SHA-256. Установка в отдельный каталог SDK и отдельный `ANDROID_USER_HOME` изолирует настройки и debug-ключ от других проектов.

```sh
git submodule update --init --recursive
sdkmanager 'platforms;android-36' 'build-tools;35.0.0' 'ndk;27.1.12297006' 'cmake;3.22.1'
./gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
"$ANDROID_HOME/build-tools/35.0.0/aapt" dump badging app/build/outputs/apk/debug/app-universal-debug.apk
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify app/build/outputs/apk/debug/app-universal-debug.apk
```

Debug пригоден для установки после проверки подписи. Release собирается без ключа. Конфигурация закрепляет версии инструментов и исходников. Побайтовое совпадение APK между Linux-средами и независимыми debug-ключами не проверено.

## План устройств

- Проверить реальный Android SDK планшета, установить пакет Lab рядом с оригиналом и проверить импорт его экспорта, запуск VPN/Proxy и штатный тестировщик.
- Проверить изоляцию двух процессов на локальных ресурсах и смену сети, остановку приложения и отзыв VPN. Записать, какой endpoint принял поток и на какой сети.
- Проверить физические ASARTA и T2 отдельными сериями. Зафиксировать версии, сеть, конфигурацию, объём, повторы и ошибки.
- Для статистики и классификации применять контролируемые данные с известным ответом. Для DNS/TCP/TLS/HTTP использовать локальные контролируемые сервисы. Отдельно проверять миграции, остановку и восстановление.

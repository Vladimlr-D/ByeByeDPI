# Архитектура

## Исходная база

Upstream `romanvht/ByeByeDPI`, commit `e0061427e7d1fea14b4178c908c5f8c2d60d8b3f`. Один модуль `:app`, Kotlin/XML, Gradle Wrapper 8.14.3, AGP 8.11.0, Kotlin 2.2.0, compile SDK 36, target 34, min 21. CMake собирает ByeDPI, отдельный ndk-build собирает HEV. Целевые ABI: arm64-v8a, armeabi-v7a, x86 и x86_64.

Основные Android-файлы находятся в `app/src/main/java/io/github/romanvht/byedpi/`.

| Участок | Фактический путь и поведение |
|---|---|
| VPN и Proxy | `services/ByeDpiVpnService.kt` создаёт TUN, исключает собственное приложение в режимах disable/blacklist и применяет списки пакетов. `services/ByeDpiProxyService.kt` поднимает локальный SOCKS. |
| Управление | `services/{ServiceManager,NativeEngine,NativeSession,EngineProtocol}.kt` запускают и останавливают сервисы через Messenger, проверяют старт и отслеживают смерть процесса. |
| Нативный тракт | `NativeSession.startNative` соединяет TUN → HEV → один настроенный SOCKS endpoint ядра. `app/src/main/cpp/byedpi-jni.c` защищает однократный запуск глобальным флагом. VPN и рабочий Proxy объявлены в одном `:native` процессе в манифесте. В Lab привязанный тестовый сервис работает в `:test_native` с собственным нативным состоянием. |
| Тестер | `services/TestService.kt` останавливает рабочий сервис, последовательно запускает подготовленные команды. `utility/SiteCheckUtils.kt` отправляет пробы через SOCKS. Текущий результат хранится через AtomicFile. Ручной тестер по-прежнему останавливает рабочую сессию перед серией. Для одновременных измерений осталось проверить локальные порты и фактический сетевой маршрут. |
| Стратегии | `core/ByeDpiProxyPreferences.kt`, `utility/{ArgumentsUtils,ConfigurationUtils,ValidateUtils}.kt` формируют argv. Нативный разбор в `app/src/main/cpp/byedpi/main.c` определяет фактическую грамматику. |
| Данные | `utility/{SettingsUtils,DomainListUtils,HistoryUtils}.kt` используют SharedPreferences и файлы. Экспорт настроек содержит идентификатор приложения. |
| Маршрутизация | Текущее раздельное туннелирование действует при создании VPN. В HEV потенциальная точка атрибуции — TCP accept и UDP receive в `src/hev-socks5-tunnel.c`, до отправки в SOCKS. Один SOCKS endpoint сам по себе не передаёт UID приложения. |

## Планируемые интерфейсы

- Профиль сети → профиль приложения → группа ресурсов → правило → ревизия стратегии. Если нет точного совпадения, действует явная политика профиля. При неоднозначном домене общий CDN IP остаётся неоднозначным.
- Сначала проверить UID по 5-tuple на API 29+ и передачу выбранного маршрута из HEV. Продумать fallback API 21–28 и shared UID. Проверить исходящие сокеты через VpnService.protect или явное исключение UID форка в поддерживаемых режимах, включая смену сети.
- Рабочий и тестовый процессы разделены. Использование независимых локальных endpoint подтверждено на Linux. Проверить одновременную работу VPN/Proxy и тестового SOCKS, остановку и падение дочернего процесса, фактическую сеть и влияние на обычный трафик.
- Общие записи измерений и сетевой контекст используются лабораторией, DNS Benchmark и диагностикой. История измерений независима от меняющихся настроек; пользовательские правки создают новую ревизию. Выбор схемы базы после проверки жизненного цикла.

## Сторонние компоненты

| Компонент | Проверенная ревизия и лицензия |
|---|---|
| ByeByeDPI | `e0061427`, GPL-3.0 по корневому LICENSE |
| ByeDPI | `ba532298`, MIT |
| hev-socks5-tunnel / hev-socks5-core / hev-task-system | `4d6c334d` / `4be2e621` / `8d83bbbf`, MIT по LICENSE в подмодулях |
| lwIP | `07dbf162`, BSD-3-Clause по LICENSE |
| HEV YAML / libyaml | `efa36117`, MIT по License и сопровождающим уведомлениям |
| AndroidX, Material, Gson | Apache-2.0 по POM для прямых библиотек и разрешённых транзитивных зависимостей `releaseRuntimeClasspath`, включая Kotlin, KotlinX, JetBrains annotations, JSpecify и error_prone_annotations. Guava listenablefuture 1.0 наследует лицензию из guava-parent 26.0-android. |
| JUnit | EPL-1.0, только тестовая конфигурация |
| dnsbench / white-list-test | Функциональные референсы. GitHub сообщает Apache-2.0 у dnsbench и отсутствие распознанной лицензии у white-list-test. Код и данные референсов не включены. |

Сохранять лицензионные тексты, атрибуцию и соответствующий исходный код при публикации APK.

## Интерфейс Lab

- `LabDashboardActivity` — штатная точка входа для запуска с домашнего экрана. Она наблюдает состояние из `ByeDpiStatus` и `TestService`. Стратегии включаются в сравнение, когда тестер завершил все запланированные пробы. Его критерий HTTP-доступности допускает статусы ошибки HTTP. Управление рабочим соединением открывает прежнюю MainActivity, раздел приложений и резервные копии используют существующие фрагмент и импортёр.
- `DnsBenchmarkActivity` запускает отдельные запросы через Android `DnsResolver` (API 29+) для выбранного домена. Серия привязана к активному `Network`, чередует A/AAAA, проверяет смену сети и ограничивает затраты десятью запросами. Системный DNS и его транспорт выбирает ОС. Статистика nearest-rank и нормализация домена вынесены в тестируемый Kotlin. Выбор файла CSV идёт через Android Storage Access Framework.

# R11 · диагностические улучшения от 1907 (WIP, 25.12.2026)

Основание: пользовательский раунд предложений по [ролику Vela Mirel](https://youtu.be/GkP7D0fC5DM), с окончательной корректировкой в 00:54 МСК и указанием начать реализацию в 00:55. База: точный исходник выданной R11.1907 `9814a15ac4f56e9e03ecc515e9ec163936117b74`, новая ветка `netevolve/readiness-diagnostics-1908`; старый PR #2 не перезаписывается.

## Изменения WIP

- «Инструменты → Диагностические отчёты → Готовность и профили сети»: локальные наблюдения разрешения VPN, уведомлений, исключения из оптимизации батареи и настройки автоматического времени; не измеряют качество связи. Неизвестный вид сети не угадывается. Отдельные сохраняемые настройки подробности диагностического представления Wi-Fi и мобильной сети не меняют сетевые настройки.
- Независимая карточка обнаружения известного клиента Telegram, без утверждения о подключении. Общая кнопка обновляет наблюдения устройства и Telegram; действий с сетью или прокси не выполняет.
- Предпросмотр точного обезличенного отчёта готовности и копирование только показанного текста по явному действию. Существующий полный ZIP и журнал не меняются.
- В App Benchmark — кнопка системных сведений о YouTube/Morphe. Только ручная очистка кэша пользователем; нет сброса данных, новых разрешений или автоматической очистки.
- App Benchmark BT21 проверяет целостность фиксированных локальных тел 16/24 КиБ: полное, усечённое и изменённое тело, ограниченное время и отмена. Негативная фикстура подтверждает обнаружение ошибки, а не внешний сервис. Никаких внешних адресов, выбора стратегии, изменения рейтинга, сети или Adaptive Memory. Удалённая из 1907 «Локальная проверка» Top-10 не возвращается.
- Прежние приёмочные ворота, алгоритм N.A.E., сетевые режимы, настройки приложения и данные сохраняются. Ручная длительная проверка воспроизведения исключена из перечня новых функций по решению владельца; Android TV отложен.

## Проверки и незавершённое

Добавлены JVM проверки состояний и изоляции профилей, loopback-контроль BT21 и интеграция через BenchmarkRunner, Robolectric проверки навигации и системного назначения кнопки кэша. Старый тест перечня App Benchmark обновлён на новый идентификатор BT21 без изменения старых контрактов. Результаты CI пока не получены. Исходная версия APK не увеличена на этом WIP: сборка тестового обновления только после зелёной CI, отдельного увеличения версии и проверки подписи. Никаких PASS физической приёмки.

Отдельный прокси/автоматический выбор сетевой конфигурации не реализован; независимые функциональные данные для сводной оценки всё ещё отсутствуют. Функции существующего измерения и ранжирования не заменены. Следующий шаг: точная CI данного WIP, исправление обнаруженных регрессий, затем проверка пригодности для выпуска.

### CI 51674536718

Проверка реестра прошла. Подготовка Java остановилась до компиляции: API Adoptium временно отключён на период расследования инцидента безопасности. Не повторять автоматические запросы к этому API. Для WIP хост-тестов выбран уже установленный в образе GitHub Actions JDK 21.0.13, с проверкой версии и без скачивания из затронутого API. [Описание точного образа](https://github.com/actions/runner-images/blob/ubuntu24/20261129.29/images/ubuntu/Ubuntu2404-Readme.md). Это изменение среды теста, не исправление приложения; проверка и упаковка APK отдельно.

CI 51674713642: фактический предустановленный runner JDK — `21.0.13.1`, а опубликованный README показывал `21.0.13`. Строгая проверка остановилась до компиляции. Уточнена проверка до фактически наблюдавшейся версии; без обращения к Adoptium API.

CI 51674931595 (`63fb7390`): JDK и Android SDK успешно установлены, Kotlin/ресурсы скомпилированы; 470 тестов, 1 отказ (`PlaybackCacheSettingsTest.missingAppsDoNotLaunchSettingsWithoutExplicitChoice`, NPE при проверке ещё не полученного Intent). В Robolectric используется PAUSED looper: кнопки AppCompat AlertDialog отсылают callback через Handler. Уточнено ожидание main looper после отрицательного и положительного действия, прежние проверки отсутствия самопроизвольного запуска и точного Intent сохранены. Повторный запуск должен подтвердить причину; исходная производственная логика не изменена.

### Host acceptance and package candidate
- Exact source `9b89ba734023d82634bfb9e11f9b9759476fe6e3`, [CI 51675959266](https://github.com/Vladimlr-D/ByeByeDPI/actions/runs/51675959266): 470 tests in 70 XML suites, 0 failures, errors or skips; artifact 17803584668 verified against SHA-256 `bdc8ead973c4cb46210b85b27dc5f4f9f7449493cfe29439cb31274c2df359e2`. New DeviceReadinessFlowTest 2/2, PlaybackCacheSettingsTest 2/2, LocalTransferIntegrityTest 4/4, DeviceReadinessTest 3/3. Tablet landscape host screenshots show Tools entry and cache shortcut; no physical device acceptance.
- Package candidate R11.1908: increment versionCode, R9_APK_VERSION expected 1908 (previous 1907), allow packaging on this exact branch only; keep the other WIP markers and branch rules. Full exact-source CI and distribution signer verification required. No claim of delivery before verified signer, ZIP alignment, source/ABI/version and SHA-256. No further product behavior changed in packaging commit.

### Delivered R11.1908 · 25.12.2026 01:27 МСК

- Exact package source `c7bc5a7ae3d65fbd8fd0b46cf7b0544ca6c53ac0`, [Android Lab 51676930495](https://github.com/Vladimlr-D/ByeByeDPI/actions/runs/51676930495): successful host tests, build and package checks. 470 tests; zero failures, errors or skips. Artifacts host 17805194840, CI-only debug 17805792555, signing tools 17803859354 verified by API SHA-256, CRC and required test cases.
- Distribution APK `NetEvolve-R11-1908.apk`: 11 220 246 bytes, SHA-256 `d604e786bab64d74f4d2834c5669ea58f39aada0781c1fb3e76f263d0536ab97`, package `io.github.romanvht.byedpi.lab`, versionCode 1908, R11.1908 • N.A.E. 11, four ABI, Android 21 minimum / target 34; exact source embedded, APK payload unchanged during local signing, 16 KiB alignment and signature schemes v1/v2/v3 verified. Actual previous distributed APK 1907 hash `bc70807e5c990156bdd596af63e81c246d0bcf9fca660c2e3d1301b8811eeef8` was independently checked with signer `871bacfa9c2573f398d073d4863f7b2c1f9cce7416ff2c2aedb16b4ebd889b8a`; new APK exactly matches that signer. Legacy signer field differs; this is an in-place update of actual delivered 1907, not a package signed for a different legacy key. Authorized signing material was used locally and removed from the working directory. No keys/passwords in repository.
- Delivered to owner chat as APK. Physical acceptance pending: OnePlus Tools readiness page, profile display independence, system cache shortcut opens correct app, BT21 checks in App Benchmark (six local control outcomes). Host tests do not establish network functionality. Independent proxy/automatic config switching, generalized working composite rating, full service operation observations and full ZIP preview remain outside this delivered scope. No previous rating/strategy selection changed; Android TV deferred.

<p align="center">
  <img src="docs/branding/relay-cover.svg" alt="RELAY — Simply Connected" width="100%">
</p>

<p align="center">
  <a href="https://github.com/itwin20-sketch/v2rayNG/releases/latest"><img alt="Stable 2.0.0" src="https://img.shields.io/badge/stable-2.0.0-1689AA"></a>
  <img alt="Android 7.0+ · ARM64" src="https://img.shields.io/badge/Android-7.0%2B%20%7C%20ARM64-444444">
  <a href="LICENSE"><img alt="GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-blue"></a>
</p>

<p align="center"><b>Русский</b> · <a href="#english">English</a></p>

## О проекте

**RELAY** — бесплатный Android-клиент с открытым исходным кодом, основанный на [v2rayNG](https://github.com/2dust/v2rayNG) и [Xray-core](https://github.com/XTLS/Xray-core). Проект ориентирован на управление собственными конфигурациями, понятный интерфейс и устойчивую работу соединения. Без рекламы и обязательной регистрации. RELAY не предоставляет серверы или подписки.

## Текущая версия

**2.0.0 Stable Edition** · ARM64 · Android 7.0+ · versionCode 4000804

[Официальный релиз и APK](https://github.com/itwin20-sketch/v2rayNG/releases/tag/relay-v2.0.0) · [Все версии](https://github.com/itwin20-sketch/v2rayNG/releases) · [Исходники 2.0.0](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.0)

SHA-256 опубликован в описании релиза. Установка обновления с 1.9.3 до 2.0.0 через встроенный баннер проверена пользователем на физическом устройстве после ручной проверки новой версии.

## Smart Connect и профили сетей

Smart Connect управляет подключением при изменении сети. Для Wi-Fi и мобильной сети можно настроить независимые профили, основной и резервные серверы, автоматическое восстановление и доверенные Wi-Fi-сети. В обычном режиме при переподключении часть трафика может временно идти напрямую. Защищённый режим требует системной блокировки подключений без VPN; исключённые приложения могут потерять доступ к сети.

## Возможности

| Компонент | Назначение |
| --- | --- |
| Smart Connect | Управление подключением и восстановление при сбоях |
| Wi-Fi / LTE | Независимые профили и фильтры каталога |
| Smart Ping 2.0 | Проверки TCP и прокси, отдельная история сетей, сортировка по надёжности |
| Smart Backup | Экспорт и восстановление настроек, поддержка зашифрованных копий |
| Подписки | Импорт, обновление, информация о трафике и сроках |
| Персонализация | Светлая и тёмная темы, акценты, масштаб шрифта, плотность и панель управления |
| Управление | Статистика, таймер, пауза, перезапуск, виджеты и системная плитка |
| Маршрутизация | Правила и выбор приложений |
| Расширенные настройки | Fragment, Noise и Mux |
| OTA | Проверка обновлений, прогресс загрузки и системная установка |
| VPN Doctor | Диагностика подключения с известными ограничениями |

## Интерфейс и документация

[Галерея скриншотов](docs/screenshots/README.md) · [Методика Smart Ping](docs/smart-ping-audit.md) · [Оптимизация](docs/smart-optimization.md) · [VPN Doctor](docs/vpn-doctor-2.md) · [Сопровождение репозитория и OTA](docs/repository-maintenance.md)

## Сообщество

[Telegram — RELAY](https://t.me/Relay_go) · [RELAY Community](https://t.me/Relay_go_chat) · [GitHub Issues](https://github.com/itwin20-sketch/v2rayNG/issues)

При сообщении об ошибке укажите версию RELAY, Android, модель устройства и шаги воспроизведения. Не публикуйте приватные ключи, пароли, адреса серверов, ссылки подписок, QR-коды или резервные копии.

## Статус разработки

Версия 2.0.0 содержит исправления безопасности Tasker, правил системного резервирования и обработки HTTP-перенаправлений, обновлённую криптографическую зависимость и Xray ARM64 на прежней ревизии с исправленными зависимостями. HEV и Smart Connect сохранены. По отчёту сборки: 350 JVM-тестов, 0 ошибок Lint; OSV не вернул предупреждений для 48 проверенных пакетов фактической сборки. Это не гарантия отсутствия уязвимостей.

- [Исходники и инструкция сборки Xray ARM64](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.0/experiments/xray-dependencies)
- [Ветка разработки 2.0.0](https://github.com/itwin20-sketch/v2rayNG/tree/feature/relay-v2.0.0-stable-edition)

### Известные ограничения

VPN Doctor проверен не на всех серверных конфигурациях. Новая активация Smart Lock недоступна. Перенос резервной копии на другое устройство ещё не полностью проверен. Сравнительные измерения автономности не завершены. Публичный релиз 2.0.0 предназначен для ARM64; адаптация Android TV и других ABI требует отдельной проверки.

### Дорожная карта

| Этап | Статус |
| --- | --- |
| 1.9.3 Smart Simplicity | Завершён |
| 1.9.4 Smart Cleanup | Завершён |
| 2.0.0 Stable Edition | Выпущен |
| RELAY TV Edition | Запланировано отдельное тестирование |
| Smart Transfer: отправка подписок с телефона на Android TV | Запланировано для TV Edition |
| VPN Doctor, Smart Lock | Отложены до отдельного согласования |

Quick Profiles, Smart History, отдельный Smart DNS и Delta Update не входят в обязательный план.

## Лицензия и авторство

RELAY — форк [2dust/v2rayNG](https://github.com/2dust/v2rayNG). Благодарность авторам оригинального проекта, [Xray-core](https://github.com/XTLS/Xray-core) и зависимостей. Сохраняются исходные уведомления об авторских правах и условия [GNU GPL v3](LICENSE). Отдельные компоненты могут иметь собственные лицензии.

[Исходная документация v2rayNG](https://github.com/itwin20-sketch/v2rayNG/blob/e0df2645056ba78cc0c71cdf1bec7b1ee6e6eb46/README.md) сохранена для справки, включая инструкции разработки и GeoIP/GeoSite. Указанные там ссылки и GPG-ключ относятся к оригинальному проекту, а не к подписи релизов RELAY.

---

## English

**RELAY — Simply Connected.** A free, open-source Android client based on [v2rayNG](https://github.com/2dust/v2rayNG) and [Xray-core](https://github.com/XTLS/Xray-core). Designed for user-managed configurations, usability and connection stability. No ads or mandatory registration. RELAY does not supply servers or subscriptions.

### Current release

**2.0.0 Stable Edition** · Android 7.0+ · ARM64 · version code 4000804

[Official release and APK](https://github.com/itwin20-sketch/v2rayNG/releases/tag/relay-v2.0.0) · [All releases](https://github.com/itwin20-sketch/v2rayNG/releases) · [Source code](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.0)

The SHA-256 checksum is provided in the release notes. The user tested the in-app OTA upgrade from 1.9.3 to 2.0.0 on a physical device after manually refreshing the update check.

### Features

Smart Connect provides independent Wi-Fi and cellular profiles, primary and fallback servers, reconnection and trusted Wi-Fi settings. In normal mode, some traffic may briefly bypass the tunnel during reconnection. Protected mode requires Android's block-connections-without-VPN option and may prevent excluded apps from accessing the network.

| Feature | Purpose |
| --- | --- |
| Smart Ping 2.0 | Separate TCP/proxy checks, per-network history and reliability sorting |
| Smart Backup | Export and restore settings with encrypted backup support |
| Subscriptions | Import, refresh, usage and expiration information |
| Personalization | Light/dark themes, accents, font scale, density and control panel |
| Connection controls | Statistics, timer, pause, restart, widgets and Quick Settings tile |
| Routing | Per-app selection and routing rules |
| Advanced settings | Fragment, Noise and Mux |
| OTA | Update discovery, download progress and system installation |
| VPN Doctor | Connection diagnostics, subject to known limitations |

### Interface and documentation

[Screenshots](docs/screenshots/README.md) · [Smart Ping methodology](docs/smart-ping-audit.md) · [Optimization](docs/smart-optimization.md) · [VPN Doctor](docs/vpn-doctor-2.md) · [Repository and OTA maintenance](docs/repository-maintenance.md)

### Community

[Telegram channel](https://t.me/Relay_go) · [RELAY Community](https://t.me/Relay_go_chat) · [GitHub Issues](https://github.com/itwin20-sketch/v2rayNG/issues)

For bug reports, include RELAY version, Android version, device model and reproduction steps. Never publish private keys, passwords, server addresses, subscription URLs, QR codes or backup files.

### Release status and roadmap

Version 2.0.0 includes Tasker authorization, Android backup exclusions, stricter HTTP redirect handling, an updated cryptographic dependency and Xray rebuilt at the pinned revision with patched dependencies. HEV and Smart Connect are unchanged. The build report records 350 JVM tests, zero Lint errors and no OSV findings across 48 checked packages in the actual build; this is not a guarantee of security.

[ARM64 Xray sources and build instructions](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.0/experiments/xray-dependencies) · [2.0.0 development branch](https://github.com/itwin20-sketch/v2rayNG/tree/feature/relay-v2.0.0-stable-edition)

**Known limitations:** VPN Doctor is not verified on all configurations; new Smart Lock activation is unavailable; cross-device backup restoration and comparative battery measurements remain pending. The published build is ARM64; Android TV and other ABIs require separate validation.

Planned: RELAY TV Edition and Smart Transfer for sending subscriptions from a phone to Android TV. VPN Doctor and Smart Lock improvements are deferred. Quick Profiles, Smart History, standalone Smart DNS and Delta Update are outside the required roadmap.

### License and credits

RELAY retains the original authorship notices and [GPL-3.0 license](LICENSE). Thanks to the authors of [v2rayNG](https://github.com/2dust/v2rayNG), [Xray-core](https://github.com/XTLS/Xray-core) and third-party components, which may have separate licenses. [Original upstream documentation](https://github.com/itwin20-sketch/v2rayNG/blob/e0df2645056ba78cc0c71cdf1bec7b1ee6e6eb46/README.md) is preserved for technical reference.

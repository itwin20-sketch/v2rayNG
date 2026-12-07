# RELAY

![Логотип RELAY / RELAY logo](docs/branding/relay-logo.svg)

Независимый проект Android-клиента на базе [v2rayNG](https://github.com/2dust/v2rayNG) и [Xray-core](https://github.com/XTLS/Xray-core).

[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE) [![Android](https://img.shields.io/badge/platform-Android-444444.svg)](#техническая-информация) [![Releases](https://img.shields.io/badge/releases-RELAY-444444.svg)](https://github.com/itwin20-sketch/v2rayNG/releases)

Русский · [English](#english)

## О проекте

RELAY — личный бесплатный некоммерческий open-source проект. Разработка ориентирована на простой интерфейс, стабильность соединения и управление собственными конфигурациями. Проект не предоставляет VPN-серверы или платный доступ к ним.

## Возможности

| Компонент | Назначение |
| --- | --- |
| Smart Connect | Автоматическое переключение между настроенными профилями при изменении сети |
| Wi-Fi / LTE | Раздельные категории серверов и настройки для типов сети |
| Smart Backup | Экспорт и восстановление настроек и конфигураций; поддержка защищённых копий |
| Проверка серверов | Измерение задержки и отображение результатов |
| VPN Doctor | Диагностика подключения |
| Маршрутизация | Настройка правил и выбора приложений |
| Интерфейс | Темы, цветовые акценты, масштаб шрифта, панель управления |
| Управление | Виджеты, системная плитка, таймер и пауза |

## Техническая информация

- [Релизы RELAY](https://github.com/itwin20-sketch/v2rayNG/releases)
- [Релиз 2.0.3, примечания и контрольная сумма SHA-256](https://github.com/itwin20-sketch/v2rayNG/releases/tag/relay-v2.0.3)
- [Исходники версии 2.0.3](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.3)
- [Ветка разработки версии 2.0.3](https://github.com/itwin20-sketch/v2rayNG/tree/feature/relay-v2.0.3-smart-ping-performance)

Последний проверенный опубликованный релиз: **2.0.3 — Smart Ping Performance**, ARM64, пакет `com.v2ray.ang.glass`, код версии `4000811`.

Ветка `master` содержит актуальный код RELAY на базе стабильной версии 2.0.3. Каждый опубликованный APK связан с соответствующим тегом релиза.

[Скриншоты приложения](docs/screenshots/README.md) · [Сопровождение веток, релизов и OTA](docs/repository-maintenance.md)

Smart Ping 2.0 разделяет проверки TCP и прокси, хранит историю Wi-Fi и LTE отдельно и поддерживает сортировку по надёжности с Connection Score. [Методика замеров](docs/smart-ping-audit.md)

Баннер обновлений показывает объём, процент, скорость загрузки и примерное оставшееся время. [Оптимизация и проверка на Samsung](docs/smart-optimization.md)

VPN Doctor 2.0 показывает маршрут проверки, причины сбоя и рекомендации. Диагностический отчёт включает обезличенные данные. [Сценарии диагностики](docs/vpn-doctor-2.md)

Smart Update Fix проверяет дополнительный источник GitHub и сокращает кеш результата «обновлений нет» до шести часов. Обновление с версий 1.9.3 и 1.9.4 доступно через OTA. Стабильный выпуск использует тот же APK, что и Release Candidate. Измерение энергопотребления продолжается.

### Статус и известные ограничения

Работа VPN Doctor на отдельных конфигурациях не подтверждена. Новая активация Smart Lock недоступна. Проверка переноса резервной копии на другое устройство ещё не завершена.

Не публикуйте конфигурации, ключи, адреса серверов, ссылки подписок или резервные копии в открытых обсуждениях.

[Исходники и инструкция сборки Xray ARM64](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.0/experiments/xray-dependencies)

## План разработки

| Версия | Направление |
| --- | --- |
| 1.9.3 | Smart Simplicity |
| 1.9.4 | Smart Cleanup & Battery Optimization |
| 2.0.0 | Stable Edition |
| 2.0.1 | Smart Catalog Fix |
| 2.0.2 | Smart Category Fix |
| 2.0.3 | Smart Ping Performance |

VPN Doctor и Smart Lock отложены до отдельного согласования. Quick Profiles, Smart History, отдельный Smart DNS и Delta Update исключены из обязательного плана.

## Лицензия и авторство

Проект является форком [2dust/v2rayNG](https://github.com/2dust/v2rayNG). Благодарность авторам оригинального клиента и его зависимостей. Сохраняются исходные уведомления об авторских правах и условия [GNU GPL v3](LICENSE); отдельные компоненты могут иметь собственные лицензии.

[Исходная документация v2rayNG, включая инструкции разработки и GeoIP/GeoSite](https://github.com/itwin20-sketch/v2rayNG/blob/e0df2645056ba78cc0c71cdf1bec7b1ee6e6eb46/README.md) сохранена для справки. Указанные там ссылки и GPG-ключ относятся к оригинальному проекту, а не к подписи релизов RELAY.

---

## English

RELAY is an independent, free, non-commercial, open-source Android client derived from [v2rayNG](https://github.com/2dust/v2rayNG) and using [Xray-core](https://github.com/XTLS/Xray-core). It is developed as a personal project focused on usability, connection stability and user-managed configurations. It does not provide VPN servers or sell access to them.

Features include network-specific Wi-Fi and mobile profiles, Smart Connect, Smart Backup, connection diagnostics, routing, customizable appearance, widgets and connection controls. Smart Ping 2.0 separates TCP and proxy results, keeps Wi-Fi and cellular history separate, and adds Connection Score and reliability sorting. The update banner reports download progress, speed, and estimated time remaining. VPN Doctor 2.0 labels probe routes and provides an anonymized report.

- [Release notes and published versions](https://github.com/itwin20-sketch/v2rayNG/releases)
- [Source for version 2.0.3](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.3)
- [Changelog](CHANGELOG.md)
- [Screenshots](docs/screenshots/README.md) · [Repository and OTA maintenance](docs/repository-maintenance.md)

The current stable release is 2.0.3 Smart Ping Performance (ARM64, version code 4000811). OTA is available from 2.0.2. The stable release uses the same APK as the tested Preview. Battery testing is ongoing.

VPN Doctor remains unverified on some configurations. New Smart Lock activation is unavailable. Cross-device backup restoration is not yet fully verified.

[ARM64 Xray sources and build instructions](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v2.0.0/experiments/xray-dependencies)

The roadmap is 1.9.3 Smart Simplicity, 1.9.4 Smart Cleanup & Battery Optimization, and 2.0.0 Stable Edition. VPN Doctor and Smart Lock work is deferred. Quick Profiles, Smart History, standalone Smart DNS, and Delta Update are outside the required roadmap.

The project retains the original authorship notices and [GPL-3.0 license](LICENSE). See the [original documentation](https://github.com/itwin20-sketch/v2rayNG/blob/e0df2645056ba78cc0c71cdf1bec7b1ee6e6eb46/README.md) for upstream technical references. Third-party components may have separate licenses.

Do not post private keys, subscription URLs, server addresses or backup files in public discussions.

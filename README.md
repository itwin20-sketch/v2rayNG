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
- [Релиз 1.9.2.1, примечания и контрольная сумма SHA-256](https://github.com/itwin20-sketch/v2rayNG/releases/tag/relay-v1.9.2.1)
- [Исходники версии 1.9.2.1](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v1.9.2.1)
- [Ветка разработки версии 1.9.2.1](https://github.com/itwin20-sketch/v2rayNG/tree/fix/relay-v1.9.2.1-ota)

Последний проверенный опубликованный релиз: **1.9.2.1**, ARM64, пакет `com.v2ray.ang.glass`, код версии `4000794`.

Ветка `master` содержит актуальный код RELAY на базе стабильной версии 1.9.2.1. Каждый опубликованный APK связан с соответствующим тегом релиза.

[Скриншоты приложения](docs/screenshots/README.md) · [Сопровождение веток, релизов и OTA](docs/repository-maintenance.md)

Smart Ping 2.0 разделяет проверки TCP и прокси, хранит историю Wi-Fi и LTE отдельно и поддерживает сортировку по надёжности с Connection Score. [Методика замеров](docs/smart-ping-audit.md)

Баннер обновлений показывает объём, процент, скорость загрузки и примерное оставшееся время. [Оптимизация и проверка на Samsung](docs/smart-optimization.md)

VPN Doctor 2.0 показывает маршрут проверки, причины сбоя и рекомендации. Диагностический отчёт включает обезличенные данные. [Сценарии диагностики](docs/vpn-doctor-2.md)

Smart Update Fix проверяет дополнительный источник GitHub и сокращает кеш результата «обновлений нет» до шести часов. Для перехода с 1.9.2 и более ранних версий установите подписанный APK поверх текущего приложения.

### Статус и известные ограничения

Проект находится в активной разработке. Smart Lock не прошёл пользовательское тестирование: не следует полагаться на него как на действующую защиту. Проверка переноса резервной копии на другое устройство ещё не завершена. Есть замечания к плотности каталога, контрасту текста и размерам диалогов.

Не публикуйте конфигурации, ключи, адреса серверов, ссылки подписок или резервные копии в открытых обсуждениях.

## План разработки

| Версия | Направление |
| --- | --- |
| 1.9.3 | Smart DNS |
| 1.9.4 | Smart History |
| 1.9.5 | Quick Profiles |
| 1.9.6 | Исправления интерфейса и Smart Lock |
| 2.0 | Стабилизация и аудит безопасности |

План предварительный, без обещанных сроков. Приоритет — стабильность Android-версии.

## Лицензия и авторство

Проект является форком [2dust/v2rayNG](https://github.com/2dust/v2rayNG). Благодарность авторам оригинального клиента и его зависимостей. Сохраняются исходные уведомления об авторских правах и условия [GNU GPL v3](LICENSE); отдельные компоненты могут иметь собственные лицензии.

[Исходная документация v2rayNG, включая инструкции разработки и GeoIP/GeoSite](https://github.com/itwin20-sketch/v2rayNG/blob/e0df2645056ba78cc0c71cdf1bec7b1ee6e6eb46/README.md) сохранена для справки. Указанные там ссылки и GPG-ключ относятся к оригинальному проекту, а не к подписи релизов RELAY.

---

## English

RELAY is an independent, free, non-commercial, open-source Android client derived from [v2rayNG](https://github.com/2dust/v2rayNG) and using [Xray-core](https://github.com/XTLS/Xray-core). It is developed as a personal project focused on usability, connection stability and user-managed configurations. It does not provide VPN servers or sell access to them.

Features include network-specific Wi-Fi and mobile profiles, Smart Connect, Smart Backup, connection diagnostics, routing, customizable appearance, widgets and connection controls. Smart Ping 2.0 separates TCP and proxy results, keeps Wi-Fi and cellular history separate, and adds Connection Score and reliability sorting. The update banner reports download progress, speed, and estimated time remaining. VPN Doctor 2.0 labels probe routes and provides an anonymized report.

- [Release notes and published versions](https://github.com/itwin20-sketch/v2rayNG/releases)
- [Source for version 1.9.2.1](https://github.com/itwin20-sketch/v2rayNG/tree/relay-v1.9.2.1)
- [Screenshots](docs/screenshots/README.md) · [Repository and OTA maintenance](docs/repository-maintenance.md)

The latest verified published release is 1.9.2.1 (ARM64). The default branch tracks RELAY, starting from the stable 1.9.2.1 release. For the upgrade from 1.9.2 or earlier, install the signed APK over the existing app. Use the corresponding tag to inspect the exact source for a published APK. Smart Lock has not passed user testing and should not be relied on for protection. Cross-device backup restoration is not yet fully verified.

The project retains the original authorship notices and [GPL-3.0 license](LICENSE). See the [original documentation](https://github.com/itwin20-sketch/v2rayNG/blob/e0df2645056ba78cc0c71cdf1bec7b1ee6e6eb46/README.md) for upstream technical references. Third-party components may have separate licenses.

Do not post private keys, subscription URLs, server addresses or backup files in public discussions.

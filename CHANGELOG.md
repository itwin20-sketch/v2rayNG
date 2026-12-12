# CHANGELOG

## RELAY 2.0.4 Stable — Smart Efficiency

### Smart Connect
- Главный экран показывает физическую сеть, активный профиль, текущий сервер, состояние туннеля и свежий пинг с указанием метода. Доступность отмечается как подтверждённая после проверки маршрута HTTPS.
- Глобальный режим «Авто / Wi‑Fi / LTE» отделён от вкладок редактирования профилей. Для резервных серверов есть отдельный список с добавлением, удалением, сортировкой и проверкой. Доверенные сети, географические исключения и параметры восстановления собраны в разделе «Дополнительно».
- Режим защиты и состояния Always-on и Lockdown находятся в «Безопасности». Настройки экономии батареи Wi‑Fi и LTE доступны в «Энергосбережении».
- Восстановление Wi‑Fi после LTE учитывает разный порядок сетевых событий Android. Служба сверяет сохранённый режим и параметры защиты перед запуском. Для резервных серверов учитываются порядок, подтверждённые отказы и настроенный предел попыток. Предел по умолчанию — 3, при явном выборе доступны до 9 попыток.
- При однозначном переименовании конфигурации внутри подписки сохраняется GUID, включая CUSTOM при изменении только верхнеуровневого remarks. Это сохраняет назначения Smart Connect и связанные данные профиля.

### Журнал и оптимизация
- Журнал переключений поддерживает выбор даты и периода, фильтры, копирование и экспорт TXT. Срок хранения — до 14 дней в пределах лимита журнала.
- Опрос скорости для уведомления приостанавливается при выключенном экране. Каталог переиспользует неизменившиеся записи и пересчитывает статус устаревания пинга в нужные моменты. Замеры автономности ещё не проводились.

Пользователь подтвердил цикл Wi‑Fi → LTE → Wi‑Fi на Preview 8. Перебор резервов и автоматическое восстановление проверены программно. На физическом устройстве эти сценарии ещё предстоит проверить.

## RELAY 2.0.3 — Smart Ping Performance

### Русский

Массовая проверка получила режимы до 4, 8 и 12 одновременных TCP-проб. Для Proxy, фоновой работы и устройств с малым объёмом RAM действует предел 4. Совместимые TCP-пробы одного входного адреса могут использовать общий замер в рамках серии. Proxy-замеры остаются отдельными. Общий прогресс обновляется реже. В релизе использован протестированный Preview.

### English

Bulk TCP checks offer limits of 4, 8, and 12 concurrent probes. Proxy, background checks, and low-RAM devices retain the limit of four. Compatible TCP probes can share measurements within a batch. Proxy measurements remain separate, and aggregate progress updates are throttled. This release uses the tested Preview APK.

## RELAY 2.0.2 — Smart Category Fix

### Русский

Каталог распознаёт мобильные метки LTE, 3G/4G/5G, Mobile, Cellular и обозначения белых списков. Смешанные метки показывают профиль в обеих категориях. Ручная категория имеет приоритет.

### English

The catalog recognizes LTE, 3G/4G/5G, Mobile, Cellular and whitelist labels. Mixed labels display a profile in both categories. Manual categories take precedence.

## RELAY 2.0.1 — Smart Catalog Fix

### Русский

- Каталог сохраняет видимость профилей после проверки пинга. Устаревший флаг скрытия недоступных игнорируется.
- Автоматическая сортировка различает успешные, устаревшие, непроверенные, неподтверждённые и неудачные замеры. TCP и Proxy сравниваются отдельно.
- Сохранены исправления обновления подписок и согласованной записи каталога. APK совпадает с Preview 3, проверенным на Samsung.

### English

- Ping results no longer hide profiles. The legacy hide-unavailable flag is ignored.
- Automatic sorting distinguishes successful, stale, unchecked, unverified, and failed results. TCP and Proxy latencies are ranked separately.
- Subscription-refresh and catalog synchronization fixes are retained. The APK is identical to the Preview 3 build tested on Samsung.

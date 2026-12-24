<p align="center">
  <a name="nimarkogram"></a><picture><source media="(max-width: 599px), (min-width: 768px) and (max-width: 927px)" srcset="docs/assets/nimarkogram-mobile.png"><img width="100%" alt="NimarkoGram" src="docs/assets/nimarkogram.png"></picture>
</p>

<p align="center">
  <a href="README.md">English</a> · <strong>Русский</strong> · <a href="README.zh-CN.md">简体中文</a>
</p>

<p align="center">
  Открытый неофициальный клиент Telegram для Android с расширенной настройкой, медиавозможностями и поддержкой плагинов.
</p>

<p align="center">
  <strong><a href="https://play.google.com/store/apps/details?id=app.nimarkogram.messenger.play&amp;referrer=utm_source%3Dgithub%26utm_medium%3Dreferral%26utm_campaign%3Dreadme_ru" title="Скачать из Google Play"><img align="absmiddle" width="21" alt="" src="docs/assets/google-play.svg">&nbsp;Google&nbsp;Play</a>&emsp;<a href="https://github.com/Ettacent/NimarkoGram/releases/latest" title="Скачать APK с GitHub"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/github-dark.svg"><img align="absmiddle" width="19" alt="" src="docs/assets/github.svg"></picture>&nbsp;GitHub&nbsp;APK</a></strong><br>
  <strong><a href="https://t.me/NimarkoProject" title="Канал NimarkoProject в Telegram"><img align="absmiddle" width="19" alt="" src="docs/assets/telegram.svg">&nbsp;NimarkoProject</a></strong>
</p>

<p align="center">
  <img alt="NimarkoGram 13.4.6" src="https://img.shields.io/badge/NimarkoGram-13.4.6-ff4fa3">
  <a href="LICENSE"><img alt="Лицензия GPL-2.0" src="https://img.shields.io/badge/license-GPL--2.0-6f42c1"></a>
  <img alt="Android 7.0 и новее" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Telegram 13.4.6" src="https://img.shields.io/badge/Telegram-13.4.6-26A5E4?logo=telegram&logoColor=white">
</p>

<p align="center">
  &nbsp;<a href="#возможности">Возможности</a>&nbsp;·&nbsp;<a href="#сборка-из-исходного-кода">Сборка</a>&nbsp;·&nbsp;<a href="#платформа-плагинов">Плагины</a>&nbsp;
  &nbsp;<a href="CONTRIBUTING.md">Участие</a>&nbsp;·&nbsp;<a href="https://github.com/Ettacent/NimarkoGram/issues">Ошибки</a>&nbsp;
</p>

> [!IMPORTANT]
> NimarkoGram — независимый проект на основе официального исходного кода Telegram для Android. Проект не связан с Telegram Messenger Inc. и не одобрен этой компанией.

## О проекте

NimarkoGram расширяет возможности [Telegram для Android](https://github.com/DrKLO/Telegram), сохраняя привычную логику официального клиента. Основные направления проекта — гибкая настройка интерфейса, улучшенная работа камеры и медиа, инструменты приватности и сети, а также полноценная платформа расширений.

## Возможности

- Гибкая настройка внешнего вида, цвета Monet, наборы иконок, вкладки, заголовки чатов и профили.
- Улучшенные сценарии CameraX, видеосообщений, медиа, историй и буфера обмена.
- Дополнительные инструменты приватности, биометрии, перевода, фильтрации и управления чатами.
- Встроенные сетевые инструменты и параметры транспорта звонков с настраиваемыми адресами сервисов.
- Поддержка Python- и DEX-плагинов, перехватов, зависимостей, безопасного жизненного цикла и API совместимости.
- Единый standalone APK для ARM64 и ARMv7.

## Сборка из исходного кода

### Требования

| Компонент | Версия |
| --- | --- |
| JDK | 17 |
| Android SDK / Build Tools | 36 / 36.0.0 |
| Android NDK | 27.2.12479018 |
| CMake | 3.22.1 |
| Python | 3.11 для среды сборки Chaquopy |

Клонируйте репозиторий вместе с нативными подмодулями:

```bash
git clone --recursive https://github.com/Ettacent/NimarkoGram.git
cd NimarkoGram
```

Создайте локальную конфигурацию:

```bash
cp private.properties.example private.properties
```

Укажите собственные `TELEGRAM_API_ID` и `TELEGRAM_API_HASH`, полученные на [my.telegram.org](https://my.telegram.org). Не публикуйте `private.properties`, ключи подписи и конфигурационные файлы сервисов.

Соберите standalone APK для двух ARM-архитектур:

```bash
./gradlew :TMessagesProj_AppStandalone:assembleAfatStandalone
```

Готовый APK будет находиться по адресу:

```text
TMessagesProj_AppStandalone/build/outputs/apk/afat/standalone/app.apk
```

Для ускоренной локальной сборки только под ARM64 добавьте `-PngArm64Only`. Дополнительные сведения и решения типичных проблем находятся в [полной инструкции по сборке](docs/BUILDING.md).

## Платформа плагинов

Реализация плагинов расположена в `TMessagesProj/src/main/java/app/nimarkogram/messenger/plugins` и `TMessagesProj/src/main/python`. В неё входят среда Python, мост перехватов, управление пакетами, UI-модели плагинов, загрузка DEX и координация жизненного цикла.

Пакеты совместимости и псевдонимы Python позволяют запускать существующие сторонние плагины в NimarkoGram.

## Telegram API

Каждая независимая сборка должна использовать собственные учётные данные Telegram API. Ознакомьтесь с инструкцией по [получению API ID](https://core.telegram.org/api/obtaining_api_id), документацией [Telegram API](https://core.telegram.org/api) и [MTProto](https://core.telegram.org/mtproto).

## Структура проекта

| Путь | Назначение |
| --- | --- |
| `TMessagesProj` | Ядро Telegram, функции NimarkoGram и ресурсы Android |
| `TMessagesProj/src/main/python` | Python API и среда выполнения плагинов |
| `TMessagesProj_AppStandalone` | Standalone-приложение NimarkoGram |
| `TMessagesProj/jni` | Нативный код и сторонние нативные библиотеки |
| `third_party/pine` | Зафиксированный исходный код движка перехватов Pine |
| `patches/pine-nimarkogram.patch` | Воспроизводимые изменения Pine для NimarkoGram |

## Участие и безопасность

Сообщения об ошибках и целевые pull request принимаются на русском, английском и китайском языках. Перед отправкой изменений прочитайте [CONTRIBUTING.md](CONTRIBUTING.md). Уязвимости следует передавать по инструкции из [SECURITY.md](SECURITY.md) через приватный security advisory, а не через публичный issue.

## Благодарности

- [Telegram для Android](https://github.com/DrKLO/Telegram) — исходный клиент.
- [Pine](https://github.com/canyie/pine) — движок, используемый средой перехватов.
- Авторы открытых библиотек, чьи лицензии и уведомления сохранены в репозитории.

## Лицензия

NimarkoGram распространяется по лицензии [GNU General Public License v2.0](LICENSE). Telegram и встроенные сторонние компоненты сохраняют собственные авторские права и условия лицензий.

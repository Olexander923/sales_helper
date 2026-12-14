# Sales Helper — desktop

Electron + Vite + React. Main window: **sales helper** / раздел **Звонок** / кнопка **Разговор**.

Версия читается из `package.json`. Установленная сборка **сама проверяет обновления** на сервере (`/desktop-updates`).

## Dev

```bash
cd desktop
npm install
SALES_HELPER_WS_URL=ws://localhost:8100/ws/call npm start
```

## Скачать / установить (Windows)

Актуальный установщик:

**http://176.108.247.210:8100/desktop-updates/**

1. Скачать `Sales Helper-Setup-….exe`
2. Установить
3. Нужны **ffmpeg** в PATH и сеть до бэкенда

После первой установки новые версии подтягиваются сами: при запуске приложение смотрит `latest.yml`, скачивает апдейт и предлагает перезапуск (Настройки → «Перезапустить и установить»).

Ручная проверка: **Настройки → Проверить обновление**.

## Сборка и публикация обновления (на ВМ)

```bash
# из корня репозитория
./scripts/publish-desktop.sh
```

Скрипт:
1. Собирает NSIS + zip (`desktop/release/`)
2. Кладёт файлы в `desktop-updates/` и в контейнер `/data/desktop-updates/`
3. Клиенты с автообновлением подхватят новую версию при следующем запуске

Перед публикацией поднимите `version` в `desktop/package.json` (semver).

## Переменные

| Переменная | Назначение |
|------------|------------|
| `SALES_HELPER_WS_URL` | WebSocket бэкенда |
| `SALES_HELPER_UPDATE_URL` | Каталог обновлений (по умолчанию `http://<host>:8100/desktop-updates`) |
| `SALES_HELPER_FFMPEG` | Путь к ffmpeg |

Захват mic + WASAPI loopback — только Windows + `ffmpeg` в PATH.

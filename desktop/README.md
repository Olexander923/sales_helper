# Sales Helper — desktop

Electron + Vite + React. Main window: **sales helper** / раздел **Звонок** / кнопка **Разговор**.

## Dev

```bash
cd desktop
npm install
SALES_HELPER_WS_URL=ws://localhost:8100/ws/call npm start
```

Откроется окно приложения (Vite на `127.0.0.1:5173` + Electron).

## Сборка для Windows-ПК

На ВМ/Linux (без Wine) собирается **zip** — его копируешь на ПК, распаковываешь и запускаешь `Sales Helper.exe`:

```bash
cd desktop
npm install
npm run dist
# → desktop/release/Sales Helper-0.1.0-win-x64.zip
```

На Windows-ПК:

1. Распаковать zip
2. Запустить `Sales Helper.exe`
3. Для живого STT/подсказок задать переменную окружения  
   `SALES_HELPER_WS_URL=ws://<ip-вм>:8100/ws/call`  
   (порт `8100` должен быть доступен с ПК)

Без бэкенда интерфейс открывается (баннер «нет связи») — удобно проверить вёрстку.

Захват mic + WASAPI loopback — только Windows + `ffmpeg` в PATH.

NSIS-установщик (нужен Wine на Linux или сборка на Windows):

```bash
npm run dist:nsis
# → Sales Helper-Setup-….exe
```

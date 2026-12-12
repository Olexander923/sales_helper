# sales_helper

Live-помощник менеджера по продажам: во время звонка в Zoiper слушает разговор, распознаёт речь (**Vosk**, офлайн) и показывает 1–3 короткие подсказки в оверлее поверх экрана.

## Структура

| Папка | Что внутри |
|-------|-----------|
| `backend/` | Spring Boot 3.3 / Java 17: WebSocket сессии звонка, tip engine, LLM-клиент, Vosk STT, плейбук |
| `desktop/` | Electron-приложение для Windows (главное окно + позже оверлей) |
| `admin/` | Веб-админка: плейбук, правила, журнал звонков |
| `docs/` | План MVP |

## «Обучение» помощника

Та же схема, что в equipment_order_tool (`user-assistant` / `support-ai`): никакого fine-tune, поведение задаётся файлами.

- `backend/src/main/resources/sales-coach/AGENTS.md` — роль, правила, формат ответа.
- `backend/src/main/resources/sales-coach/skills/*/SKILL.md` — сценарии, подклеиваются к system prompt.
- `backend/src/main/resources/sales-coach/knowledge/playbook.json` — возражения и шаги скрипта (keyword-поиск; позже — векторный).

В живом звонке нет agent loop с tools. Один запрос к модели на реплику клиента, таймаут 4 с, `max_tokens` 300. Если ключа нет или модель не ответила — подсказки берутся прямо из плейбука.

## STT

Распознавание — **Vosk** (`vosk-model-small-ru-0.22`), бесплатно, локально в контейнере. Ключи Yandex / облачный STT не нужны. Качество ниже коммерческого SpeechKit, для MVP достаточно.

Модель (~45 МБ zip) — `./scripts/fetch-vosk-model.sh` (зеркало GitHub; alphacephei.com с части RU-сетей недоступен).

## Запуск

```bash
cp .env.example .env   # Cloud.ru для подсказок (опционально)
./scripts/fetch-vosk-model.sh
# в .env задайте SALES_ADMIN_TOKEN
docker compose up -d --build
curl localhost:8100/actuator/health
curl localhost:8100/api/stt/status
curl -X POST localhost:8100/api/stt/smoke
```

### Админка

После `docker compose up`: **http://IP/admin/** (порт 80).
Пока `SALES_ADMIN_TOKEN` пустой — вход без пароля. Прямой `:8100` с некоторых сетей зависает.

- **Плейбук** — возражения/шаги, сохранение сразу перезагружает knowledge base
- **Конкуренты** / **Наши проекты** — факты (`market-facts.json`), отдельно от плейбука
- **Правила** — редактирование `AGENTS.md`
- **Звонки** — транскрипт и tips после закрытия WebSocket-сессии

Проверка подсказок без аудио:

```bash
curl -X POST localhost:8100/api/coach/tips -H 'Content-Type: application/json' \
  -d '[{"speaker":"CLIENT","text":"Это дороговато","isFinal":true}]'
```

WebSocket звонка: `ws://<host>:8100/ws/call`

```text
text in:  {"type":"segment","speaker":"client|manager","text":"...","final":true}
binary:   [0x01|0x02] + PCM s16le mono 16 kHz   (0x01=менеджер/mic, 0x02=клиент/loopback)
out:      {"type":"transcript","speaker","text","final","sttLatencyMs"}
          {"type":"tips","tips":[...],"source","latencyMs"}
```

### Desktop (Windows)

Главное окно: **sales helper**, раздел **Звонок**, кнопка **Разговор** (микрофон + loopback).

Разработка:

```bash
cd desktop && npm install
SALES_HELPER_WS_URL=ws://<vm-ip>:8100/ws/call npm start
```

Сборка для локального Windows-ПК (zip, без установки):

```bash
cd desktop && npm install && npm run dist
# → desktop/release/Sales Helper-0.1.0-win-x64.zip
```

Распакуйте на ПК и запустите `Sales Helper.exe`. Для STT/подсказок задайте `SALES_HELPER_WS_URL=ws://<vm-ip>:8100/ws/call`. Для проверки только UI бэкенд не обязателен. NSIS: `npm run dist:nsis` (на Windows или Linux с Wine).

Кнопка «Разговор»: микрофон → канал менеджера, WASAPI loopback (ffmpeg в PATH) → канал клиента. Подробнее: [`desktop/README.md`](desktop/README.md).

## Тесты

```bash
cd backend
docker run --rm -v "$PWD":/app -v sales-helper-maven-cache:/root/.m2 -w /app maven:3.9-eclipse-temurin-17 mvn -q -B test
```

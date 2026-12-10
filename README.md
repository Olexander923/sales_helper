# sales_helper

Live-помощник менеджера по продажам: во время звонка в Zoiper слушает разговор, распознаёт речь (Yandex SpeechKit) и показывает 1–3 короткие подсказки в оверлее поверх экрана.

## Структура

| Папка | Что внутри |
|-------|-----------|
| `backend/` | Spring Boot 3.3 / Java 17: WebSocket сессии звонка, tip engine, LLM-клиент, плейбук |
| `desktop/` | Electron-оверлей для Windows (рядом с Zoiper) |
| `docs/` | План MVP |

Веб-админка (неделя 4) появится в `admin/`.

## «Обучение» помощника

Та же схема, что в equipment_order_tool (`user-assistant` / `support-ai`): никакого fine-tune, поведение задаётся файлами.

- `backend/src/main/resources/sales-coach/AGENTS.md` — роль, правила, формат ответа.
- `backend/src/main/resources/sales-coach/skills/*/SKILL.md` — сценарии, подклеиваются к system prompt.
- `backend/src/main/resources/sales-coach/knowledge/playbook.json` — возражения и шаги скрипта (keyword-поиск; позже — векторный).

Отличие от AUMI: в живом звонке нет agent loop с tools. Один запрос к модели на реплику клиента, таймаут 4 с, `max_tokens` 300. Если ключа нет или модель не ответила — подсказки берутся прямо из плейбука.

## Запуск

```bash
cp .env.example .env   # ключ Cloud.ru / DashScope — по желанию
docker compose up -d --build
curl localhost:8100/actuator/health
```

Проверка подсказок без аудио:

```bash
curl -X POST localhost:8100/api/coach/tips -H 'Content-Type: application/json' \
  -d '[{"speaker":"CLIENT","text":"Это дороговато","isFinal":true}]'
```

WebSocket звонка: `ws://<host>:8100/ws/call`

```text
in:  {"type":"segment","speaker":"client|manager","text":"...","final":true}
out: {"type":"tips","tips":[{"type","text","sourceId"}],"source":"llm|knowledge|none","latencyMs":123}
```

Оверлей (на Windows-ПК):

```bash
cd desktop && npm install
SALES_HELPER_WS_URL=ws://<vm-ip>:8100/ws/call npm start
```

## Тесты

```bash
cd backend
docker run --rm -v "$PWD":/app -v equipment-order-tool-maven-cache:/root/.m2 -w /app maven:3.9-eclipse-temurin-17 mvn -q -B test
```

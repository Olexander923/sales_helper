# Sales Helper — план MVP (4–6 недель)

## Решения

- Приложение с нуля, из equipment_order_tool переносим только LLM-паттерны: OpenAI-compatible клиент, правила в `AGENTS.md` + skills, база знаний в JSON.
- STT: Vosk offline (`vosk-model-small-ru-0.22`), бесплатно, без облачных ключей.
- LLM: Qwen / GigaChat через Cloud.ru Foundation Models (данные звонков остаются в РФ). DashScope — только для экспериментов без персональных данных.
- Диаризация по каналам: микрофон = менеджер, loopback Phoner Lite/Zoiper = клиент. Два потока STT, ML-диаризация не нужна.
- В живом звонке нет tool-loop: один вызов модели на реплику, бюджет ≤ 4 с; при сбое подсказка из плейбука.

## Неделя 1 — аудио и STT

- [x] Каркас: backend (WebSocket `/ws/call`, tip engine), Electron-оверлей
- [x] Electron: захват микрофона (AudioWorklet) + WASAPI loopback через ffmpeg (`loopback`), PCM 16 kHz mono, бинарные фреймы на бэкенд
- [x] Backend: Vosk streaming STT, два канала, partial/final → tip engine
- [x] Замер: `sttLatencyMs` в transcript + `POST /api/stt/smoke` (`phraseEndToTextMs`)
- [ ] Проверка на Windows-ПК с Phoner Lite + ffmpeg в PATH

## Неделя 2 — подсказки

- [x] Скрипты из загруженных звонков → live playbook (админка + ручное дозаполнение)
- [x] RAG retrieval: keyword + локальный char 3-gram cosine (слот под pgvector/эмбеддинги позже)
- [x] Tip engine на Cloud.ru LLM (live tips)
- [x] Дедупликация + антиспам (`tip-cooldown-ms`, filler-фильтр)

## Неделя 3 — оверлей и CRM

- [ ] Оверлей: 1–3 подсказки, показ partial-транскрипта, горячая клавиша скрыть/показать
- [ ] Контекст из Salesap API (карточка клиента, этап сделки) в начале звонка
- [ ] Логирование звонков: транскрипт + показанные подсказки

## Неделя 4 — админка и пилот

- [x] Веб-админка (`admin/`): редактирование плейбука и правил, просмотр звонков
- [x] Авторизация админки (Bearer `SALES_ADMIN_TOKEN`); менеджеры десктопа — отдельно
- [ ] Пилот: 2–3 менеджера

## Недели 5–6 — стабилизация

- [ ] Латентность end-to-end < 3 с, устойчивость аудио
- [ ] Post-call: саммари и заметка в Salesap — только после стабильного live

## Нужно от заказчика

- Доступ к Salesap API
- Тестовый Zoiper-аккаунт
- Скрипты продаж и список возражений с ответами
- Ключ Cloud.ru Foundation Models (для подсказок LLM; STT бесплатный локальный)
- Windows-ПК для теста оверлея

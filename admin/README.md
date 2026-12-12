# Sales Helper — веб-админка

Редактирование плейбука и правил (`AGENTS.md`), просмотр журнала звонков.

## Dev

```bash
# бэкенд на :8100 с SALES_ADMIN_TOKEN
cd admin && npm install && npm run dev
# http://127.0.0.1:5174
```

## Production

Админка собирается в jar бэкенда и отдаётся с того же порта:

**http://host:8100/admin/**

```bash
cd .. && docker compose up -d --build
```

# WOOMI ID на сайте

Рабочие файлы находятся в public и api/id.js. Node 24 обслуживает локальный стенд на loopback. На Vercel корнем проекта служит содержимое web, выходной каталог public.

```sh
cd web
PUBLIC_ORIGIN=http://127.0.0.1:3000 node serve.mjs
npm test
python smoke.py
```

Тест браузера требует Python Playwright и Chrome либо Chromium. Локальный HTTP подходит для открытых страниц. Для входа используй HTTPS и точный PUBLIC_ORIGIN. Обработчик проверяет Origin. Секретные ключи в него не передаются. Для миграций и собственной установки см. [руководство](../docs/SETUP.md).

В этом релизе обработчик checkout и регистрация старого бота перенесены в legacy. Старые сценарии продаж недоступны через HTTP. inventory.sql и test.sql оставлены для совместимости со старым хранилищем и не входят в установку WOOMI ID.

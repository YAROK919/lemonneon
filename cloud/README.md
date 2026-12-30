# Lumen Cloud (Cloudflare Workers + D1)

Бесплатный серверлесс-бэкенд для **Lumen Launcher**: аккаунты и роли (`user` / `helper` / `owner`), тикеты поддержки с текстовыми логами (до 200 КБ), прокси ИИ-помощника с суточными лимитами и **Lumen Share** (обмен сборками по коду `LMN-XXXX`).

## Безопасность
- Секреты (`AI_API_KEY`, `AI_BASE_URL`, `AI_MODEL`, `OWNER_BOOTSTRAP_SECRET`) хранятся только в Cloudflare Secrets (`wrangler secret put`) или в локальном `.dev.vars` (исключён из Git).
- Пароли хешируются через Web Crypto API (**PBKDF2-SHA256**, 100 000 итераций, уникальная соль 16 байт).
- Токены сессий хранятся в D1 только в виде SHA-256 хеша (`token_hash`).
- Все SQL-запросы строго параметризованы (`prepare().bind(...)`).
- Загруженные логи и фрагменты крашей очищаются от управляющих символов и возможных токенов.

## Деплой за 5 минут

### 1. Установить зависимости и войти в Cloudflare
```powershell
cd C:\Fable\cloud
npm install
npx wrangler login
```

### 2. Создать базу D1 и прописать `database_id`
```powershell
npx wrangler d1 create lumen-cloud-db
```
Скопируйте `database_id` из вывода команды и замените плейсхолдер `00000000-0000-0000-0000-000000000000` в `cloud/wrangler.toml`.

### 3. Применить схему D1
```powershell
npx wrangler d1 execute lumen-cloud-db --remote --file=./schema.sql
```

### 4. Задать секреты (Cloudflare Secrets)
```powershell
npx wrangler secret put OWNER_BOOTSTRAP_SECRET
npx wrangler secret put AI_API_KEY
npx wrangler secret put AI_BASE_URL
npx wrangler secret put AI_MODEL
```
Пример значений для OpenAI-совместимого провайдера:
- `AI_BASE_URL`: `https://api.openai.com/v1` (или ваш совместимый endpoint)
- `AI_MODEL`: `gpt-4o-mini` (или любая совместимая модель)
- `OWNER_BOOTSTRAP_SECRET`: длинная случайная строка (32+ символа)

### 5. Задеплоить Worker
```powershell
npx wrangler deploy
```

### 6. Один раз получить роль `owner`
1. Зарегистрируйте свой аккаунт: `POST https://<worker>.workers.dev/api/auth/register` (`{ "username": "...", "password": "..." }`).
2. Вызовите `POST https://<worker>.workers.dev/api/auth/claim-owner` с заголовком `Authorization: Bearer <token>` и телом `{ "secret": "<OWNER_BOOTSTRAP_SECRET>" }`.
3. Повторно получить роль `owner` невозможно (`409 owner_already_claimed`). После этого вы можете назначать хелперов через `POST /api/admin/roles`.

## Локальная разработка и проверки
```powershell
cd C:\Fable\cloud
Copy-Item .dev.vars.example .dev.vars
npm run db:local
npm run dev
```

Проверки:
```powershell
npm run typecheck
npm run dry-run
npm test
```

## Основные эндпоинты
- `GET /api/health`
- `POST /api/auth/register` · `POST /api/auth/login` · `POST /api/auth/logout` · `GET /api/auth/me` · `POST /api/auth/claim-owner`
- `POST /api/tickets` · `GET /api/tickets/my` · `GET /api/tickets/:id` · `POST /api/tickets/:id/messages` · `POST /api/tickets/:id/close` · `POST /api/tickets/:id/reopen`
- `GET /api/staff/tickets?status=` · `POST /api/staff/tickets/:id/claim`
- `GET /api/admin/users?q=` · `POST /api/admin/roles`
- `POST /api/ai/chat`
- `POST /api/packs/share` · `GET /api/packs/:code`

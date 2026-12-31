# ExpenseTracker API

Spring Boot 3.5 (Java 17) REST API for personal expense tracking: server-side sessions in HttpOnly cookies (2-hour session ID, 30-day rotating refresh ID), Google login,
per-user expenses, a dashboard summary, CSV export and an optional OpenAI budgeting chat. MySQL (Amazon RDS) in
production, deployed to AWS Elastic Beanstalk by `.github/workflows/deploy.yml` on push to `main`.

All endpoints live under the **`/api`** prefix (the frontend's `VITE_API_URL` already ends in `/api`).
Interactive docs: `/swagger-ui/index.html`. Health check: `GET /actuator/health` (and `GET /`).

What the product does and how the whole system fits together: [docs/SYSTEM_DESIGN.md](docs/SYSTEM_DESIGN.md).

## Errors

Every error has the same JSON body (no stack traces, no internals):

```json
{ "timestamp": "2026-12-03T17:00:00Z", "status": 400, "error": "Bad Request",
  "message": "Validation failed", "fieldErrors": { "email": "Invalid email format" } }
```

`message` is the human-readable text to show users; `fieldErrors` is `{}` unless it is a validation error.
Status codes: 400 validation, 401 bad/missing token or credentials, 404 not found (including other users' data),
409 email already registered, 429 rate-limited or account temporarily locked.

## Auth endpoints

Public unless noted. Protected endpoints need `Authorization: Bearer <accessToken>`.

| Method | Path | Body | Success response |
|---|---|---|---|
| POST | `/auth/signup` | `{name, email, password}` | `{token, accessToken, refreshToken}` |
| POST | `/auth/login` | `{email, password}` | `{token, accessToken, refreshToken}` |
| POST | `/auth/refresh` | `{refreshToken}` | `{token, accessToken, refreshToken}` (same refresh token echoed back) |
| POST | `/auth/logout` | `{refreshToken?, allDevices?}` | `{message}`. Revokes that refresh token; `allDevices:true` plus a bearer token revokes every session |
| GET | `/auth/me` (protected) | | `{id, name, email, avatarUrl, oauthUser, createdAt, monthlyTakeHome}` (`monthlyTakeHome` is a number or `null`) |
| PUT | `/auth/update` (protected) | `{name?, password?, currentPassword?, monthlyTakeHome?}` | `{message}`. Changing `password` requires `currentPassword`. `monthlyTakeHome`: 0 to 10,000,000 with at most 2 decimals; `0` or `null` clears it; omit to leave unchanged; needs no `currentPassword` |
| POST | `/auth/change-password` (protected) | `{currentPassword, newPassword}` | `{message}`. Signs out all other sessions |
| POST | `/auth/forgot-password` | `{email}` | always `{message}` (never reveals whether the email exists) |
| POST | `/auth/reset-password` | `{token, newPassword}` | `{message}`. Token is single-use and expires (default 30 min) |
| DELETE | `/auth/delete` (protected) | | `"User deleted"`. Also deletes the user's expenses |
| GET | `/oauth2/authorization/google` | | Redirects to Google, then to `FRONTEND_URL + /oauth2/success#token=...&accessToken=...&refreshToken=...` (or `/login?error=oauth` on failure) |

Passwords: 8-72 characters with at least one digit and one uppercase letter, stored as BCrypt hashes.
Emails are trimmed and lowercased; they are unique. Access tokens last 2 hours, refresh tokens 7 days; refresh
tokens are stored hashed server-side so they can be revoked. A refresh token cannot be used as an access token.

Brute-force protection: 5 consecutive failed logins lock the account for 15 minutes (429), and login/signup/
forgot/reset/refresh/chat are rate limited (429 with `Retry-After`).

## Expense endpoints (all protected, always scoped to the signed-in user)

An expense is `{id, title, amount, category, date}` with `date` as `yyyy-MM-dd`. `category` must be one of the
supported categories (case-insensitive input is normalised, e.g. `food` becomes `Food`).

| Method | Path | Notes |
|---|---|---|
| GET | `/expenses/myexpense?startDate&endDate&sort&search&category&page&size` | `sort` = `asc`/`desc` by date (default `desc`) or `amount_desc`/`amount_asc`; `search` matches title or category; `category` is one exact category. **No `page`/`size`: plain JSON array.** With either: `{content, page, size, totalElements, totalPages, first, last}` (default size 20, max 100, page starts at 0) |
| POST | `/expenses/create` | body `{title, amount, category, date}`, returns 201 + expense |
| POST | `/expenses/import` | `{expenses: [...]}` (max 1000), e.g. bank-statement rows. Skips rows already recorded; returns `{added, skipped}` |
| POST | `/receipts/scan` | multipart `image` (JPEG/PNG/WebP, max 6 MB) and optional `timezone`. Returns `{expense, needsReview}`; saves nothing and never stores the image. Needs `OPENAI_API_KEY` and a model that accepts images |
| GET / PUT | `/budgets` | monthly limits `[{category, amount}]`; PUT one `{category, amount}`, 0 removes it |
| GET | `/bank` | `{enabled, connections: [{id, name, needsLogin, lastSyncedAt, balancesAt}]}` |
| POST | `/bank/link-token?connectionId` | `{linkToken}` for Plaid Link; `connectionId` repairs an existing connection |
| POST | `/bank/connect` | `{publicToken, institutionId, institutionName}` |
| POST | `/bank/sync?force` | Adds settled purchases. Returns `{added, removed, preparing, connections}` |
| DELETE | `/bank/{id}` | Ends the access at Plaid; imported expenses stay |
| GET | `/expenses/{id}` | 404 if it is not yours |
| PUT | `/expenses/{id}` | same body as create |
| DELETE | `/expenses/{id}` | returns the text `Expense deleted` |
| GET | `/expenses/myexpense/totals?startDate&endDate&search&category` | `{count, netSpent, income}` for every row the filters match: refunds come off `netSpent`, income is counted apart |
| GET | `/expenses/summary-by-category?startDate&endDate` | `[{category, total}]`, largest first |
| GET | `/expenses/dashboard?startDate&endDate` | see below; defaults to the current month |
| GET | `/expenses/export?startDate&endDate&sort&search` | `text/csv` download (`expenses.csv`), formula-injection safe |

`/expenses/dashboard` response:

```json
{ "startDate": "2025-02-01", "endDate": "2025-03-31", "totalSpent": 200.0, "expenseCount": 3, "averagePerExpense": 66.67,
  "byCategory": [{ "category": "Rent", "total": 120.0, "percentage": 60.0 }],
  "monthly": [{ "month": "2025-02", "total": 80.0 }, { "month": "2025-03", "total": 120.0 }],
  "previousPeriod": { "startDate": "2024-12-04", "endDate": "2025-01-31", "totalSpent": 100.0,
                      "changeAmount": 100.0, "changePercent": 100.0 } }
```

`previousPeriod` is the equally long period right before the range; `changePercent` is `null` when it had no
spending. Months without spending appear with `total: 0`. Ranges are limited to ~10 years.

## Chat (AI expense agent)

`POST /chat` (protected) is a **tool-calling agent**: the model receives the question plus a menu of tools,
decides which to call, sees the results and repeats until it can answer (bounded by `AGENT_MAX_STEPS`).

Request (`history` is optional, at most 20 `user`/`assistant` turns, oldest first):

```json
{ "message": "I spent 12.50 at Chipotle", "history": [{ "role": "user", "content": "hi" }] }
```

Send `timezone` (IANA, e.g. `America/Chicago`) so "today" means the user's day. In the response, `pendingExpenses`
holds every drafted expense (`pendingExpense` is the last one, for older clients) and `citedExpenseIds` lists the
expenses behind the answer (empty above 100):

```json
{ "response": "Chipotle, $12.50, Dining Out, Dec 20. Check it and save it.",
  "pendingExpenses": [{ "title": "Chipotle", "amount": 12.5, "category": "Dining Out", "date": "2026-12-20" }],
  "citedExpenseIds": [],
  "pendingExpense": { "title": "Chipotle", "amount": 12.5, "category": "Dining Out", "date": "2026-12-20" } }
```

| Tool | Purpose | Writes? |
|---|---|---|
| `get_expenses` | List expenses by date range / category, newest first | No |
| `get_spending_summary` | Total and per-category breakdown (aggregated in SQL) | No |
| `draft_expense` | Validate a new expense with the same rules as `/expenses/create` | **No** |

**Human in the loop:** the agent has no write access. A drafted expense is returned in `pendingExpenses`;
the frontend shows save / discard and only saving calls `POST /expenses/create`.

**Design**

```
ChatAIController ──▶ ExpenseAgentService (bounded loop)
                         │            │
                         ▼            ▼
              ChatCompletionClient   ToolRegistry ──▶ AgentTool beans ──▶ ExpenseService ──▶ DB
              (OpenAI adapter)
```

- `agent/llm`: provider port (`ChatCompletionClient`) + OpenAI adapter; failures are classified into
  `LlmException` reasons (quota, rate limit, auth, rejected, unavailable) and mapped to safe user messages.
- `agent/tools`: one class per tool behind the `AgentTool` interface; adding a tool is one new bean.
  The registry never throws: bad arguments become `{"error": ...}` so the model can self-correct.
- Tools run as the signed-in user only; history is validated and sanitized so clients can't inject system or tool messages.

## Environment variables

Required in production:

| Variable | Purpose |
|---|---|
| `DB_USERNAME`, `DB_PASSWORD` | MySQL credentials |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI` | Google OAuth2 (`https://<api-host>/login/oauth2/code/google`) |
| `CORS_ALLOWED_ORIGINS` | Comma-separated exact origins of your deployed frontend(s). Defaults: `http://localhost:3000`, `http://localhost:5173` (and 127.0.0.1 variants) plus the original S3 site |
| `FRONTEND_URL` | Frontend base URL used for Google redirect and password-reset links (default `http://localhost:5173`) |

Optional:

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | the existing RDS URL | JDBC URL |
| `OPENAI_API_KEY` | empty | Enables `/chat` (without it chat says it is not configured) |
| `OPENAI_MODEL` | `gpt-4o-mini` | Model used by the chat agent (must support tool calling, and images for receipt scanning) |
| `OPENAI_BASE_URL` | `https://api.openai.com/v1` | Any OpenAI-compatible endpoint |
| `PLAID_CLIENT_ID`, `PLAID_SECRET`, `BANK_TOKEN_KEY` | empty | Turn on bank import. `BANK_TOKEN_KEY` is any 32+ random characters and encrypts bank tokens. To swap it, see DEPLOY.md |
| `MESSAGE_KEY` | empty | Any 32+ random characters. Encrypts chat messages before they're saved; messages can't be sent until it's set. To swap it, see DEPLOY.md |
| `MESSAGE_KEY_OLD`, `BANK_TOKEN_KEY_OLD` | empty | Older keys, comma separated. They can read but never write |
| `REENCRYPT_OLD_ROWS` | `false` | `true` re-encrypts older rows with the current keys at the next start |
| `PLAID_BASE_URL` | `https://sandbox.plaid.com` | `https://production.plaid.com` for real banks |
| `AGENT_MAX_STEPS` | `6` | Max model round-trips per chat message; caps latency and API spend |
| `OAUTH2_SUCCESS_PATH` / `OAUTH2_FAILURE_PATH` / `RESET_PASSWORD_PATH` | `/oauth2/success` / `/login?error=oauth` / `/reset-password` | Frontend routes |
| `AUTH_SESSION_MINUTES` / `AUTH_REFRESH_DAYS` | `120` / `30` | How long a session ID and a refresh ID last |
| `MAX_FAILED_LOGINS` / `LOCKOUT_MINUTES` / `RESET_TOKEN_MINUTES` | `5` / `15` / `30` | Auth hardening |
| `RATE_LIMIT_AUTH_PER_MINUTE` / `RATE_LIMIT_RESET_PER_MINUTE` / `RATE_LIMIT_CHAT_PER_MINUTE` | `10` / `5` / `20` | Login and reset count per client IP, chat counts per user |
| `TRUSTED_PUBLIC_PROXIES` | `0` | How many public proxies (such as a CDN) add themselves to `X-Forwarded-For` in front of the host. Too low means clients share a limit; too high would let them spoof their address |
| `APP_MAIL_PROVIDER` | `log` | `log` only logs that a mail would be sent; `brevo` and `smtp` send for real |
| `BREVO_API_KEY` | | Needed when `APP_MAIL_PROVIDER=brevo` |
| `APP_MAIL_LOG_BODY` | `false` | Local dev only: also log the email body (contains the reset link) |
| `APP_MAIL_FROM` | | The address emails come from (a verified sender in Brevo) |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD` | | SMTP settings when `APP_MAIL_PROVIDER=smtp` |
| `RESET_EMAILS_PER_HOUR` | `3` | Reset emails one account can be sent in an hour |
| `APP_ALERTS_EMAILS_ENABLED` | `false` | Email people before a subscription renews |
| `SWAGGER_ENABLED` | `true` | Set `false` to hide Swagger in production |

New tables (`refresh_tokens`, `password_reset_tokens`, `budgets`, `bank_connections`) and user columns are created automatically by
`spring.jpa.hibernate.ddl-auto=update`.

## Running locally

```bash
export DB_USERNAME=... DB_PASSWORD=... GOOGLE_CLIENT_ID=... GOOGLE_CLIENT_SECRET=... GOOGLE_REDIRECT_URI=http://localhost:5000/login/oauth2/code/google
export APP_MAIL_LOG_BODY=true   # prints reset links in the console
./mvnw spring-boot:run
```

## Tests

```bash
./mvnw test
```

Integration tests run the real security filter chain against in-memory H2 (no MySQL needed): signup/login,
lockout, refresh and logout, password change/reset, cross-user access, validation, pagination, dashboard, CSV,
CORS and rate limiting.

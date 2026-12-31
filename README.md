# ExpenseTracker API

Spring Boot 4.2 (Java 17) REST API behind Ledgerly: expenses, budgets, bank import, net worth, goals, a deals community,
friends and messages, and an optional AI budgeting chat. People sign in with an email and password or with Google, and
stay signed in through server-side sessions in HttpOnly cookies.

It runs on Render from the `deploy/render` branch, with a MySQL-compatible database (see [DEPLOY.md](DEPLOY.md)). The
schema is managed by Flyway.

All endpoints live under the **`/api`** prefix (the frontend's `VITE_API_URL` already ends in `/api`).
Interactive docs: `/swagger-ui/index.html`. Health check: `GET /actuator/health` (and `GET /`).

What the product does and how the whole system fits together: [docs/SYSTEM_DESIGN.md](docs/SYSTEM_DESIGN.md).

## Eval score

**The AI chat got 29 of 30 right** on `gpt-6-luna` (December 30, 2026), up from 16 of 30 on `gpt-4o-mini` earlier that day.

| Check | gpt-4o-mini | gpt-6-luna |
|---|---|---|
| Whole answer right | 16 of 30 | **29 of 30** |
| Chose the right tool | 30 of 30 | 29 of 30 |
| Right dates | 14 of 28 | 28 of 28 |
| Right category | 28 of 28 | 28 of 28 |
| Right number | 15 of 28 | 28 of 28 |

- **What it checks:** 30 questions about made-up expenses with known totals, such as "How much did gas cost me in October?"
  or "Add 52.75 for gas at Quick Fuel yesterday". An answer counts only when the tool, dates, category and number are all right.
- **What went wrong first:** 13 of the 14 misses were a month with no year, which the model looked up in 2023.
- **What changed:** the prompt now lists recent dates, a check in the code sends back an old year nobody asked for, and the
  model is newer. All three came together, so the score doesn't show how much each one helped.
- **What it still misses:** "I bought lunch today, add it please". It tried to save $0 before asking for the amount. The code
  refused the $0, so the person only sees the question.
- **How far to trust it:** this is one run for each column, and the fix was written after reading the misses on these same
  questions. New questions could score lower. Receipt photos and the deal check aren't part of it.
- **Run it:** Actions > Chat quiz > Run workflow. It needs an `OPENAI_API_KEY` secret and cost $0.007 on `gpt-6-luna`.
  The questions are in [chat-quiz.json](src/test/resources/chat-quiz.json).

## Errors

Every error has the same JSON body (no stack traces, no internals):

```json
{ "timestamp": "2026-12-03T17:00:00Z", "status": 400, "error": "Bad Request",
  "message": "Validation failed", "fieldErrors": { "email": "Invalid email format" } }
```

`message` is the human-readable text to show users; `fieldErrors` is `{}` unless it is a validation error.
Status codes: 400 validation, 401 not signed in or wrong credentials, 404 not found (including other users' data),
403 a missing CSRF token, 409 email already registered, 429 rate-limited or account temporarily locked.

## Auth endpoints

Signing in sets two HttpOnly cookies: `session` (a random ID sent with every call, 2 hours) and `refresh` (30 days, used
only to get a new pair). Page scripts can't read them, and the response body says only who signed in. The database keeps
SHA-256 hashes of both IDs, so a session can be ended on the server at once.

A request that changes something and carries the session cookie also needs the CSRF token: copy the `XSRF-TOKEN` cookie
into an `X-XSRF-TOKEN` header. A client that can't keep cookies can send `Authorization: Bearer <session ID>` instead,
which needs no CSRF token.

| Method | Path | Body | Success response |
|---|---|---|---|
| POST | `/auth/signup` | `{name, email, password}` | `{email}` and the two cookies |
| POST | `/auth/login` | `{email, password}` | `{email}` and the two cookies |
| POST | `/auth/refresh` | none, or `{refreshToken}` without cookies | `{email}` and two new cookies. The old refresh ID stops working |
| POST | `/auth/logout` | `{refreshToken?, allDevices?}` | `{message}`. Ends this session; `allDevices:true` while signed in ends every session |
| GET | `/auth/csrf` | | `{headerName}` and the `XSRF-TOKEN` cookie |
| GET | `/auth/me` (protected) | | `{id, name, email, avatarUrl, oauthUser, createdAt, monthlyTakeHome, subscriptionAlerts, emailVerified, theme}` (`monthlyTakeHome` is a number or `null`) |
| PUT | `/auth/update` (protected) | `{name?, password?, currentPassword?, monthlyTakeHome?, subscriptionAlerts?, theme?}` | `{message}`. Changing `password` requires `currentPassword`. `monthlyTakeHome`: 0 to 10,000,000 with at most 2 decimals; `0` or `null` clears it; omit to leave unchanged. `theme` is `light` or `dark` |
| POST | `/auth/change-password` (protected) | `{currentPassword, newPassword}` | `{message}`. Ends every session, this one included |
| POST | `/auth/forgot-password` | `{email}` | always `{message}` (never reveals whether the email exists) |
| POST | `/auth/reset-password` | `{token, newPassword}` | `{message}`. The token is single-use and expires (default 30 min). Ends every session |
| DELETE | `/auth/delete` (protected) | | `"User deleted"`. Also deletes what the user saved and disconnects their banks |
| GET | `/oauth2/authorization/google` | | Redirects to Google, then to `FRONTEND_URL + /oauth2/success#code=...` (or `/login?error=oauth` on failure) |
| POST | `/auth/oauth/exchange` | `{code}` | `{email}` and the two cookies. The code works once, for one minute |

Passwords: 8-72 characters with at least one digit and one uppercase letter, stored as BCrypt hashes.
Emails are trimmed and lowercased; they are unique. A swapped refresh ID that comes back after five minutes means someone
copied it, so every session of that user ends.

Brute-force protection: 5 consecutive failed logins lock the account for 15 minutes (429), and login/signup/
forgot/reset/refresh, chat, receipt scans, bank syncs, deal posts, friend requests and messages are rate limited (429 with
`Retry-After`).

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

## The other endpoints

Swagger (`/swagger-ui/index.html`) lists every endpoint with its body. All of these need a session.

| Under | For |
|---|---|
| `/assets`, `/crypto` | Net worth: savings, cars, homes, crypto, loans and linked accounts, with their history |
| `/goals`, `/progress` | Savings goals and levels |
| `/deals` | The deals community: posts, votes, comments, reports and the review queue |
| `/profile`, `/people`, `/friends`, `/messages` | Profiles, follows, friends and encrypted messages |
| `/alerts/subscriptions` | Charges that are likely in the next month |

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
  `LlmException` reasons (quota, rate limit, auth, rejected, unavailable, daily budget) and mapped to safe user messages.
- `agent/tools`: one class per tool behind the `AgentTool` interface; adding a tool is one new bean.
  The registry never throws: bad arguments become `{"error": ...}` so the model can self-correct.
- Tools run as the signed-in user only; history is validated and sanitized so clients can't inject system or tool messages.

## Environment variables

Required in production:

| Variable | Purpose |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | The database: JDBC URL (default `jdbc:mysql://localhost:3306/expensetracker`) and login |
| `CORS_ALLOWED_ORIGINS` | Comma-separated exact origins of your deployed frontend(s). Defaults: `http://localhost:3000`, `http://localhost:5173` (and 127.0.0.1 variants) |
| `FRONTEND_URL` | Frontend base URL used for Google redirect and password-reset links (default `http://localhost:5173`) |

Optional:

| Variable | Default | Purpose |
|---|---|---|
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | `not-configured` | Google sign-in. Fails at Google until both are set |
| `GOOGLE_REDIRECT_URI` | this server + `/login/oauth2/code/google` | Must match the URI allowed in Google Cloud Console |
| `OPENAI_API_KEY` | empty | Enables `/chat` (without it chat says it is not configured) |
| `OPENAI_MODEL` | `gpt-6-luna` | The model for the chat, receipt scans and the deal check (must support tool calling and images) |
| `OPENAI_REASONING_EFFORT` | `none` | How long the model thinks first. GPT-6 models need `none` for tools; set it empty for models older than GPT-5 |
| `AI_BUDGET_TOTAL` / `AI_BUDGET_PER_USER` | `1.00` / `0.25` | The most the AI may cost in a day, in dollars, for everyone together and for each person. At the limit the chat says so and everything else keeps working |
| `AI_PRICE_IN` / `AI_PRICE_OUT` | `0.10` / `0.50` | What `OPENAI_MODEL` costs per million tokens. Change them together with the model, or the budget counts wrong |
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
| `RATE_LIMIT_STORE` | `database` | `database` shares the counts between servers; `memory` counts per server |
| `APP_MAIL_PROVIDER` | `log` | `log` only logs that a mail would be sent; `brevo` and `smtp` send for real |
| `BREVO_API_KEY` | | Needed when `APP_MAIL_PROVIDER=brevo` |
| `APP_MAIL_LOG_BODY` | `false` | Local dev only: also log the email body (contains the reset link) |
| `APP_MAIL_FROM` | | The address emails come from (a verified sender in Brevo) |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD` | | SMTP settings when `APP_MAIL_PROVIDER=smtp` |
| `RESET_EMAILS_PER_HOUR` | `3` | Reset emails one account can be sent in an hour |
| `APP_ALERTS_EMAILS_ENABLED` | `false` | Email people before a subscription renews |
| `APP_SCHEDULING_ENABLED` | `true` | The daily jobs. Set `false` on a second server |
| `RENTCAST_API_KEY` | empty | Home value estimates |
| `COINGECKO_API_KEY` | empty | Optional; raises the limit on crypto prices |
| `COMMUNITY_REVIEWER_EMAILS` | empty | Who can open the deals review queue, comma separated |
| `SWAGGER_ENABLED` | `true` | Set `false` to hide Swagger in production |

Flyway creates and changes the tables from `src/main/resources/db/migration`, and the app won't start if a table doesn't
match its entity (`ddl-auto=validate`). See "Changing the schema" in DEPLOY.md.

## Running locally

Needs Java 17 and a MySQL database named `expensetracker`.

```bash
export DB_URL=jdbc:mysql://localhost:3306/expensetracker DB_USERNAME=... DB_PASSWORD=...
export APP_MAIL_LOG_BODY=true   # prints reset links in the console
./mvnw spring-boot:run
```

## Tests

```bash
./mvnw test
```

Integration tests run the real security filter chain against in-memory H2 (no MySQL needed): signup/login,
lockout, refresh and logout, password change/reset, cross-user access, validation, pagination, dashboard, CSV,
CORS and rate limiting. `FlywayMigrationTest` runs the real migrations. GitHub runs them all on every pull request.

### Chat quiz

Thirty questions on made-up expenses with known totals check whether the chat picks the right tool, dates and category and
gives the right number. The normal tests check the marking with a scripted AI, which is free. Asking the real AI costs
about a penny and is only started by hand. The [eval score](#eval-score) is at the top.

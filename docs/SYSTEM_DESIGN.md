# Ledgerly: product and system design

Last updated 2026-12-28. Covers both repositories:
[ExpenseTrackerBE](https://github.com/seannxh/ExpenseTrackerBE) (API) and
[ExpenseTrackerFE](https://github.com/seannxh/ExpenseTrackerFE) (web app).
Everything described as built is in open pull requests until they are merged (see [Status](#8-status)).

## 1. What the product does

Ledgerly answers three questions: **how much can I still spend, where did my money go, and what deserves a second look?**

Most people quit expense trackers because typing in every purchase is tedious. Ledgerly gives several quicker ways in, and
backs its answers with the expenses they came from.

| The user wants to | Ledgerly offers |
|---|---|
| Record spending quickly | Photo or screenshot of a receipt, a bank or card CSV, a sentence such as "coffee 4 and lunch 12.50", or a short form |
| Know where they stand | Money left this month, pace against last month, spending by kind and by category |
| Stay within limits | Monthly budgets, with a notice at 80% and another when over |
| Notice what matters | A seven-day check-in, unusual purchases, rising categories, and charges that repeat every month |
| Trust the answer | The expenses behind an insight or a chat answer are highlighted in yellow |

**Principles**

1. The AI never writes to the database. It proposes, and the app saves through the same validated endpoint as the form.
2. Totals come from SQL or plain arithmetic, not from the model.
3. Colour has fixed jobs: teal is the app, six colours are six kinds of spending, yellow means "the assistant is pointing at this".

## 2. System overview

```mermaid
flowchart LR
  U[Browser] --> FE[React app]
  FE -->|JSON over HTTPS, JWT| SEC[Security filters]
  subgraph API [Spring Boot API]
    SEC --> C[Controllers]
    C --> S[Services]
    C --> AG[Expense agent]
    C --> RS[Receipt scanner]
    AG --> S
    S --> R[Repositories]
  end
  R --> DB[(MySQL)]
  AG --> LLM[OpenAI-compatible model]
  RS --> LLM
  SEC <--> G[Google sign-in]
  S --> M[SMTP mail]
```

| Layer | Technology |
|---|---|
| Web app | React 19, TypeScript, Vite, Tailwind CSS 4, Recharts, Axios |
| API | Java 17, Spring Boot 2.7, Spring Security, Spring Data JPA |
| Data | MySQL in production, in-memory H2 in tests |
| AI | Chat completions with tool calling and image input (default `gpt-4o-mini`) |
| Hosting | API on AWS Elastic Beanstalk today, with a Render setup proposed in PR 2. Web app on S3 or Vercel |

The API is stateless apart from rate-limit counters, which live in memory. Running several copies would need shared
counters (for example Redis).

## 3. Code layout

**API**, by layer, under `com.springboot.api.expensetracker`:

| Package | Holds |
|---|---|
| `controller` | HTTP endpoints. No business rules |
| `service` | Business rules and transactions |
| `repository` | Database queries |
| `model` | Database entities only |
| `dto` | Request and response bodies |
| `agent` | Chat loop and receipt scanner. `agent.tools` has one class per tool, `agent.llm` hides the AI provider |
| `security` | JWT, Google sign-in, rate limits, CORS |
| `mail`, `exception` | Email delivery, and one JSON shape for every error |

**Web app**, by feature, under `src`:

| Folder | Holds |
|---|---|
| `app` | Routes, page frame, theme |
| `features/auth` | Sign-in, sign-up, password reset, session, the HTTP client with token refresh |
| `features/overview` | Monthly overview and charts |
| `features/expenses` | Transactions, the add/edit form, shared expense state |
| `features/budgets`, `features/import`, `features/assistant`, `features/settings` | One folder per feature |
| `shared` | Building blocks with no feature knowledge |
| `demo` | In-browser stand-in for the API, used by `npm run build:demo` |

New code goes in the feature it serves. Move something to `shared` only once two features need it.

## 4. Data model

```mermaid
erDiagram
  USER ||--o{ EXPENSE : records
  USER ||--o{ BUDGET : sets
  USER ||--o{ REFRESH_TOKEN : holds
  USER ||--o{ PASSWORD_RESET_TOKEN : requests
  USER {
    long id
    string email UK
    string password "BCrypt, null for Google-only"
    decimal monthlyTakeHome
    int tokenVersion "raise to end every session"
    boolean emailVerified
  }
  EXPENSE {
    long id
    string title
    double amount
    string category
    date date
  }
  BUDGET {
    long id
    string category "one per user and category"
    decimal amount "per month"
  }
```

## 5. Main flows

### Chat

```mermaid
sequenceDiagram
  participant U as User
  participant W as Web app
  participant A as Agent
  participant L as AI model
  participant D as Expense service
  U->>W: "How much on groceries?"
  W->>A: message, recent turns, time zone
  loop at most 6 steps
    A->>L: conversation and tool list
    L-->>A: call get_spending_summary(Groceries)
    A->>D: run for the signed-in user only
    D-->>A: totals and expense ids
  end
  A-->>W: answer, citedExpenseIds, pendingExpenses
  W-->>U: answer, with a button that highlights the rows
```

There is one agent with three tools: `get_expenses`, `get_spending_summary` and `draft_expense`. A new ability is one new class
implementing `AgentTool`.

### Receipt

The browser shrinks the photo, the API checks that it really is an image, and the model fills in one `draft_expense`. If the
date was legible the app saves it at once and offers Undo and Edit. Otherwise it opens the filled-in form. The API keeps no
copy of the photo, but the AI provider does receive it.

### Statement

The CSV is parsed in the browser, so the file itself never leaves the device. The user checks the rows, and only those they
keep are sent. Card payments and transfers start unchecked because counting them would double the spending. The API skips rows
that match an existing date, amount and title, so importing overlapping files is safe.

## 6. Security

- Every query is scoped to the user in the verified token. Another user's data returns 404.
- Access tokens last 2 hours. Refresh tokens last 7 days, are stored hashed and can be revoked.
- A password reset ends every session immediately.
- Five failed logins lock an account for 15 minutes. Login limits count per network address and cannot be reset by inventing
  forwarding headers. Chat and receipt limits count per user.
- Signing in with Google on an account whose email was never verified removes the old password and its sessions, so nobody can
  register someone else's address in advance and keep access.
- Text in chats and on receipts is treated as data. The model can only call the listed tools, and each checks its input.

## 7. Known limits

| Limit | Why it matters | Next step |
|---|---|---|
| Amounts are stored as `double` | Rounding drift in money sums | Move to `DECIMAL(12,2)` |
| Tables are changed by `ddl-auto=update` | No history and no rollback | Flyway migrations |
| Spring Boot 2.7 | Out of free support | Upgrade to 3.x (`javax` becomes `jakarta`) |
| The app loads every expense at once | Slow after years of data | Load by month; the paged API already exists |
| Notices appear only while the app is open | No nudge when it is closed | Weekly email, which needs SMTP and a scheduler |
| `TRUSTED_PUBLIC_PROXIES` is unmeasured on Render | Users could share one login limit | Check the header on the live service |
| Tokens are kept in browser storage | Readable by injected scripts | HttpOnly cookies |

## 8. Status

Merge in this order, the API first. Merging API PR 1 deploys to AWS, because `deploy.yml` runs on every push to `main`.

| Order | API pull request | Adds |
|---|---|---|
| 1 | [#1](https://github.com/seannxh/ExpenseTrackerBE/pull/1) | Account system, dashboard endpoints, security fixes |
| 2 | [#2](https://github.com/seannxh/ExpenseTrackerBE/pull/2) | Docker and Render setup |
| 3 | [#3](https://github.com/seannxh/ExpenseTrackerBE/pull/3) | Tests on every pull request |
| 4 | [#4](https://github.com/seannxh/ExpenseTrackerBE/pull/4) | Expense agent with evidence, several drafts and time zones |
| 5 | [#5](https://github.com/seannxh/ExpenseTrackerBE/pull/5) | Receipts, statement import, budgets |
| 6 | [#6](https://github.com/seannxh/ExpenseTrackerBE/pull/6) | This document and tidier packages |

| Order | Web pull request | Adds |
|---|---|---|
| 1 | [#6](https://github.com/seannxh/ExpenseTrackerFE/pull/6) | Confirming drafted expenses |
| 2 | [#7](https://github.com/seannxh/ExpenseTrackerFE/pull/7) | Redesign |
| 3 | [#8](https://github.com/seannxh/ExpenseTrackerFE/pull/8) | Receipts, import, budgets, weekly check-in |
| 4 | [#9](https://github.com/seannxh/ExpenseTrackerFE/pull/9) | Feature folders and the first tests |

**Tested:** API unit and integration tests, web unit tests, and the real app in Chrome against the real API with an in-memory
database and a scripted AI stand-in. **Not yet tested:** a live AI model, MySQL, Google sign-in, real email, and the Docker image.

## 9. Where it could go

### Next: automatic bank import
Plaid can deliver card transactions without any typing. Its [Trial plan](https://support.plaid.com/hc/en-us/articles/39994173227159-What-is-the-Plaid-Trial-plan)
covers new US and Canada teams with up to 10 connected accounts at no cost, which is enough to prove the idea. It needs a Plaid
account, encrypted storage for access tokens, a webhook, and the duplicate check that import already uses.

Reading Gmail directly is a poor first step: Google requires a [yearly outside security assessment](https://support.google.com/cloud/answer/13465431)
for apps that handle that data on a server. A private address that users forward receipts to might avoid this and could reuse the
receipt scanner.

### Later: a savings community
A place to share deals and compare what people pay, for insurance and similar bills. A sensible order:

1. **Deals board.** Post a deal with a store, area, code and expiry date. Search, "worked for me" votes, and reports.
2. **Bill comparisons.** "People near you pay $X for car insurance", built only from numbers users choose to share, and shown only
   for groups large enough that nobody can be identified.
3. **Discussion.** Threads under a deal or topic. Live chat last, because it needs the most moderation.

What makes it hard is trust. It needs verified emails, limits on new accounts, reporting, a moderator, disclosure of referral
links, and strict separation from private expenses. Insurance threads should stay between users: recommending a policy, or being
paid for referrals, can require a licence, so get legal advice first.

The link to the tracker is what would set it apart: Ledgerly already knows which bills repeat, so it can show the deals that
match them.

### Measuring whether it is useful
- Share of new users who record something in week two
- Share of expenses that arrive without typing
- How often a scanned receipt is edited or undone
- How often people open the expenses behind an insight

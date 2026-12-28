# Ledgerly: product and system design

Last updated 2026-12-28. Covers both repositories:
[ExpenseTrackerBE](https://github.com/seannxh/ExpenseTrackerBE) (API) and
[ExpenseTrackerFE](https://github.com/seannxh/ExpenseTrackerFE) (web app).
Live at https://ledgerly-tracker-seven.vercel.app, with the API on Render.

## 1. What the product does

Ledgerly answers three questions: **how much can I still spend, where did my money go, and what deserves a second look?**

Most people quit expense trackers because typing in every purchase is tedious. Ledgerly gives several quicker ways in, and
backs its answers with the expenses they came from.

| The user wants to | Ledgerly offers |
|---|---|
| Record spending quickly | A connected bank or card that adds purchases by itself, a photo or screenshot of a receipt, a bank or card CSV, a sentence such as "coffee 4 and lunch 12.50", or a short form |
| Know where they stand | Money left this month, pace against last month, spending by kind and by category |
| Stay within limits | Monthly budgets, with a notice at 80% and another when over |
| Notice what matters | A seven-day check-in, unusual purchases, rising categories, and charges that repeat every month |
| Trust the answer | The expenses behind an insight or a chat answer are one tap away, tinted so they stand out |

**Principles**

1. The AI never writes to the database. It proposes, and the app saves through the same validated endpoint as the form.
2. Totals come from SQL or plain arithmetic, not from the model.
3. Colour has fixed jobs: burnt orange is anything you can press, walnut brown is the frame, six colours are six kinds of spending, and a pale orange tint marks only the
   expenses the user asked the assistant to show.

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
  C --> BK[Bank import]
  BK --> R
  BK <--> PL[Plaid]
  SEC <--> G[Google sign-in]
  S --> M[SMTP mail]
```

| Layer | Technology |
|---|---|
| Web app | React 19, TypeScript, Vite, Tailwind CSS 4, Recharts, Axios |
| API | Java 17, Spring Boot 2.7, Spring Security, Spring Data JPA |
| Data | MySQL in production, in-memory H2 in tests |
| AI | Chat completions with tool calling and image input (default `gpt-4o-mini`) |
| Banks | Plaid (Link and Transactions) |
| Hosting | API on Render from the `deploy/render` branch, web app on Vercel from `main`. The old AWS deploy workflow is disabled |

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
| `bank` | Plaid client, encrypted bank connections, turning transactions into expenses |
| `security` | JWT, Google sign-in, rate limits, CORS |
| `mail`, `exception` | Email delivery, and one JSON shape for every error |

**Web app**, by feature, under `src`:

| Folder | Holds |
|---|---|
| `app` | Routes, page frame, theme |
| `features/auth` | Sign-in, sign-up, password reset, session, the HTTP client with token refresh |
| `features/overview` | Monthly overview and charts |
| `features/expenses` | Transactions, the add/edit form, shared expense state |
| `features/bank`, `features/budgets`, `features/import`, `features/assistant`, `features/settings` | One folder per feature |
| `shared` | Building blocks with no feature knowledge |
| `demo` | In-browser stand-in for the API, used by `npm run build:demo` |

New code goes in the feature it serves. Move something to `shared` only once two features need it.

## 4. Data model

```mermaid
erDiagram
  USER ||--o{ EXPENSE : records
  USER ||--o{ DEPOSIT : receives
  USER ||--o{ BUDGET : sets
  USER ||--o{ BANK_CONNECTION : connects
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
    double amount "negative for a refund"
    string category
    date date
    string bankTransactionId UK "null unless matched to a bank"
  }
  BANK_CONNECTION {
    long id
    string institutionName
    string encryptedAccessToken
    string syncCursor "how far it has been read"
  }
  DEPOSIT {
    long id
    string title
    decimal amount
    string kind "Pay, Deposit, Interest, Tax refund, Other"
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

See [The AI in detail](#10-the-ai-in-detail) for how the agent is built.

### Receipt

The browser shrinks the photo, the API checks that it really is an image, and the model fills in one `draft_expense`. If the
date was legible the app saves it at once and offers Undo and Edit. Otherwise it opens the filled-in form. The API keeps no
copy of the photo, but the AI provider does receive it.

### Statement

The CSV is parsed in the browser, so the file itself never leaves the device. The user checks the rows, and only those they
keep are sent. Card payments and transfers start unchecked because counting them would double the spending. The API skips rows
that match an existing date, amount and title, so importing overlapping files is safe.

### Bank

The user signs in inside Plaid's own window, so Ledgerly never sees the bank password. The API stores an encrypted access token
and, whenever the app opens, asks Plaid what changed since last time.

- Only settled purchases become expenses. Pending amounts can still change, so a purchase can take a few days to appear.
- A refund becomes a negative expense, so it lowers its category's total.
- Pay, interest and deposits go to a separate `deposits` table, so they can never change a spending total.
- Transfers and card payments are left out. Money from a friend can look the same as the user's own savings moving, so the user adds
  those by hand.
- A purchase the user already scanned or typed (same amount, within four days) is matched instead of added again.
- Disconnecting ends the access at Plaid. Expenses already added stay.

## 6. Security

- Bank tokens are encrypted with AES-256-GCM using `BANK_TOKEN_KEY`, which lives outside the database.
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

Everything above is merged and deployed. Bank import stays hidden until `PLAID_CLIENT_ID`, `PLAID_SECRET` and `BANK_TOKEN_KEY` are
set on Render.

To release the API, update `deploy/render` from `main`. Pointing Render at `main` instead would remove that step.

**Tested:** API unit and integration tests, web unit tests, and the real app in Chrome. On the live site: sign-up, expenses, import,
budgets, chat and a receipt photo with the real AI model and database. Plaid's
sandbox delivered 160 purchases on the live site. **Not yet tested:** real banks, a completed Google sign-in, and real email.

## 9. Where it could go

### Next: from Plaid's test banks to real ones
Set `PLAID_BASE_URL=https://production.plaid.com` with the production secret. Plaid's
[Trial plan](https://support.plaid.com/hc/en-us/articles/39994173227159-What-is-the-Plaid-Trial-plan) covers new US and Canada teams
with up to 10 connections at no cost, and disconnecting one does not free its slot. Before inviting the public, publish a privacy
policy, and add Plaid webhooks so purchases arrive while the app is closed.

Reading Gmail for receipts is a poor next step: Google requires a
[yearly outside security assessment](https://support.google.com/cloud/answer/13465431) for apps that handle that data on a server.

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

## 10. The AI in detail

Two features call the model. Everything else that looks smart, such as the weekly check-in, unusual purchases and repeat charges, is
plain arithmetic in the browser.

| | Chat agent | Receipt scanner |
|---|---|---|
| Code | `agent/ExpenseAgentService` | `agent/ReceiptScanner` |
| Input | Message, up to 10 recent turns, time zone | One photo |
| Output | Answer, expense ids behind it, drafts | One filled-in expense |
| Can it save? | No. The user confirms each draft | No. The app saves a clear receipt and offers Undo |

**The tools are the agent's only access to data**

| Tool | Does | Changes data? |
|---|---|---|
| `get_expenses` | Lists expenses by date and category, 100 at most | No |
| `get_spending_summary` | Adds up spending in SQL | No |
| `get_money_received` | Adds up pay, deposits and interest | No |
| `draft_expense` | Prepares an expense for the user to confirm | No |

**Guardrails**
- The signed-in user is supplied by the server, never by the model, so a prompt cannot ask for someone else's data.
- The loop stops after 6 steps, which limits cost and runaway calls.
- Only plain user and assistant text is accepted as history, so a client cannot inject system messages.
- Drafts pass the same category rules as the form.
- An answer resting on more than 100 expenses cites none, because highlighting everything points at nothing.

To add an ability, write one class implementing `AgentTool`. To change AI provider, replace `agent.llm`.

## 11. Design trade-offs

| Decision | Alternative | Why | What it costs |
|---|---|---|---|
| One agent with a few tools | Several cooperating agents | Cheaper, faster, easier to test | One prompt covers everything |
| The AI drafts, the user confirms | The AI saves directly | A misread never reaches the records | One extra tap |
| SQL does the sums | The model does the sums | Models make arithmetic mistakes | Each new kind of question may need a tool |
| Insights use fixed rules | Ask the model | Free, instant and repeatable | Finds only the patterns we wrote |
| One Spring Boot app | Microservices | One thing to deploy and debug | Parts cannot scale separately |
| Check banks when the app opens | Plaid webhooks | No public endpoint to secure | Nothing arrives while the app is closed |
| Import only settled purchases | Import pending ones too | Amounts are final, no duplicates | A purchase can take days to appear |
| Reserve expense ids 50 at a time | One id per row | A 60-row import fell from 36.7 to 3.7 seconds | Gaps in id numbers |
| Money received in its own table | Negative or typed rows in expenses | Every spending query stays correct unchanged | A second list to load and show |
| Leave transfers out of money received | Count every transfer | Income is not inflated by moving savings | Zelle and Venmo from friends are typed in |
| Rate limits in memory | Redis | No extra service | Works for one server only |

## 12. Decided next, not built yet

- **Email alerts** for month end, a low balance and going over. A database queue and a daily job are proposed instead of Kafka,
  which is built for far more traffic and is one more system to run.
- **Deals agent.** It would collect deals on a schedule, remove duplicates, drop expired ones, and label each with store, category and
  area. It should use official feeds and users' posts, not scraping. Uncertain deals wait for a person, and spending is matched to
  deals privately inside the user's account.

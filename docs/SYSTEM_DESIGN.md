# Ledgerly: product and system design

Last updated 2026-12-30. Covers both repositories:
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
3. Colour has fixed jobs: warm wood brown is the app, six colours are six kinds of spending, and a pale yellow tint marks only the
   expenses the user asked the assistant to show.

## 2. System overview

```mermaid
flowchart LR
  U[Browser] --> FE[React app]
  FE -->|JSON over HTTPS, session cookie| SEC[Security filters]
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
  S --> M[Email: Brevo or SMTP]
```

| Layer | Technology |
|---|---|
| Web app | React 19, TypeScript, Vite, Tailwind CSS 4, Recharts, Axios |
| API | Java 17, Spring Boot 4.2, Spring Security, Spring Data JPA |
| Data | MySQL-compatible database (TiDB Cloud) in production with Flyway migrations, in-memory H2 in tests |
| AI | Chat completions with tool calling and image input (default `gpt-6-luna`, with reasoning off) |
| Banks | Plaid (Link and Transactions) |
| Hosting | API on Render from the `deploy/render` branch, web app on Vercel from `main`. The old AWS deploy workflow is disabled |

Sessions live in the database, so a restart signs nobody out. Only Google's one-minute sign-in codes and some price lookups
are kept in memory, so a second server would need the codes moved too. Rate-limit counters live in the `rate_limit_counters` table, so the limits hold
however many copies run (set `RATE_LIMIT_STORE=memory` to count per server instead).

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
| `security` | Sessions and cookies, CSRF, Google sign-in, rate limits, CORS |
| `profile`, `progress` | Net worth and its history, linked accounts, home, car and crypto values, goals and levels |
| `community` | Deals, comments, reports, AI moderation and the review queue |
| `social` | Profiles, follows, friends, encrypted messages |
| `alerts` | Repeating charges and their emails, the switch for daily jobs |
| `mail`, `exception` | Email delivery, and one JSON shape for every error |

**Web app**, by feature, under `src`:

| Folder | Holds |
|---|---|
| `app` | Routes, page frame, theme |
| `features/auth` | Sign-in, sign-up, password reset, session, the HTTP client that renews the session |
| `features/overview` | Monthly overview and charts |
| `features/expenses` | Transactions, the add/edit form, shared expense state |
| `features/landing`, `features/bank`, `features/budgets`, `features/import`, `features/assistant`, `features/deals`, `features/social`, `features/profile`, `features/settings` and others | One folder per feature |
| `shared` | Building blocks with no feature knowledge |
| `demo` | In-browser stand-in for the API, used by `npm run build:demo` |

New code goes in the feature it serves. Move something to `shared` only once two features need it.

## 4. Data model

The money side. Assets, goals, deals and messages have tables of their own, all listed in `db/migration`.

```mermaid
erDiagram
  USER ||--o{ EXPENSE : records
  USER ||--o{ BUDGET : sets
  USER ||--o{ BANK_CONNECTION : connects
  USER ||--o{ USER_SESSION : "is signed in with"
  USER ||--o{ REFRESH_TOKEN : holds
  USER ||--o{ PASSWORD_RESET_TOKEN : requests
  USER {
    long id
    string email UK
    string password "BCrypt, null for Google-only"
    decimal monthlyTakeHome
    boolean emailVerified
  }
  EXPENSE {
    long id
    string title
    decimal amount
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
- Settled money back from a store becomes a refund, which takes the amount off that category's spending.
- Pay and interest become income, which is tracked as money received and never counted as spending.
- Transfers and card payments are left out.
- A purchase the user already scanned or typed (same amount, within four days) is matched instead of added again.
- Disconnecting ends the access at Plaid. Expenses already added stay.

## 6. Security

- Bank tokens are encrypted with AES-256-GCM using `BANK_TOKEN_KEY`, which lives outside the database.
- Chat messages are encrypted the same way with `MESSAGE_KEY`. Either key can be swapped without losing data (see DEPLOY.md).
- Every query is scoped to the user of the session. Another user's data returns 404.
- Sessions are our own random IDs, not JWTs. They travel in HttpOnly cookies that page scripts can't read, and the database
  keeps only their hashes. A session lasts 2 hours and its refresh ID 30 days, swapped on every use. Requests that change
  something also need a CSRF token.
- A password reset ends every session immediately.
- Five failed logins lock an account for 15 minutes. Login limits count per network address and cannot be reset by inventing
  forwarding headers. Chat and receipt limits count per user.
- Signing in with Google on an account whose email was never verified removes the old password and its sessions, so nobody can
  register someone else's address in advance and keep access.
- Text in chats and on receipts is treated as data. The model can only call the listed tools, and each checks its input.

## 7. Known limits

| Limit | Why it matters | Next step |
|---|---|---|
| Notices appear only while the app is open | No nudge when it is closed | Subscription emails are built; switch on `APP_ALERTS_EMAILS_ENABLED` |
| `TRUSTED_PUBLIC_PROXIES` is unmeasured on Render | Users could share one login limit | Check the header on the live service |
| The free server sleeps after 15 quiet minutes | The next visitor waits for it to start. Net worth catches up on missed nights; subscription emails don't | A paid server |

## 8. Status

Everything above is merged and deployed. Bank import stays hidden until `PLAID_CLIENT_ID`, `PLAID_SECRET` and `BANK_TOKEN_KEY` are
set on Render.

To release the API, update `deploy/render` from `main`. Pointing Render at `main` instead would remove that step.

**Tested:** API unit and integration tests, web unit tests, and the real app in Chrome. On the live site: sign-up, expenses, import,
budgets, chat and a receipt photo with the real AI model and database. Plaid's
sandbox delivered 160 purchases on the live site. **Not yet tested:** real banks, and a completed Google sign-in.

## 9. Where it could go

### Next: from Plaid's test banks to real ones
Set `PLAID_BASE_URL=https://production.plaid.com` with the production secret. Plaid's
[Trial plan](https://support.plaid.com/hc/en-us/articles/39994173227159-What-is-the-Plaid-Trial-plan) covers new US and Canada teams
with up to 10 connections at no cost, and disconnecting one does not free its slot. The privacy policy is published. Before inviting the
public, add Plaid webhooks so purchases arrive while the app is closed.

Reading Gmail for receipts is a poor next step: Google requires a
[yearly outside security assessment](https://support.google.com/cloud/answer/13465431) for apps that handle that data on a server.

### Later: more of the savings community
The deals board is built: posts with a store and expiry date, votes, comments, reports and a review queue. Next:

1. **Bill comparisons.** "People near you pay $X for car insurance", built only from numbers users choose to share, and shown only
   for groups large enough that nobody can be identified.
2. **Discussion by topic.** Today there are comments under deals and private messages.

What makes it hard is trust. It still needs limits on new accounts, disclosure of referral links, and strict separation from private expenses. Insurance threads should stay between users: recommending a policy, or being
paid for referrals, can require a licence, so get legal advice first.

The link to the tracker is what would set it apart: Ledgerly already knows which bills repeat, so it can show the deals that
match them.

### Measuring whether it is useful
- Share of new users who record something in week two
- Share of expenses that arrive without typing
- How often a scanned receipt is edited or undone
- How often people open the expenses behind an insight

## 10. The AI in detail

Two features read your spending or receipts with the model, below. A third, `community/ModerationAgent`, checks deal posts.
Everything else that looks smart, such as the weekly check-in, unusual purchases and repeat charges, is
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
| `draft_expense` | Prepares an expense for the user to confirm | No |

**Guardrails**
- The signed-in user is supplied by the server, never by the model, so a prompt cannot ask for someone else's data.
- The loop stops after 6 steps, which limits cost and runaway calls.
- A daily budget caps what the AI can cost: $1 for the whole app and $0.25 per person, in UTC days. Every paid call sets
  money aside in `ai_spend` first and swaps in the real cost from the token counts afterwards. It counts in the database,
  so it holds through restarts and with several servers. If the count can't be read, the call isn't made.
- A lookup or draft in an old year that the user never named goes back to the model once, with the most recent match.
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
| Refunds and income are expense rows with a `kind` | A separate table for income | One list, one import path, one form | Every spending query must leave income out |
| Leave transfers out of income | Count every transfer | Income is not inflated by moving savings | Zelle and Venmo from friends are typed in |
| AI money set aside before each call | Add up the cost afterwards | Calls made at the same moment can't all slip past the limit | Two or three small queries per AI call |
| Rate limit counts in the main database | Redis | No extra service, and right with several servers | A small query on limited requests |

## 12. Proposed next

- **More email alerts:** month end, a low balance and going over a limit. Subscription alerts already have a daily job to build on. A database queue and a daily job are proposed instead of Kafka,
  which is built for far more traffic and is one more system to run.
- **Deals agent.** It would collect deals on a schedule, remove duplicates, drop expired ones, and label each with store, category and
  area. It should use official feeds and users' posts, not scraping. Uncertain deals wait for a person, and spending is matched to
  deals privately inside the user's account.

# Deploying the API on Render (free)

This repo ships a `Dockerfile` and a `render.yaml` Blueprint. The frontend (Vercel) is covered in the frontend repo's `DEPLOY.md`.

> Free-tier limits change. Check Render's current pricing page before relying on them. At the time of writing a free web
> service sleeps after ~15 minutes without traffic (the next request takes about a minute to wake it) and has ~512 MB RAM.
> The Dockerfile caps the JVM heap for that reason.

## 1. Database
Render has no free MySQL. Use any MySQL-compatible database you can reach over the internet:

- **Free MySQL-compatible hosts** (for example TiDB Cloud Serverless or Aiven): create a database named `expensetracker`
  and copy its host, port, username and password.

Build the JDBC URL as `jdbc:mysql://<host>:<port>/expensetracker?sslMode=REQUIRED` (managed hosts usually require TLS).
Tables are created on first start by the Flyway migrations in `src/main/resources/db/migration`.

### Changing the schema
Never edit a migration that has already run. Add a new file named `V<next number>__what_it_does.sql` with MySQL
statements, and change the entity to match. On start-up Flyway runs the new file, then Hibernate checks
(`ddl-auto=validate`) that every entity matches its table, and the app refuses to start if one doesn't.
`FlywayMigrationTest` runs the same check in CI.

## 2. Create the service
1. In Render: **New → Blueprint**, connect your GitHub account and pick this repository and branch.
2. Render reads `render.yaml` and asks for every variable marked secret. Fill them in:

| Variable | Value |
|---|---|
| `DB_URL` | the JDBC URL from step 1 |
| `DB_USERNAME`, `DB_PASSWORD` | database credentials |
| `FRONTEND_URL` | your Vercel URL, e.g. `https://your-app.vercel.app` (no trailing slash) |
| `CORS_ALLOWED_ORIGINS` | the same Vercel URL (comma-separate if you have several) |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | from Google Cloud Console. Until you have them, enter `not-configured` (Render needs a value; Google login simply won't work yet) |
| `OPENAI_API_KEY` | your OpenAI key. Enter `not-configured` to leave the assistant off (it then says it isn't set up) |
| `OPENAI_MODEL` | optional (default `gpt-6-luna`). Set it if OpenAI retires that model for your account |
| `AI_BUDGET_TOTAL`, `AI_BUDGET_PER_USER` | optional (default `1.00` and `0.25`). The most the AI may cost in a day, in dollars, for everyone together and for each person |
| `AI_PRICE_IN`, `AI_PRICE_OUT` | optional (default `0.10` and `0.50`). Dollars per million tokens. Change them when you change `OPENAI_MODEL` |

3. Deploy. When it is live, `https://<your-service>.onrender.com/actuator/health` should return `{"status":"UP"}`.

## 3. Connect the frontend
Set the frontend's `VITE_API_URL` to `https://<your-service>.onrender.com/api` (note the `/api`).

## Sign-in cookies
Sign-in tokens are kept in HttpOnly cookies, which page scripts can't read. For the browser to keep them, the
frontend and this API have to be on the **same site**. `vercel.app` and `onrender.com` count as different sites,
so the frontend's `vercel.json` forwards `/api/*` to this server and the browser only ever talks to the Vercel URL.
See the frontend's `DEPLOY.md`. Nothing extra is needed here as long as:

| Variable | Value |
|---|---|
| `FRONTEND_URL` | the Vercel URL (Google sign-in sends the browser back there) |
| `CORS_ALLOWED_ORIGINS` | the Vercel URL. Only needed for local dev or a direct (not forwarded) setup |
| `AUTH_COOKIE_SAME_SITE` | leave unset (`Lax`). `None` only works where browsers allow third-party cookies, and Safari doesn't |
| `AUTH_COOKIE_SECURE` | leave unset (`true`) |

## 4. Google login (optional)
In Google Cloud Console, add `https://<your-service>.onrender.com/login/oauth2/code/google` to the OAuth client's
**Authorized redirect URIs**.

## 5. Password-reset emails
`APP_MAIL_PROVIDER=log` (the default) only notes in the server log that an email would have been sent. To send real email
through [Brevo](https://www.brevo.com), set:

| Variable | Value |
|---|---|
| `APP_MAIL_PROVIDER` | `brevo` |
| `BREVO_API_KEY` | an API key from Brevo |
| `APP_MAIL_FROM` | the sender address you verified in Brevo |

Brevo learns which addresses your server calls from, and later may block new ones. If emails stop arriving, look for
"Brevo refused the email" in the server log, and check **Settings > Security > Authorized IPs** in Brevo.

`APP_MAIL_PROVIDER=smtp` with the `SMTP_*` variables also works, but not on Render's free plan, which blocks SMTP ports.

Subscription reminder emails stay off until `APP_ALERTS_EMAILS_ENABLED=true`.

## Swapping an encryption key

Do this if `MESSAGE_KEY` or `BANK_TOKEN_KEY` may have leaked. Nobody loses a message or a bank connection. For
`MESSAGE_KEY` (the bank key works the same way, with `BANK_TOKEN_KEY_OLD`):

1. In one save, copy the current value to `MESSAGE_KEY_OLD`, put 32 or more new random characters in `MESSAGE_KEY`, and
   set `REENCRYPT_OLD_ROWS` to `true`. New messages use the new key at once, and old ones still open.
2. After the restart, look in the server log for "Re-encrypting chat messages: done ... Every row is on the current key."
   If the server stopped before that, start it again: it carries on where it was.
3. Remove `MESSAGE_KEY_OLD` and `REENCRYPT_OLD_ROWS`. If the log says some rows can't be opened, keep the old key.

If a bank key leaked together with a copy of the database, also have people disconnect and link their banks again, since
the bank tokens themselves are then known. Old database backups still need the old key.

## Releasing
Render deploys the `deploy/render` branch, so merging to `main` alone doesn't release anything:
`git push origin main:deploy/render`.

`.github/workflows/deploy.yml` is the old AWS Elastic Beanstalk pipeline. It is switched off in the Actions tab and nothing
runs there any more. `Procfile` belongs to it too.

## Keeping the free service awake
A free service sleeps after 15 minutes without traffic. `.github/workflows/keep-awake.yml` pings
`/actuator/health` so the first visitor waits less often. It asks for every 10 minutes, but GitHub runs it only every few
hours here, so the server still sleeps and nothing may depend on it. The nightly net worth save
doesn't: when the server wakes, it first saves the nights it missed. Subscription emails (off by default) do go out only
on days when it is awake at 9 AM Central. It is off. To turn it on, add a repository
variable named `RENDER_HEALTH_URL` (Settings → Secrets and variables → Actions → Variables) set to
`https://<your-service>.onrender.com/actuator/health`. Render's free plan doesn't forbid this, and one always-on service
fits inside the 750 free instance hours a workspace gets each month (a month has at most 744 hours).

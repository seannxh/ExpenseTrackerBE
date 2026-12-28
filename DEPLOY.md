# Deploying the API on Render (free)

This repo ships a `Dockerfile` and a `render.yaml` Blueprint. The frontend (Vercel) is covered in the frontend repo's `DEPLOY.md`.

> Free-tier limits change. Check Render's current pricing page before relying on them. At the time of writing a free web
> service sleeps after ~15 minutes without traffic (the next request takes about a minute to wake it) and has ~512 MB RAM.
> The Dockerfile caps the JVM heap for that reason.

## 1. Database
Render has no free MySQL. Use any MySQL-compatible database you can reach over the internet:

- **Free MySQL-compatible hosts** (for example TiDB Cloud Serverless or Aiven): create a database named `expensetracker`
  and copy its host, port, username and password.
- **Your existing AWS RDS**: works, but it must accept outside connections, which is less secure. Prefer a new database.

Build the JDBC URL as `jdbc:mysql://<host>:<port>/expensetracker?sslMode=REQUIRED` (managed hosts usually require TLS).
Tables are created automatically on first start (`spring.jpa.hibernate.ddl-auto=update`).

## 2. Create the service
1. In Render: **New → Blueprint**, connect your GitHub account and pick this repository and branch.
2. Render reads `render.yaml` and asks for every variable marked secret. Fill them in:

| Variable | Value |
|---|---|
| `DB_URL` | the JDBC URL from step 1 |
| `DB_USERNAME`, `DB_PASSWORD` | database credentials |
| `JWT_SECRET` | **at least 64 random characters** (see below) |
| `FRONTEND_URL` | your Vercel URL, e.g. `https://your-app.vercel.app` (no trailing slash) |
| `CORS_ALLOWED_ORIGINS` | the same Vercel URL (comma-separate if you have several) |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | from Google Cloud Console. Until you have them, enter `not-configured` (Render needs a value; Google login simply won't work yet) |
| `OPENAI_API_KEY` | your OpenAI key. Enter `not-configured` to leave the assistant off (it then says it isn't set up) |
| `OPENAI_MODEL` | optional (default `gpt-4o-mini`). Set it if OpenAI retires that model for your account |

Generate a JWT secret in PowerShell:

```powershell
$chars = [char[]]'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'; -join (1..80 | ForEach-Object { Get-Random -InputObject $chars })
```

3. Deploy. When it is live, `https://<your-service>.onrender.com/actuator/health` should return `{"status":"UP"}`.

## 3. Connect the frontend
Set the frontend's `VITE_API_URL` to `https://<your-service>.onrender.com/api` (note the `/api`).

## 4. Google login (optional)
In Google Cloud Console, add `https://<your-service>.onrender.com/login/oauth2/code/google` to the OAuth client's
**Authorized redirect URIs**.

## 5. Password-reset emails
`APP_MAIL_PROVIDER=log` only writes the reset link to the server log. To send real email, set `APP_MAIL_PROVIDER=smtp`
and the `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD` and `APP_MAIL_FROM` variables.

## Old AWS pipeline
`.github/workflows/deploy.yml` still deploys to Elastic Beanstalk on every push to `main`. If you move to Render,
delete or disable that workflow so it doesn't keep failing or deploying a second copy.

## Keeping the free service awake
A free service sleeps after 15 minutes without traffic. `.github/workflows/keep-awake.yml` pings
`/actuator/health` every 10 minutes so the first visitor doesn't wait for it to start. To turn it on, add a repository
variable named `RENDER_HEALTH_URL` (Settings → Secrets and variables → Actions → Variables) set to
`https://<your-service>.onrender.com/actuator/health`. Render's free plan doesn't forbid this, and one always-on service
fits inside the 750 free instance hours a workspace gets each month (a month has at most 744 hours).

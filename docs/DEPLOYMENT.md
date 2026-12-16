# ParchiFlow — Deployment

**ParchiFlow — Kirana Parchi & Loose-Grocery Estimate System**
Creator: Dhruva Bhattacharya

Zero-cost layout: the React SPA on Vercel (Hobby), the Spring Boot API on a Render free Docker web service in Singapore, and PostgreSQL on Neon Free. Neon project `rough-tooth-51155832`, region `aws-ap-southeast-1` (Singapore), **Postgres 18**. Money is `DECIMAL(10,2)`; quantities are `DECIMAL(10,3)`. The UI stays 12-language. The creator card stays in the SPA.

Local runs and the default test suite stay on H2 in PostgreSQL mode. Nothing here replaces that.

## 1. Architecture

| Layer | Service | Build | Artifact |
|---|---|---|---|
| Frontend | Vercel (Hobby) | Node.js 22, `npm run build` in `frontend/` | `frontend/dist` |
| Backend | Render web service (Free, Docker, Singapore) | `backend/Dockerfile`, Java 21, Spring Boot 3.5 | `parchiflow-backend.jar` |
| Database | Neon Postgres 18 (Free, Singapore) | Flyway V1–V11, run from a laptop as the owner role | Schema in `public` |

```
Browser ──HTTPS──▶ Vercel (SPA) ──HTTPS──▶ Render (Spring Boot, prod) ──JDBC/TLS, parchi_app──▶ Neon (direct host)
Laptop ── Flyway as the owner role, direct host, sslmode=verify-full ──▶ Neon
```

The browser never opens a database connection. Do not install the Neon integration on the Vercel project.

**CORS.** `ALLOWED_ORIGIN` is one exact origin (`app.cors.allowed-origin`). It is trimmed and must be `http(s)://host[:port]`. Wildcards, lists, paths, and credentials in the value are rejected at startup. A blank value stops startup. Methods: `GET, POST, PUT, PATCH, DELETE, OPTIONS`. Request headers: `Authorization, Content-Type, X-Parchi-Token, X-XSRF-TOKEN, Idempotency-Key`. The response exposes `X-XSRF-TOKEN`. Preflight cache: 600 seconds. `allowCredentials` is true, and the origin list is that one origin, never `*`. Production value is the Vercel production origin only, for example `https://<project>.vercel.app`. Never `*.vercel.app`. Preview deployment URLs are out of scope.

**JWT.** Access tokens are Bearer HS256 and last 15 minutes (900 seconds). The SPA keeps the access token in memory. The refresh token is the HttpOnly Secure cookie `pf_refresh` (SameSite=None, Path=`/api/auth`, 7 days). Auth calls use `credentials: include`. CSRF on `POST /api/auth/refresh` and `POST /api/auth/logout` checks the Origin and requires `X-XSRF-TOKEN` to match the `XSRF-TOKEN` cookie.

**Client IP.** `RateLimitFilter` keys buckets on `req.getRemoteAddr()`. The prod profile sets Tomcat's `RemoteIpValve` (`server.forward-headers-strategy: native`, `x-forwarded-for`, `x-forwarded-proto`) so the address comes from Render. Do not switch the strategy to `framework`, and do not clear the internal-proxies list. The three `SERVER_*` variables below only override those defaults.

## 2. Environment variables

### Render (backend)

| Variable | Required | Example | Purpose |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Yes | `prod` | Loads `application-prod.yml`. Without it the app can fall back to H2. |
| `DB_URL` | Yes | `jdbc:postgresql://<endpoint>.ap-southeast-1.aws.neon.tech/<dbname>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory&reWriteBatchedInserts=true&ApplicationName=parchi_api&connectTimeout=10&tcpKeepAlive=true` | Direct Neon host (the hostname must not contain `-pooler`). `sslmode=verify-full` checks the certificate and hostname. `sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` uses the JVM trust store (the image has no `~/.postgresql/root.crt`). Prod refuses to start unless the URL starts with `jdbc:postgresql:`, includes `sslmode=verify-full`, and the host is not a pooler. |
| `DB_USER` | Yes | `parchi_app` | Least-privilege runtime role. Not the owner role. |
| `DB_PASSWORD` | Yes | `<parchi-app-password>` | Password for `parchi_app`. Render only. |
| `JWT_SECRET` | Yes | `openssl rand -base64 48` | At least 32 characters and not a placeholder (`changeme`, `secret`, …). Changing it invalidates tokens. |
| `ALLOWED_ORIGIN` | Yes | `https://<project>.vercel.app` | Exact production Vercel origin. No wildcard, no trailing slash. |
| `SPRING_FLYWAY_ENABLED` | Default `false` | `false` | Prod default. Migrations run on a laptop as the owner. |
| `SWAGGER_ENABLED` | Default `false` | `false` | Startup fails if `true` outside the `local` or `dev` profile. |
| `SERVER_FORWARD_HEADERS_STRATEGY` | No | `native` | Optional override. The prod profile already sets `native`. Never `framework`. |
| `SERVER_TOMCAT_REMOTEIP_REMOTE_IP_HEADER` | No | `x-forwarded-for` | Optional override. The prod profile already sets `x-forwarded-for`. |
| `SERVER_TOMCAT_REMOTEIP_PROTOCOL_HEADER` | No | `x-forwarded-proto` | Optional override. The prod profile already sets `x-forwarded-proto`. |
| `PORT` | Set by Render | `10000` | The image binds `${PORT:-8080}`. `application.yml` also reads `PORT`. |

Hikari defaults live in `application-prod.yml` and can be overridden:

| Variable | Default |
|---|---|
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | `3` |
| `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE` | `0` |
| `SPRING_DATASOURCE_HIKARI_IDLE_TIMEOUT` | `60000` |
| `SPRING_DATASOURCE_HIKARI_MAX_LIFETIME` | `240000` |
| `SPRING_DATASOURCE_HIKARI_KEEPALIVE_TIME` | `0` |
| `SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT` | `10000` |

`minimum-idle=0`, a 60-second idle timeout, and keepalive disabled let the pool drain so Neon Free can suspend. Do not raise the pool to fill a minimum.

Optional rate-limit overrides: `AUTH_RATE_LIMIT_PER_MINUTE` (10), `PUBLIC_PARCHI_PER_IP_PER_MINUTE` (20), `PUBLIC_PARCHI_PER_SHOP_PER_MINUTE` (60).

### Vercel (frontend)

| Variable | Scope | Example | Purpose |
|---|---|---|---|
| `VITE_API_BASE_URL` | **Production only** | `https://<backend>.onrender.com` | Baked in at build time by `frontend/src/lib/api.ts`. No trailing slash, no `/api` suffix. Empty in production sends calls to the Vercel origin and they fail. |

No secrets on Vercel. Do not set `JWT_SECRET`, `DB_URL`, `DB_USER`, or `DB_PASSWORD` there. Do not install the Neon to Vercel integration. Leave preview builds without `VITE_API_BASE_URL`. Keep Deployment Protection on for preview deployments so those URLs are not public; they are not added to `ALLOWED_ORIGIN`.

`.env` files are gitignored. `.env.example`, `backend/.env.example`, and `frontend/.env.example` hold placeholders only.

## 3. Database — Neon

Project `rough-tooth-51155832`, Postgres 18, region `aws-ap-southeast-1`, Free plan. Use the **direct** connection string (Connection pooling off). The pooled host contains `-pooler`, and the prod profile refuses that host. Flyway takes session advisory locks, which transaction-mode pooling does not support, and one API instance does not need a pooler. If a later change does point `DB_URL` at the pooler, that URL also needs `prepareThreshold=0`: the pooler does not keep server-side prepared statements. Flyway and `pg_dump` stay on the direct host either way.

`backend/pom.xml` keeps H2 and adds `org.postgresql:postgresql` plus `flyway-database-postgresql`. Spring Boot 3.5.16 manages Flyway 11.7.2, which only declares PostgreSQL through 17. The build sets `flyway.version` to **11.20.3** (last 11.x; declares PostgreSQL 18).

### 3.1 Migrate from a laptop (owner role)

Do this before the first Render deploy and before any deploy that adds a migration. Take a `pg_dump` first (§8). Use the owner role, not `parchi_app`, on the direct host. Do not boot the API for this. `mvn flyway:migrate` applies `src/main/resources/db/migration` and exits. The plugin has `clean` disabled.

```bash
cd backend
mvn -B flyway:migrate \
  -Dflyway.url='jdbc:postgresql://<endpoint>.ap-southeast-1.aws.neon.tech/<dbname>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory&ApplicationName=parchi_migrate' \
  -Dflyway.user='<owner-role>' \
  -Dflyway.password='<owner-password>'
```

Expect `Successfully applied` through version 11, or that the schema is up to date. Versions are recorded in `flyway_schema_history`. V7 is already applied in production. Apply V8–V11 before the API that uses them is deployed. V10 rewrites `ck_po_status` and `ck_shops_lang`. It does not drop `payment_status`, `payment_mode`, or `udhaar_records`.

There is no seed. No Flyway data migration, no `CommandLineRunner`, and no SQL seed file. After the schema is current, create the first shopkeeper with `POST /api/auth/register`, then add rate-card rows through the API.

`V6__perf_indexes.sql` is applied from that exact file. Do not edit or renumber it; Flyway checksums it.

### 3.2 Runtime role `parchi_app`

Run as the owner, on the direct host with `sslmode=verify-full`, after §3.1. There are no default privileges on tables: the grants below cover the tables that exist after V1–V6, and every later migration must grant again. `audit_logs`, `rate_history`, and `udhaar_records` get `SELECT` and `INSERT` only. The role has no access to `flyway_schema_history`.

Application code only `INSERT`s into those three tables (`AuditService`, `RateCardService`, `UdhaarService`).

Do not put a real password in the script or in git. Neon accepts a plaintext password only over TLS. `psql`'s `\password` sends a SCRAM hash, which Neon rejects, so set the password with `ALTER ROLE ... PASSWORD` on that TLS connection and keep `<parchi-app-password>` as a local placeholder.

```sql
CREATE ROLE parchi_app LOGIN
  NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS;
ALTER ROLE parchi_app CONNECTION LIMIT 5;
ALTER ROLE parchi_app PASSWORD '<parchi-app-password>';
ALTER ROLE parchi_app SET statement_timeout = '15s';
ALTER ROLE parchi_app SET lock_timeout = '5s';
ALTER ROLE parchi_app SET idle_in_transaction_session_timeout = '30s';
ALTER ROLE parchi_app SET search_path = public;
ALTER ROLE parchi_app SET TimeZone = 'UTC';
GRANT CONNECT ON DATABASE <dbname> TO parchi_app;
GRANT USAGE ON SCHEMA public TO parchi_app;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM parchi_app;

GRANT SELECT, INSERT, UPDATE, DELETE ON
  users, shops, rate_card_items, parchi_orders, parchi_lines
  TO parchi_app;
GRANT SELECT, INSERT ON audit_logs, rate_history, udhaar_records TO parchi_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO parchi_app;

REVOKE ALL ON flyway_schema_history FROM PUBLIC;
REVOKE ALL ON flyway_schema_history FROM parchi_app;

-- Sequences only. No default privileges on tables.
ALTER DEFAULT PRIVILEGES FOR ROLE <owner-role> IN SCHEMA public
  GRANT USAGE, SELECT ON SEQUENCES TO parchi_app;
```

Check, connected as `parchi_app`: `CREATE TABLE x(i int)`, `UPDATE audit_logs SET event_type = event_type`, and `SELECT * FROM flyway_schema_history` each fail with `permission denied`. `INSERT` into `audit_logs` still succeeds.

There are no default table privileges. After every later migration, grant on the new tables again. Append-only tables get `SELECT` and `INSERT` only.

After V8–V11, still as the owner, grant the two new tables. `upi_id` is a column on `shops`, which already has `UPDATE`. The API inserts, selects, and updates `refresh_tokens` (rotation and revocation). It does not delete those rows. It selects, inserts, and deletes `shop_page_layout` (a save replaces the shop's rows). Re-run the sequence grant so the new identity sequences are usable if default privileges were not already in place.

```sql
GRANT SELECT, INSERT, UPDATE ON refresh_tokens TO parchi_app;
GRANT SELECT, INSERT, DELETE ON shop_page_layout TO parchi_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO parchi_app;
```

Rotate `parchi_app`'s password after setup and if it might have leaked, then update `DB_PASSWORD` on Render.

## 4. Backend — Render

`backend/Dockerfile` is a multi-stage build. Both base images are pinned by digest: `maven:3.9-eclipse-temurin-21`, then `eclipse-temurin:21-jre`, user uid `10001`. The jar is `parchiflow-backend.jar`. JVM flags:

`JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=60 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1 -XX:MaxMetaspaceSize=128m -XX:+ExitOnOutOfMemoryError`.

The process binds `${PORT:-8080}`. `backend/.dockerignore` excludes `target/`, `data/`, `*.mv.db`, `.git`, and `.env*`.

| Setting | Value |
|---|---|
| Runtime | Docker |
| Root directory | `backend` |
| Dockerfile | `backend/Dockerfile` |
| Region | Singapore |
| Instance | Free (512 MB) |
| Health check | `/api/public/health` (no database call) |
| Auto-deploy | Off. GitHub Actions deploys the tested commit (§9). |

Set the §2 variables before the first deploy. `ALLOWED_ORIGIN` can be a temporary exact origin until the Vercel production URL exists; update it and redeploy. Migrate (§3.1) before the first deploy and before any deploy that adds a migration. Render does not migrate. Leave Auto-Deploy Off. On Commit and After CI Checks Pass each start a deploy beside the hook in §9.

## 5. Frontend — Vercel

`frontend/vercel.json` rewrites every path except `/assets/*` to `/index.html`, so a missing hashed file returns 404 instead of the SPA shell. `/p/<shopSlug>` is client-side routing and does fall back to `index.html`.

Headers on every path: `Content-Security-Policy-Report-Only` (`default-src 'none'`, `script-src 'self'`, `style-src 'self'`, `img-src` is `'self' data: https://upload.wikimedia.org`, `connect-src 'self' https://*.onrender.com`, `font-src 'self'`, `frame-ancestors 'none'`, `base-uri 'none'`, `form-action 'none'`), `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy` (camera, microphone, geolocation and payment disabled), and `Cross-Origin-Opener-Policy: same-origin`. The CSP does not mention `vercel.live`. `connect-src` is a wildcard only while the policy is Report-Only. Before it is enforced, `connect-src` must be narrowed to the exact backend origin (for example `https://<backend>.onrender.com`). `/assets/(.*)` is `Cache-Control: public, max-age=31536000, immutable`. Other paths are `Cache-Control: no-cache`. Leave the CSP in Report-Only until the browser console is clean; `style-src` stays `'self'` unless a report shows inline styles.

| Setting | Value |
|---|---|
| Framework | Vite |
| Root directory | `frontend` |
| Node.js | 22 |
| Build | `npm run build` |
| Output | `dist` |
| Production env | `VITE_API_BASE_URL=https://parchiflow-api.onrender.com` only |
| Git deploys of `main` | Off. `frontend/vercel.json` sets `git.deploymentEnabled.main` to false (§9). |
| Deployment Protection | On for previews |

Do not install the Neon integration. After the first production deployment, set Render `ALLOWED_ORIGIN` to that exact origin (for example `https://<project>.vercel.app`) and redeploy the API. A later change to `VITE_API_BASE_URL` needs a new Production build.

Before the CSP is enforced, edit `frontend/vercel.json` so `connect-src` is the exact backend origin and not `https://*.onrender.com`, redeploy the frontend, and confirm the browser reports no violations. Only then rename `Content-Security-Policy-Report-Only` to `Content-Security-Policy`.

## 6. Checks after deploy

```bash
API=https://<backend>.onrender.com
WEB=https://<project>.vercel.app
curl -i "$API/api/public/health"
# 200 {"status":"UP","app":"ParchiFlow","stage":4}
# On Render the body also has "commit": "<40-char SHA of the running deploy>".
# Local and tests omit commit. Do not set RENDER_GIT_COMMIT yourself; Render sets it.
curl -i -X OPTIONS "$API/api/auth/login" \
  -H "Origin: $WEB" -H "Access-Control-Request-Method: POST" \
  -H "Access-Control-Request-Headers: content-type,authorization"
# 200 and Access-Control-Allow-Origin: $WEB
curl -i -X OPTIONS "$API/api/auth/login" \
  -H "Origin: https://example.com" -H "Access-Control-Request-Method: POST"
# no Access-Control-Allow-Origin for that origin
curl -i -X POST "$API/api/auth/register" -H "Content-Type: application/json" -H "Origin: $WEB" \
  -d '{"phone":"98XXXXXXXX","password":"<test-password>","ownerName":"Deploy Check","shopName":"Deploy Check Store"}'
curl -s -o /dev/null -w "%{http_code}\n" "$API/swagger-ui/index.html"
# not 200
curl -s -o /dev/null -w "%{http_code} %{content_type}\n" "$WEB/p/<shopSlug>"
# 200 text/html
curl -sI "$WEB/assets/missing-file.js" | head -n 1
# 404, not the SPA shell
```

Eleven failed logins with a different `X-Forwarded-For` each time must end in `429` on the 11th (spoofed headers must not mint new buckets). Use a non-existent identifier: five wrong passwords for a real account lock it for 15 minutes. As the owner role, `audit_logs.ip_address` for those events should be the client address, not a Render proxy address. From another network, a login inside the limit should still succeed.

In the browser: register and login without CORS errors, the creator card loads, `/p/<shopSlug>` survives refresh, and all 12 languages switch. Check the console for CSP reports before enforcing the policy.

## 7. Rollback

**Render.** Deploys → a previous successful deploy → Rollback. On the Free plan that is limited to the two most recent previous deploys, and a dashboard rollback disables auto-deploy. Auto-deploy is already Off (§9). The next successful run of the Deploy workflow ships the tip of `main` again, which replaces a rollback. Render does not revert env var edits.

**Vercel.** Project → Deployments → the previous production deployment → Promote to Production. That restores the build, including the `VITE_API_BASE_URL` baked into it. Do not promote a preview deployment that was built without the Production variable.

**Neon.** `pg_dump` before migrations (§8). Instant restore on the Free plan covers at most 6 hours and 1 GB of history. Restoring the database does not roll back a backend that already expects the new schema.

**Flyway is forward-only.** Render never migrates. An older API can fail Hibernate validation (`ddl-auto: validate`) against a newer schema. Do not edit an applied migration; add a new version. Prefer a change the previous API can still start against.

## 8. Limits

| Limit | What it means |
|---|---|
| Render free spins down after about 15 minutes idle | First request can take about a minute. Warm `/api/public/health` before a demo. That path does not touch Neon. |
| Render free is about 750 instance-hours per workspace per month, 512 MB, ephemeral disk | One free service. Do not ping it around the clock. JVM flags in the Dockerfile are sized for 512 MB. Data lives in Neon only. |
| Neon Free suspends compute after 5 minutes idle and allows 100 CU-hours, 1 GB storage, 5 GB egress per month | The small Hikari pool is what lets compute sleep. Exhausted CU-hours suspend the database until the next period (SQLSTATE 53000). |
| Neon Free history is at most 6 hours | `pg_dump` (owner role, direct host) before demos and before migrations. |
| One CORS origin | Preview URLs are not allowed. `ALLOWED_ORIGIN` stays on the production Vercel origin. |
| Rate-limit counters are in memory | They reset when the Render instance sleeps or restarts. |

```bash
pg_dump "postgresql://<owner-role>@<endpoint>.ap-southeast-1.aws.neon.tech/<dbname>?sslmode=verify-full" \
  -Fc -f parchiflow.dump
```

Provider limits were checked against Render, Neon, and Vercel documentation on 14 December 2026 and can change.

## 9. Continuous delivery

Pushes to `main` run the CI workflow (H2 tests, Postgres 18 tests, frontend build). When that run succeeds, the Deploy workflow deploys that commit to Render and to Vercel production, then smoke-checks both. Pull requests run CI only. Vercel still builds a preview of the pull-request branch through its Git integration.

Deploy runs one at a time (`concurrency` group `production-deploy`, `cancel-in-progress: false`). A newer commit already on `main` causes the older run to skip rather than roll production back. Actions → Deploy → Run workflow, on `main`, is the manual path: it re-runs the test suite, then deploys. Any other branch fails that workflow and does not deploy.

### Why it is split this way

- **Render is a deploy hook, and Auto-Deploy is Off.** After CI Checks Pass treats a skipped check as passed, and a smoke-check job in the same check suite is still running while Render is deciding. The hook deploys the SHA CI tested (`ref` on the hook URL). Render turns Auto-Deploy off when a deploy hook deploys a specific commit; set it to Off yourself before the first run so the git push does not start a second deploy.
- **Vercel production is the CLI. Previews stay on Git.** `git.deploymentEnabled.main` is `false`, so a push to `main` does not start a Git production deployment. Other branches still do. Unspecified branches default to enabled, and a pull request deploys its head branch, not `main`. The CLI builds with the Production environment variables already on the Vercel project. `VITE_API_BASE_URL` is not copied to GitHub.
- **The deploy workflow is the file on `main`.** `workflow_run` uses that file, so a pull request cannot change the deploy steps or read the production environment's secrets.
- **Smoke checks wait until the new process is serving.** Render keeps the previous instance up until the new one is healthy, so HTTP 200 can be the old build. `/api/public/health` adds `commit` from `RENDER_GIT_COMMIT`. Deploy polls for up to 20 minutes for `status` `UP` and that commit. That budget is the Docker build plus a free-instance cold start (about 1–2 minutes once the process is starting). The frontend poll waits until `GET /` returns 200 and the HTML contains `ParchiFlow`.

Application runtime secrets stay on Render. Do not put `JWT_SECRET`, `DB_URL`, `DB_USER`, or `DB_PASSWORD` in GitHub or on Vercel.

### Before the first production run

Do this before merging the workflow, or the merge commit is deployed by the host and again by Actions.

1. GitHub → Settings → Environments → New environment → name it `production`. Do not add required reviewers. A reviewer pauses the deploy until a person approves it.
2. On that environment, add the four secrets below. Environment secrets are the ones the Deploy jobs see (`environment: production`).
3. Render → `parchiflow-api` → Settings → Build & Deploy → Auto-Deploy → **Off**.
4. Leave the Vercel Git connection in place. Production deploys of `main` stop because of `frontend/vercel.json`, which is on the commit you merge. Do not add a Vercel deploy hook for `main`.

| GitHub secret | What to store |
|---|---|
| `RENDER_DEPLOY_HOOK_URL` | Render → `parchiflow-api` (`srv-dcgdhps9v7es7396hcag`) → Settings → Deploy → Deploy Hook. The URL only. Do not append `ref`; the workflow does. If you regenerate the hook, update this secret. |
| `VERCEL_TOKEN` | Vercel → Account Settings → Tokens. A token that can deploy the `parchiflow` project. If the token form can limit scope to that project, use that limit. |
| `VERCEL_ORG_ID` | `team_1i8WjLlm46s1S0ih7lEg7843` |
| `VERCEL_PROJECT_ID` | `prj_JPZ6y7vZF5MCzXHblsKPpPWzjTzw` |

`VERCEL_ORG_ID` and `VERCEL_PROJECT_ID` identify the team and the project. They are stored as secrets so the workflow does not hard-code them. They are not application secrets.

| Dashboard | Set it to |
|---|---|
| Render Auto-Deploy | **Off**. Not On Commit. Not After CI Checks Pass. |
| Render health check | `/api/public/health` (unchanged). |
| Render env vars | Unchanged. The workflow does not set them. |
| Vercel Git | Stays connected, so pull requests keep preview deployments. |
| Vercel production branch | `main`. |
| Vercel `VITE_API_BASE_URL` | Production only. `https://parchiflow-api.onrender.com`. Not a GitHub secret. |
| Vercel Deployment Protection | On for Preview. Production stays public so the smoke check can request `/`. |

The Deploy workflow's permissions are `contents: read`. It does not request an OIDC token. Vercel CLI `69.2.0` is installed in the job and reads `VERCEL_TOKEN` from the environment; the workflow does not pass `--token`. The commands run at the repository root so the project's Root Directory (`frontend`) from `vercel pull` is applied once. `vercel build --prod` then `vercel deploy --prebuilt --prod` uploads that build. There is no second production build from Git.

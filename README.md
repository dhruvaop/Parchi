# ParchiFlow

Fast digital parchi for kirana shops: a daily rate card, a customer slip in twelve Indian languages, weigh-in reconciliation, and a finalised itemised slip. Payment happens outside the app.

[![CI](https://github.com/dhruvaop/Parchi/actions/workflows/ci.yml/badge.svg)](https://github.com/dhruvaop/Parchi/actions/workflows/ci.yml)
[![Deploy](https://github.com/dhruvaop/Parchi/actions/workflows/deploy.yml/badge.svg)](https://github.com/dhruvaop/Parchi/actions/workflows/deploy.yml)

**Live:** [parchiflow-virid.vercel.app](https://parchiflow-virid.vercel.app) · [API health](https://parchiflow-api.onrender.com/api/public/health)

## What it is

A parchi is the slip a kirana counter writes for loose goods. ParchiFlow is that slip as a small web app. The shopkeeper keeps today's rates. A customer opens `/p/<shopSlug>` with no account, or signs in and later opens `/my`. The counter weighs the goods and finalises the slip. The customer pays the shop in cash or on the shop's UPI, which can be shown on the slip. ParchiFlow does not record that payment.

The twelve UI languages are English, Hindi, Bengali, Gujarati, Marathi, Tamil, Telugu, Kannada, Malayalam, Punjabi, Odia, and Assamese. Parsing is a deterministic dictionary, not a model call.

## Features

- Shopkeeper registration and login. Access token stays in memory for 900 seconds. Refresh token is an HttpOnly Secure cookie on `/api/auth`, rotated on every refresh, revoked on logout.
- Customer accounts (phone and password, role `CUSTOMER`) and a My parchis page. Guest submit and guest-token tracking still work with no account.
- Rate card for `KG`, `G`, `L`, `ML`, `PCS`, and `PKT`, with soft delete and append-only rate history.
- Public customer parchi at `/p/<shopSlug>`. Optional display-only shop UPI id. Arranged shop page at `/s/<shopSlug>`.
- Shorthand parser (deterministic, no model). Lifecycle ends at `FINALIZED`. Cancel is allowed before that. A stale version or an edit after finalizing returns 409. Soft delete is refused after finalizing.
- Daily summary at `GET /api/insights?windowDays=7`.
- Product photos come from a static Wikimedia map in the frontend. They are not stored in the database.

`payment_status`, `payment_mode`, and `udhaar_records` remain in the database so existing rows are not destroyed. The API and UI do not use them.

## Architecture

```mermaid
flowchart LR
  browser[Browser]
  web[Vercel frontend]
  api[Render Spring Boot API]
  db[Neon Postgres 18 Singapore]
  browser --> web
  web -->|HTTPS| api
  api -->|JDBC TLS, role parchi_app| db
```

The browser talks only to the SPA and the API. Flyway migrations run from a laptop as the database owner. The API uses the least-privilege role `parchi_app`. Region is Singapore (`aws-ap-southeast-1`) for both Render and Neon. Postgres is 18.

## Tech stack

| | |
|---|---|
| Frontend | React 18, Vite 8, TypeScript, Tailwind CSS 4, Node 22 |
| Backend | Java 21, Spring Boot 3.5.16, Spring Security, Flyway 11.20.3, Maven |
| Local data | H2 in PostgreSQL mode |
| CI and production data | PostgreSQL 18 |
| Hosts | Vercel (SPA), Render (Docker API), Neon (database) |

## Repository

```
backend/     Spring Boot API, Dockerfile, Flyway V1–V6
frontend/    React SPA
docs/        DEPLOYMENT.md and design notes
.github/     CI and the production deploy workflow
```

## Local development

Java 21 or newer, Maven 3.9 or newer, and Node 22 (Vite also accepts Node 20.19 or newer). Postgres is optional.

### Environment

Copy the example and set `JWT_SECRET` to at least 32 random characters. The process refuses a blank, short, or placeholder secret, and it refuses `ALLOWED_ORIGIN=*`.

```bash
cp .env.example .env
sed -i "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -base64 48)|" .env
```

Names only. Values stay in `.env`, which is gitignored. The committed examples are `backend/.env.example` and `frontend/.env.example`.

| Name | Where |
|---|---|
| `JWT_SECRET` | Backend. Required outside tests. |
| `ALLOWED_ORIGIN` | Backend. One exact origin. Local default is the Vite origin. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Backend. Unset or the H2 URL in `.env.example` for local development. |
| `SWAGGER_ENABLED` | Backend. Off unless `SPRING_PROFILES_ACTIVE` is `local` or `dev`. |
| `AUTH_RATE_LIMIT_PER_MINUTE` | Backend. |
| `PUBLIC_PARCHI_PER_IP_PER_MINUTE`, `PUBLIC_PARCHI_PER_SHOP_PER_MINUTE` | Backend. |
| `VITE_API_BASE_URL` | Frontend. Leave empty locally so Vite proxies `/api`. |

Production names (`SPRING_PROFILES_ACTIVE`, `SPRING_FLYWAY_ENABLED`, and the pool settings) are in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

### Backend

From `backend/`, with the repo-root `.env` loaded (Spring does not read `.env` itself):

```bash
cd backend
set -a; source ../.env; set +a
mvn spring-boot:run
```

Health check: `curl -i http://localhost:8080/api/public/health` returns 200 and `{"status":"UP","app":"ParchiFlow","stage":4}`. Local responses have no `commit` field. Packaged run: `mvn package` then `java -jar target/parchiflow-backend.jar`.

### Frontend

```bash
cd frontend
npm ci
npm run dev
```

The dev server is `http://localhost:5173` and proxies `/api` to `http://localhost:8080`. `npm run build` is `tsc -b` and `vite build`.

### Optional local Postgres

H2 is the default. For Postgres 18, start a server yourself and set `DB_URL`, `DB_USER`, and `DB_PASSWORD` to it. Leave `SPRING_PROFILES_ACTIVE` unset: the `prod` profile requires `sslmode=verify-full` and does not run Flyway. The default profile runs Flyway on startup (V1–V6). CI's Postgres service in `.github/workflows/ci.yml` is the same major version.

## Testing

Backend, H2 (does not read `DB_URL`):

```bash
cd backend && mvn test
```

The same suite against Postgres uses `TEST_DB_URL`, `TEST_DB_USER`, and `TEST_DB_PASSWORD` only. CI sets those for Postgres 18. Exported production `DB_*` values are ignored by the test profile.

Frontend CI runs Vitest, then the production build:

```bash
cd frontend && npm ci && npm test && npm run build
```

`mvn test` includes the multilingual parser corpus, auth and refresh-cookie rotation, rate card, public parchi, reconciliation, insights, customer IDOR checks, CORS, JWT, rate limits, and the 16 KB body cap.

## CI/CD

Every pull request and every push to `main` runs `.github/workflows/ci.yml`: backend tests on H2, backend tests on Postgres 18, and the frontend build. Actions are pinned by commit SHA. Workflow permissions are `contents: read`.

A successful CI run on a push to `main` starts `.github/workflows/deploy.yml`. That workflow deploys the API with a Render deploy hook and the frontend with the Vercel CLI, then waits until the API health check reports `UP` for that commit and the site `/` returns 200. Pull requests do not deploy production. They still get a Vercel preview from the Git integration. `frontend/vercel.json` turns off Git deployments of `main` so production is not deployed twice.

The Deploy jobs use the GitHub environment `production` and do not overlap (`concurrency`, `cancel-in-progress: false`). Actions → Deploy → Run workflow on `main` re-runs the tests and deploys if you need a manual run.

GitHub secrets for that environment: `RENDER_DEPLOY_HOOK_URL`, `VERCEL_TOKEN`, `VERCEL_ORG_ID`, `VERCEL_PROJECT_ID`. The dashboard toggles (Render Auto-Deploy Off, Vercel Git left connected) and the exact values to copy are in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md). Runtime secrets stay on Render.

## Security

- Database role `parchi_app` is not the owner. It can change shop data, and it can only insert into `audit_logs`, `rate_history`, and `udhaar_records`. It cannot read `flyway_schema_history`.
- CORS allows one exact origin. `*` is rejected at startup. Credentials are not allowed. The token is a Bearer header, held in memory.
- Auth and public parchi routes are rate-limited per remote address. Forwarded-header spoofing does not mint new buckets.
- The API sends an enforcing `Content-Security-Policy` of `default-src 'none'`. The SPA sends an enforcing `Content-Security-Policy` with `img-src 'self' data: https://upload.wikimedia.org` and `connect-src` limited to `https://parchiflow-api.onrender.com`. `style-src` allows the Radix scroll-lock hash, and style attributes used by the shop-page drag handle are allowed with `style-src-attr 'unsafe-inline'`.
- No database or JWT secret is shipped to the browser. `VITE_API_BASE_URL` is the public API origin, baked in at build time.

## Languages

UI strings: `frontend/src/i18n/messages.json` (one object per language, same keys). Parser dictionary: `backend/src/main/resources/parser/multilang_dictionary.json`. The product name and the name Dhruva Bhattacharya are not translated.

## Roadmap

Deliberately out of this cut: payment collection, udhaar, WhatsApp sending, email notifications, and model-based parsing. The SPA image policy allows `https://upload.wikimedia.org` only. This README is the current Phase 1 description. Older specification files are not kept in the repository.

## Creator

Created by Dhruva Bhattacharya

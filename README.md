# ParchiFlow (local simulation)

Fast digital *parchi* (shopping slip) for kirana shops — Daily Rate Card → Customer/Shopkeeper Parchi (Hinglish shorthand) → Weigh-In (Estimate → Final) → 1-tap `wa.me` share → simple Udhaar.

**Creator:** Dhruva Bhattacharya — https://github.com/dhruvaop
**Deadline:** 28 December 2026 (lean MVP scope-lock). **Current stage:** 4 — final Stage 4 MVP: auth & shop setup, rate card, public customer parchi, 12-language deterministic shorthand parser, parchi queue + weigh-in reconciliation, UTF-8 `wa.me` share and simple udhaar.

```
parchiflow-local/
├── backend/    Spring Boot 3.5 · Java 21 · Maven · Flyway · JdbcTemplate · H2 locally, PostgreSQL in production
├── frontend/   React 18 · Vite · TypeScript · Tailwind v4 · shadcn/ui (Radix) · 12-language i18n shell
├── docs/DEPLOYMENT.md
├── .env.example
└── README.md
```

## Prerequisites
Java 21+, Maven 3.9+, Node 22 (Vite also accepts Node 20.19+). Local runs and `mvn test` use H2 in PostgreSQL mode. Postgres is not required on a laptop; CI also runs the same backend tests against PostgreSQL 18.

## 1. Configure env (never commit `.env`)
```bash
cp .env.example .env
# put a real random secret (>= 32 chars) in JWT_SECRET:
sed -i "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -base64 48)|" .env
```
The backend **refuses to start** if `JWT_SECRET` is blank, < 32 chars, or a placeholder, or if `ALLOWED_ORIGIN` is `*`.

## 2. Backend (http://localhost:8080)
```bash
cd backend
set -a; source ../.env; set +a        # Spring does not read .env by itself
mvn spring-boot:run
# or: mvn package && java -jar target/parchiflow-backend.jar
curl -i http://localhost:8080/api/public/health   # {"status":"UP","app":"ParchiFlow","stage":4}
```
Tests (all stages: Flyway V1–V6, security headers, CORS, JWT, rate limits, 16 KB cap, rate card, public parchi, 98-case multilingual parser corpus, reconcile, udhaar, wa.me):
```bash
cd backend && mvn test
```
`mvn test` uses in-memory H2. The test profile reads `TEST_DB_URL` / `TEST_DB_USER` / `TEST_DB_PASSWORD` only, so exported production `DB_URL` credentials are ignored. CI sets those `TEST_DB_*` variables for PostgreSQL 18.
Swagger UI is **off** by default; enable locally with `SPRING_PROFILES_ACTIVE=local SWAGGER_ENABLED=true` → `/swagger-ui/index.html` (startup fails if it is enabled without the `local`/`dev` profile).

## 3. Frontend (http://localhost:5173)
```bash
cd frontend
npm install
npm run dev            # /api is proxied to http://localhost:8080
npm run build          # typecheck + production build
npm audit --audit-level=high
```

## Stage 1 API (solo SHOPKEEPER)
| Method & path | Auth | Notes |
|---|---|---|
| `POST /api/auth/register` | public | `phone` (10-digit IN mobile) or `email`, `password` ≥ 8 (BCrypt cost 12), `ownerName`, `shopName`, optional `shopSlug`, `whatsappPhone` → `201 {accessToken, expiresInSeconds, user, shop}` |
| `POST /api/auth/login` | public | `identifier` (phone/email) + `password`; uniform `401`; 5 failures ⇒ 15-min lock |
| `GET/PUT /api/shop/me` | Bearer | own shop only (identity = JWT `sub` → DB; no `{shopId}` in the path/body) |

Register/login are limited to 10 requests/min/IP each (`AUTH_RATE_LIMIT_PER_MINUTE`) → `429` + `Retry-After`.
The frontend keeps the JWT **in memory only** (reload = signed out; no refresh token in the MVP).

## Stage 2 API (rate card + public customer parchi)
| Method & path | Auth | Notes |
|---|---|---|
| `GET/POST /api/rate-card`, `PUT/DELETE /api/rate-card/{id}` | Bearer (`SHOPKEEPER`) | scoped by `shop_id` from the DB principal; foreign ids → `404`; `DELETE` = soft delete (`active=false`); rate changes append to `rate_history`; units `KG,G,L,ML,PCS,PKT`; duplicate name → `409` |
| `GET /api/public/shops/{slug}` | public | shop metadata + active items; unknown slug → `404` |
| `POST /api/public/shops/{slug}/parchis` | public | max 50 lines, server-side BigDecimal `HALF_UP` pricing; `201` returns `guestToken` **once**; 20/min/IP + 60/min/shop → `429` + `Retry-After` |
| `GET /api/public/parchis/{id}` | public + `X-Parchi-Token` | missing/wrong token or unknown id → uniform `404` |

- All JSON bodies are capped at **16 KB** (`413` in the standard error envelope, enforced before controller parsing, also for chunked bodies).
- Guest token = 256-bit `SecureRandom`, URL-safe; only its SHA-256 hex is stored (`parchi_orders.guest_token_hash`); compared with `MessageDigest.isEqual`; never logged.
- Rate limits key on the remote address only (`X-Forwarded-For` is ignored); in-memory, single node.
- Audit events added: `RATE_ITEM_CREATED`, `RATE_ITEM_UPDATED`, `RATE_ITEM_DELETED`, `PARCHI_SUBMITTED` (no PII/tokens).
- Frontend: Rate Card tab on the dashboard (with copyable `/p/<shopSlug>` link) and the zero-login customer builder at `/p/:shopSlug` (client-side pathname routing; the dev server and any static host must fall back to `index.html`). 12 UI languages (196 keys each, `frontend/src/i18n/messages.json`). The guest token lives in component memory only.

## Stage 3 + 4 API (parser, parchi queue, weigh-in, wa.me, udhaar)
| Method & path | Auth | Notes |
|---|---|---|
| `POST /api/public/shops/{slug}/parchis/parse` | public | `{rawText}` ≤ 2000 chars; deterministic 12-language parser (no AI); 20/min/IP + 60/min/shop (own buckets) |
| `POST /api/parchis/parse` | `SHOPKEEPER` | same parser against the caller's own rate card |
| `GET /api/parchis?status=&page=&size=` · `GET /api/parchis/{id}` · `POST /api/parchis` | `SHOPKEEPER` | queue (newest first), detail with `shareText` + `whatsappShareUrl`, walk-in/quick-bill (origin `SHOP`) |
| `PUT /api/parchis/{id}/reconcile` | `SHOPKEEPER` | `{version, finalize?, paymentMode?, lines:[{lineId, actualQty, actualUnit, lineStatus, overrideUnitRate?, substitutedItemId?, substitutionNote?}]}`; stale `version` or edits after finalization → `409`; missing rate on finalize → `422` |
| `GET /api/udhaar` · `POST /api/udhaar` · `PATCH /api/udhaar/{id}/settle` | `SHOPKEEPER` | append-only ledger; server-computed `balance_after`; over-settlement → `422`; limit (`udhaar_default_limit`) → `422` unless `overrideLimit` |

- Parser dictionary: `backend/src/main/resources/parser/multilang_dictionary.json` (digits for 9 Indic scripts, fractions/modifiers, units, budget regexes, 60 staples / 1,485 aliases). NFC → control-char strip → wa.me unwrap → digit folding → split → budget → longest alias n-gram → quantity/unit.
- `wa.me` links use `UriUtils.encode(text, UTF_8)` (RFC 3986: `%20`, `%0A`, `+`→`%2B`), text capped at 1,500 chars on a line boundary, phone path digits-only (`91` + valid 10-digit mobile) or omitted. The frontend only uses the server URL after checking it decodes to the plain `shareText`; otherwise it rebuilds with `encodeURIComponent`.
- Money `DECIMAL(10,2)`, quantities `DECIMAL(10,3)`, `HALF_UP`, one rounding per line; `unit_rate_snapshot` (+ `rate_unit_snapshot`, V5) is frozen at submission and only replaced for `SUBSTITUTED` lines or a first-time `overrideUnitRate` on a missing-rate line.
- Audit: `PARCHI_RECONCILED`, `PARCHI_FINALIZED`, `UDHAAR_DEBIT`, `UDHAAR_SETTLED`.

## Security baseline (Stage 0–4)
- Secrets only via env / gitignored `.env`; fail-fast startup validation.
- Stateless sessions, no cookies; CSRF disabled **deliberately** (Bearer-only MVP); exact-origin CORS (no `*`, no credentials).
- Headers: `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, strict CSP, `Cache-Control: no-store`.
- Public routes are exact: `GET /api/public/health`, `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/public/shops/{slug}`, `POST /api/public/shops/{slug}/parchis`, `POST /api/public/shops/{slug}/parchis/parse`, `GET /api/public/parchis/{id}`. Every other `/api/**` needs a Bearer JWT (HS256 pinned; `exp` required; `role` allowlist `SHOPKEEPER`; numeric `sub`; user + shop re-read from the DB); everything non-`/api` is denied.
- `audit_logs` (append-only; insert-only service) records `AUTH_REGISTER`, `AUTH_LOGIN_SUCCESS`, `AUTH_LOGIN_FAILED`, `AUTH_LOCKOUT`, `SHOP_UPDATED`.
- `spring.flyway.clean-disabled=true`; `ALLOWED_ORIGIN` is trimmed and must be a bare `http(s)://host[:port]` (one origin; `*.vercel.app` is rejected).
- Errors are `{timestamp,status,error,message,path}` — no stack traces. Unknown JSON fields are rejected.
- Flyway owns the schema (`ddl-auto: validate`), migrations `V1`–`V6`. `shop_slug` is the public key; guest tokens are stored hash-only.
- `AI_ENABLED=false` by default.
- Production (`SPRING_PROFILES_ACTIVE=prod`) requires a `jdbc:postgresql:` `DB_URL`, disables Flyway unless `SPRING_FLYWAY_ENABLED=true`, and leaves Swagger off. There is no seed migration or startup loader: after migrate, create the first shopkeeper with `POST /api/auth/register`.

## Production
Neon Postgres **18** in Singapore (`aws-ap-southeast-1`, project `rough-tooth-51155832`, direct host, `sslmode=verify-full`, runtime role `parchi_app`), the API on Render, the SPA on Vercel. H2 stays the local and default test database. Env vars, the laptop migration, the `parchi_app` grants, and Vercel settings: [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

# ParchiFlow (local simulation)

Fast digital *parchi* (shopping slip) for kirana shops — Daily Rate Card → Customer/Shopkeeper Parchi (Hinglish shorthand) → Weigh-In (Estimate → Final) → 1-tap `wa.me` share → simple Udhaar.

**Creator:** Dhruva Bhattacharya — https://github.com/dhruvaop
**Deadline:** 28 December 2026 (lean MVP scope-lock). **Current stage:** 1 (Auth & Shop Setup on top of the Stage 0 security baseline).

```
parchiflow-local/
├── backend/    Spring Boot 3.5 · Java 21 · Maven · Flyway · H2 (PostgreSQL mode) · Spring Security (stateless Bearer JWT)
├── frontend/   React 18 · Vite · TypeScript · Tailwind v4 · shadcn/ui (Radix) · 12-language i18n shell
├── .env.example
└── README.md
```

## Prerequisites
Java 21+, Maven 3.9+, Node 20+ / npm 10+. (No Docker or Postgres needed — H2 runs in-process.)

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
# or: mvn package && java -jar target/parchiflow-backend-0.0.1-SNAPSHOT.jar
curl -i http://localhost:8080/api/public/health   # {"status":"UP","app":"ParchiFlow","stage":0}
```
Tests (Flyway V1 + security headers + CORS + JWT + error shape + fail-fast config):
```bash
cd backend && mvn test
```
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

## Security baseline (Stage 0 + 1)
- Secrets only via env / gitignored `.env`; fail-fast startup validation.
- Stateless sessions, no cookies; CSRF disabled **deliberately** (Bearer-only MVP); exact-origin CORS (no `*`, no credentials).
- Headers: `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, strict CSP, `Cache-Control: no-store`.
- Public routes are exact: `GET /api/public/health`, `POST /api/auth/register`, `POST /api/auth/login`. Every other `/api/**` needs a Bearer JWT (HS256 pinned; `exp` required; `role` allowlist `SHOPKEEPER`; numeric `sub`; user + shop re-read from the DB); everything non-`/api` is denied.
- `audit_logs` (append-only; insert-only service) records `AUTH_REGISTER`, `AUTH_LOGIN_SUCCESS`, `AUTH_LOGIN_FAILED`, `AUTH_LOCKOUT`, `SHOP_UPDATED`.
- `spring.flyway.clean-disabled=true`; `ALLOWED_ORIGIN` is trimmed and must be a bare `http(s)://host[:port]`.
- Errors are `{timestamp,status,error,message,path}` — no stack traces. Unknown JSON fields are rejected.
- Flyway owns the schema (`ddl-auto: validate`). `shop_slug` is the public key; guest tokens are stored hash-only.
- `AI_ENABLED=false` by default.

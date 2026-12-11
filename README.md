# ParchiFlow (local simulation)

Fast digital *parchi* (shopping slip) for kirana shops — Daily Rate Card → Customer/Shopkeeper Parchi (Hinglish shorthand) → Weigh-In (Estimate → Final) → 1-tap `wa.me` share → simple Udhaar.

**Creator:** Dhruva Bhattacharya — https://github.com/dhruvaop
**Deadline:** 28 December 2026 (lean MVP scope-lock). **Current stage:** 0 (scaffold + security baseline).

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
Swagger UI is **off** by default; enable locally with `SWAGGER_ENABLED=true` → `/swagger-ui/index.html`.

## 3. Frontend (http://localhost:5173)
```bash
cd frontend
npm install
npm run dev            # /api is proxied to http://localhost:8080
npm run build          # typecheck + production build
npm audit --audit-level=high
```

## Stage 0 security baseline
- Secrets only via env / gitignored `.env`; fail-fast startup validation.
- Stateless sessions, no cookies; CSRF disabled **deliberately** (Bearer-only MVP); exact-origin CORS (no `*`, no credentials).
- Headers: `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, strict CSP, `Cache-Control: no-store`.
- Only `/api/public/**` and `/api/auth/**` are public; every other `/api/**` needs a Bearer JWT (HS256 pinned; `alg=none` rejected); everything non-`/api` is denied.
- Errors are `{timestamp,status,error,message,path}` — no stack traces. Unknown JSON fields are rejected.
- Flyway owns the schema (`ddl-auto: validate`). `shop_slug` is the public key; guest tokens are stored hash-only.
- `AI_ENABLED=false` by default.

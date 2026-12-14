# ParchiFlow — Lean E2E Multi-Language Verification Plan & Runnable Scripts

**Scope Lock:** Hard Deadline **28 December 2026** · Lean MVP only (Core Flows 1–3 + Essential Security Smoke Checks)  
**Stack:** React 18 / Vite (`http://localhost:5173`) + Java 21 / Spring Boot 3.5 (`http://localhost:8080`) + H2 locally / PostgreSQL 18 in CI and on Neon (`DECIMAL(10,2)` money, `DECIMAL(10,3)` quantities). Production hosting (Vercel, Render, Neon Singapore) is `docs/DEPLOYMENT.md`.  
**Browser Matrix (Lean MVP):** Playwright Chromium — Desktop (`1280×800`) and Mobile (`390×844`)

---

## 1. Pre-Flight Environment Setup

```bash
# 1. Start Backend (http://localhost:8080) — H2, from the repo root
cd backend
set -a; source ../.env; set +a
mvn spring-boot:run &
curl -sf http://localhost:8080/api/public/health   # Expect: {"status":"UP","app":"ParchiFlow",...}

# 2. Start Frontend (http://localhost:5173, proxies /api -> :8080), from the repo root
cd ../frontend
npm run dev &
```

---

## 2. End-to-End Verification Checklist

### Flow 1 — Shopkeeper Registration, Shop Setup & Daily Rate Card
- [ ] **Register Shopkeeper A** via `/api/auth/register` (or UI `/register`), receive stateless HS256 Bearer JWT; confirm no session cookie is set.
- [ ] **Create/Configure Shop** with unique `shopSlug` (e.g., `sharma-kirana`), shop display name, and default phone for `wa.me`.
- [ ] **Seed Daily Rate Card** with exact `DECIMAL(10,2)` prices:
  - `Atta` (loose, `kg`): `₹42.00`
  - `Sugar` (loose, `kg`): `₹46.50`
  - `Mustard Oil` (loose/pouch, `L`): `₹160.00`
  - `Potato` (loose, `kg`): `₹30.00`
  - `Milk` (packet, `unit`): `₹28.00`
- [ ] Reload Shopkeeper dashboard and verify all 5 items and `DECIMAL(10,2)` prices persist from SQL.

### Flow 2 — Zero-Login Customer Multi-Language Parchi (`/p/:shopSlug`)
- [ ] Open `/p/sharma-kirana` in a **clean browser context** (no `Authorization` header, no cookies, no `localStorage` token).
- [ ] **Switch UI Language** across all 5 target modes and verify visible chrome/labels update without reload or layout overflow:
  - English (`en`)
  - Hindi (`hi` — हिन्दी)
  - Bengali (`bn` — বাংলা)
  - Tamil (`ta` — தமிழ்)
  - Hinglish (`hinglish`)
- [ ] **Enter Multi-Script & Hinglish Parchi Lines** (native Unicode numerals, fractions, and rupee-budget shorthand):
  1. `आधा किलो आटा` → parses as `Atta`, `0.500 kg` @ `₹42.00/kg` = `₹21.00`
  2. `৫০০ গ্রাম চিনি` → parses as `Sugar`, `0.500 kg` @ `₹46.50/kg` = `₹23.25`
  3. `₹50 ka tel` → parses as `Mustard Oil`, budget `₹50.00` (~`0.313 L` @ `₹160.00/L`)
  4. `அரை கிலோ சர்க்கரை` → parses as `Sugar`, `0.500 kg` @ `₹46.50/kg` = `₹23.25`
- [ ] Verify **instant live estimate** sums to `₹117.50` (`21.00 + 23.25 + 50.00 + 23.25`) with exact 2-decimal formatting.
- [ ] Submit parchi (with customer name/phone) → assert confirmation state and reference ID returned.

### Flow 3 — Shopkeeper Weigh-In Reconciliation, `wa.me` UTF-8 Link & Simple Udhaar
- [ ] Log in as Shopkeeper A → open incoming parchi queue → select submitted customer parchi.
- [ ] **Weigh-In Reconciliation (Over-Pour):** Update `Atta` actual weight from `0.500 kg` to `0.540 kg`.
  - Verify `Atta` line recalculates to exact `DECIMAL(10,2)`: `0.540 × 42.00 = ₹22.68` (no floating-point artifacts like `22.680000000000003`).
  - Verify revised grand total equals `₹119.18` (`22.68 + 23.25 + 50.00 + 23.25`), or exact rupee round-off if shop round-off is enabled, with round-off delta shown explicitly.
- [ ] **Finalize Bill** → verify status locks to `FINALIZED` and survives page reload.
- [ ] **Verify `wa.me` Link (No External Navigation):**
  - Inspect generated `https://wa.me/<phone>?text=...` href (or intercepted popup URL).
  - Decode `text` via `decodeURIComponent`; assert valid UTF-8 preservation of `₹`, shop name, actual weighed `0.540 kg`, native/item names, and exact final total (`119.18`).
- [ ] **Simple Udhaar Flow:**
  - Record finalized bill (`₹119.18`) to customer's Udhaar ledger → verify customer outstanding balance increments by `₹119.18`.
  - Click **Mark Settled / Paid** → verify balance drops to `₹0.00`, entry shows `SETTLED`/`PAID`, and persists after reload.

### Flow 4 — Negative Security Smoke Checks
- [ ] **Cross-Shop IDOR Blocked:** Register Shopkeeper B (`patel-mart`). Using Shopkeeper B's Bearer JWT, attempt `GET` / `PUT` / `PATCH` / `DELETE` against Shopkeeper A's rate card item ID, incoming parchi ID, and Udhaar entry ID → assert `403 Forbidden` or `404 Not Found` (never `200`) and verify Shop A's SQL data is unchanged.
- [ ] **XSS Neutralization:** Submit a customer parchi with customer name `<img src=x onerror="window.__xss=1">` and note `<script>window.__xss=2</script>`. Open in Shopkeeper UI → assert `window.__xss === undefined`, zero `dialog` events fired, and literal payload text is safely escaped in DOM (`textContent`, never raw HTML).
- [ ] **Rate-Limit `429 Too Many Requests`:** Send burst requests exceeding the configured bucket to `/api/public/shops/sharma-kirana/parchis` (or `/api/auth/login`) → assert HTTP `429` returned cleanly with standard `{timestamp, status, error, message, path}` JSON body (no stack trace).

---

## 3. Runnable `curl` API E2E & Security Smoke Script

Save as `e2e/api-smoke.sh` and run with `bash e2e/api-smoke.sh` (requires `curl`, `jq`). Update endpoint variables at the top if final controller paths differ slightly.

```bash
#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
RUN_ID="$(date +%s)"

# Configurable API paths (align with final Spring Boot controllers)
AUTH_REGISTER="/api/auth/register"
RATE_CARD_PATH="/api/shop/rate-card"
PUBLIC_SHOP_PATH="/api/public/shops"
PARCHI_PATH="/api/shop/parchis"
UDHAAR_PATH="/api/shop/udhaar"

pass() { echo "✅ PASS: $1"; }
fail() { echo "❌ FAIL: $1"; exit 1; }

echo "=== 0. Health Check ==="
curl -sf "$BASE_URL/api/public/health" | jq -e '.status == "UP"' >/dev/null \
  && pass "Backend health UP" || fail "Backend health check failed"

echo "=== 1. Register Shopkeeper A & Seed Daily Rate Card ==="
SHOP_A_SLUG="sharma-kirana-${RUN_ID}"
TOKEN_A=$(curl -sf -X POST "$BASE_URL$AUTH_REGISTER" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Ramesh Sharma\",\"phone\":\"9876543210\",\"password\":\"TestPass#2026\",\"shopName\":\"Sharma Kirana\",\"shopSlug\":\"$SHOP_A_SLUG\"}" \
  | jq -r '.token // .accessToken')
[[ -n "$TOKEN_A" && "$TOKEN_A" != "null" ]] && pass "Shopkeeper A registered ($SHOP_A_SLUG)" || fail "Shopkeeper A registration failed"

for item in \
  '{"name":"Atta","unit":"kg","rate":42.00,"aliases":["आटा","aata"]}' \
  '{"name":"Sugar","unit":"kg","rate":46.50,"aliases":["चीनी","চিনি","சர்க்கரை","chini"]}' \
  '{"name":"Mustard Oil","unit":"L","rate":160.00,"aliases":["tel","तेल","सरसों तेल"]}' \
  '{"name":"Potato","unit":"kg","rate":30.00,"aliases":["aloo","आलू"]}' \
  '{"name":"Milk","unit":"unit","rate":28.00,"aliases":["doodh","दूध"]}'; do
  curl -sf -X POST "$BASE_URL$RATE_CARD_PATH" \
    -H "Authorization: Bearer $TOKEN_A" \
    -H "Content-Type: application/json" \
    -d "$item" >/dev/null
done
pass "Seeded 5 Daily Rate Card items (Atta, Sugar, Mustard Oil, Potato, Milk)"

echo "=== 2. Zero-Login Customer Multi-Language Parchi Submission ==="
PARCHI_RESP=$(curl -sf -X POST "$BASE_URL$PUBLIC_SHOP_PATH/$SHOP_A_SLUG/parchis" \
  -H "Content-Type: application/json" \
  -d '{
    "customerName": "Ananya <img src=x onerror=alert(1)>",
    "customerPhone": "9123456789",
    "language": "hi",
    "rawText": "आधा किलो आटा\n৫০০ গ্রাম চিনি\n₹50 ka tel\nஅரை கிலோ சர்க்கரை"
  }')
PARCHI_ID=$(echo "$PARCHI_RESP" | jq -r '.id')
[[ -n "$PARCHI_ID" && "$PARCHI_ID" != "null" ]] && pass "Customer submitted multi-language parchi (id=$PARCHI_ID)" || fail "Customer parchi submission failed"

echo "=== 3. Weigh-In Reconciliation (0.500 kg -> 0.540 kg) & DECIMAL(10,2) Check ==="
ATTA_LINE_ID=$(curl -sf "$BASE_URL$PARCHI_PATH/$PARCHI_ID" \
  -H "Authorization: Bearer $TOKEN_A" \
  | jq -r '.items[] | select(.name == "Atta") | .id')

RECON_RESP=$(curl -sf -X PATCH "$BASE_URL$PARCHI_PATH/$PARCHI_ID/weigh-in" \
  -H "Authorization: Bearer $TOKEN_A" \
  -H "Content-Type: application/json" \
  -d "{\"items\":[{\"id\":\"$ATTA_LINE_ID\",\"actualQty\":0.540}],\"finalize\":true}")

ATTA_TOTAL=$(echo "$RECON_RESP" | jq -r '.items[] | select(.name == "Atta") | .lineTotal | tostring')
[[ "$ATTA_TOTAL" == "22.68" ]] && pass "Exact DECIMAL(10,2) weigh-in total verified (0.540 * 42.00 = 22.68)" || fail "Expected 22.68, got $ATTA_TOTAL"

echo "=== 4. Simple Udhaar Record & Mark Settled ==="
UDHAAR_ID=$(curl -sf -X POST "$BASE_URL$UDHAAR_PATH" \
  -H "Authorization: Bearer $TOKEN_A" \
  -H "Content-Type: application/json" \
  -d "{\"parchiId\":\"$PARCHI_ID\",\"customerName\":\"Ananya\",\"amount\":119.18}" \
  | jq -r '.id')
curl -sf -X PATCH "$BASE_URL$UDHAAR_PATH/$UDHAAR_ID/settle" \
  -H "Authorization: Bearer $TOKEN_A" \
  | jq -e '.settled == true or .status == "SETTLED" or .status == "PAID"' >/dev/null \
  && pass "Udhaar logged and marked settled" || fail "Udhaar settle failed"

echo "=== 5. Security Check A: Cross-Shop IDOR Blocked ==="
SHOP_B_SLUG="patel-mart-${RUN_ID}"
TOKEN_B=$(curl -sf -X POST "$BASE_URL$AUTH_REGISTER" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"Kiran Patel\",\"phone\":\"9811112222\",\"password\":\"TestPass#2026\",\"shopName\":\"Patel Mart\",\"shopSlug\":\"$SHOP_B_SLUG\"}" \
  | jq -r '.token // .accessToken')

IDOR_STATUS=$(curl -s -o /dev/null -w "%{http_code}" \
  -H "Authorization: Bearer $TOKEN_B" \
  "$BASE_URL$PARCHI_PATH/$PARCHI_ID")
[[ "$IDOR_STATUS" == "403" || "$IDOR_STATUS" == "404" ]] \
  && pass "Cross-shop IDOR blocked with HTTP $IDOR_STATUS" \
  || fail "Cross-shop IDOR NOT blocked (HTTP $IDOR_STATUS)"

echo "=== 6. Security Check B: Rate-Limit 429 ==="
GOT_429=0
for i in $(seq 1 40); do
  CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d '{"phone":"9876543210","password":"wrong-password"}')
  if [[ "$CODE" == "429" ]]; then
    GOT_429=1
    break
  fi
done
[[ "$GOT_429" == "1" ]] && pass "Rate limit triggered cleanly with HTTP 429" || fail "Expected HTTP 429 on burst requests"

echo "🎉 All API E2E & Security Smoke checks passed."
```

---

## 4. Runnable Playwright E2E Test Script

### `playwright.config.ts` (Lean Chromium Desktop + Mobile)
```ts
import { defineConfig, devices } from '@playwright/test';

export default defineConfig({
  testDir: './e2e',
  timeout: 45_000,
  retries: process.env.CI ? 1 : 0,
  use: {
    baseURL: process.env.E2E_BASE_URL || 'http://localhost:5173',
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'chromium-desktop', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 800 } } },
    { name: 'chromium-mobile', use: { ...devices['Pixel 7'], viewport: { width: 390, height: 844 } } },
  ],
});
```

### `e2e/parchiflow-multilang.spec.ts`
```ts
import { test, expect } from '@playwright/test';

const API_URL = process.env.E2E_API_URL || 'http://localhost:8080';
const XSS_PAYLOAD = `<img src=x onerror="window.__xss=1">`;

test.describe('ParchiFlow Lean MVP — Multi-Language E2E & Security', () => {
  const runId = Date.now();
  const shopSlug = `sharma-kirana-${runId}`;
  const shopAPhone = `98${String(runId).slice(-8)}`;
  const shopBPhone = `97${String(runId).slice(-8)}`;
  const password = 'TestPass#2026';

  test('Full lifecycle: Rate Card -> Multi-Lang Customer Parchi -> Weigh-In -> wa.me -> Udhaar -> Security', async ({
    browser,
    request,
  }) => {
    // ------------------------------------------------------------------
    // 1. Shopkeeper registers, sets up shop & seeds Daily Rate Card
    // ------------------------------------------------------------------
    const shopACtx = await browser.newContext();
    const shopAPage = await shopACtx.newPage();

    await shopAPage.goto('/register');
    await shopAPage.getByLabel(/shop name/i).fill('Sharma Kirana');
    await shopAPage.getByLabel(/slug/i).fill(shopSlug);
    await shopAPage.getByLabel(/phone/i).fill(shopAPhone);
    await shopAPage.getByLabel(/password/i).fill(password);
    await shopAPage.getByRole('button', { name: /register|create shop/i }).click();
    await expect(shopAPage).toHaveURL(/dashboard|rate-card/i);

    const rateCardItems = [
      { name: 'Atta', unit: 'kg', rate: '42.00' },
      { name: 'Sugar', unit: 'kg', rate: '46.50' },
      { name: 'Mustard Oil', unit: 'L', rate: '160.00' },
      { name: 'Potato', unit: 'kg', rate: '30.00' },
      { name: 'Milk', unit: 'unit', rate: '28.00' },
    ];

    await shopAPage.goto('/rate-card');
    for (const item of rateCardItems) {
      await shopAPage.getByRole('button', { name: /add item/i }).click();
      await shopAPage.getByLabel(/item name/i).fill(item.name);
      await shopAPage.getByLabel(/unit/i).selectOption(item.unit);
      await shopAPage.getByLabel(/rate|price/i).fill(item.rate);
      await shopAPage.getByRole('button', { name: /save/i }).click();
      await expect(shopAPage.getByText(item.name)).toBeVisible();
    }

    // Verify persistence across reload
    await shopAPage.reload();
    await expect(shopAPage.getByText('42.00')).toBeVisible();

    // ------------------------------------------------------------------
    // 2. Customer opens /p/:shopSlug with ZERO login & switches languages
    // ------------------------------------------------------------------
    const customerCtx = await browser.newContext(); // clean, unauthenticated context
    const customerPage = await customerCtx.newPage();
    await customerPage.goto(`/p/${shopSlug}`);

    // Confirm no horizontal overflow (especially on 390x844 mobile viewport)
    const overflow = await customerPage.evaluate(
      () => document.documentElement.scrollWidth > document.documentElement.clientWidth
    );
    expect(overflow).toBeFalsy();

    // Switch UI across Hindi, Bengali, Tamil, Hinglish, English
    const langSwitcher = customerPage.getByLabel(/language/i);
    for (const lang of ['hi', 'bn', 'ta', 'hinglish', 'en']) {
      await langSwitcher.selectOption(lang);
      await expect(customerPage.locator('html')).toHaveAttribute('lang', new RegExp(lang, 'i'));
    }

    // Type native scripts + Hinglish shorthand + XSS payload in customer name
    const parchiInput = customerPage.getByRole('textbox', { name: /parchi|list|items/i });
    await parchiInput.fill([
      'आधा किलो आटा',
      '৫০০ গ্রাম চিনি',
      '₹50 ka tel',
      'அரை கிலோ சர்க்கரை',
    ].join('\n'));

    // Verify instant live estimate (21.00 + 23.25 + 50.00 + 23.25 = 117.50)
    await expect(customerPage.getByTestId('estimate-total')).toContainText('117.50');

    await customerPage.getByLabel(/your name|customer name/i).fill(`Ananya ${XSS_PAYLOAD}`);
    await customerPage.getByRole('button', { name: /submit parchi|send/i }).click();
    await expect(customerPage.getByText(/submitted|sent|received/i)).toBeVisible();

    // ------------------------------------------------------------------
    // 3. Shopkeeper Weigh-In (0.500 -> 0.540 kg), wa.me UTF-8 & Udhaar
    // ------------------------------------------------------------------
    let alertTriggered = false;
    shopAPage.on('dialog', () => {
      alertTriggered = true;
    });

    await shopAPage.goto('/parchis');
    await shopAPage.getByText(/Ananya/).first().click();

    // Security check: XSS payload rendered as plain text, never executed
    const xssGlobal = await shopAPage.evaluate(() => (window as unknown as { __xss?: number }).__xss);
    expect(xssGlobal).toBeUndefined();
    expect(alertTriggered).toBeFalsy();
    await expect(shopAPage.getByText(XSS_PAYLOAD)).toBeVisible();

    // Weigh-in reconciliation: Atta 0.500 kg -> 0.540 kg (0.540 * 42.00 = 22.68)
    const attaWeightInput = shopAPage.getByTestId('actual-weight-Atta');
    await attaWeightInput.fill('0.540');
    await expect(shopAPage.getByTestId('line-total-Atta')).toContainText('22.68');
    await expect(shopAPage.getByTestId('final-total')).toContainText('119.18');

    await shopAPage.getByRole('button', { name: /finalize/i }).click();
    await expect(shopAPage.getByText(/finalized/i)).toBeVisible();

    // Verify valid UTF-8 wa.me link without leaving the app
    const waHref = await shopAPage.getByRole('link', { name: /whatsapp/i }).getAttribute('href');
    expect(waHref).toMatch(/^https:\/\/wa\.me\/\d*\?text=/);
    const decodedText = decodeURIComponent(new URL(waHref!).searchParams.get('text') || '');
    expect(decodedText).toContain('Sharma Kirana');
    expect(decodedText).toContain('0.540');
    expect(decodedText).toContain('119.18');
    expect(decodedText).toContain('₹');

    // Simple Udhaar: record & mark settled
    await shopAPage.getByRole('button', { name: /udhaar|credit/i }).click();
    await shopAPage.goto('/udhaar');
    await expect(shopAPage.getByText('119.18')).toBeVisible();
    await shopAPage.getByRole('button', { name: /mark settled|mark paid/i }).first().click();
    await expect(shopAPage.getByText(/settled|paid/i).first()).toBeVisible();

    // ------------------------------------------------------------------
    // 4. Negative Security: Cross-Shop IDOR & Rate Limit 429
    // ------------------------------------------------------------------
    const regB = await request.post(`${API_URL}/api/auth/register`, {
      data: {
        name: 'Kiran Patel',
        phone: shopBPhone,
        password,
        shopName: 'Patel Mart',
        shopSlug: `patel-mart-${runId}`,
      },
    });
    expect(regB.ok()).toBeTruthy();
    const { token: tokenB, accessToken: accessTokenB } = await regB.json();
    const jwtB = tokenB || accessTokenB;

    // Extract Shop A parchi ID from URL and attempt cross-shop read as Shop B
    const parchiId = shopAPage.url().split('/').pop();
    const idorResp = await request.get(`${API_URL}/api/shop/parchis/${parchiId}`, {
      headers: { Authorization: `Bearer ${jwtB}` },
    });
    expect([403, 404]).toContain(idorResp.status());

    // Trigger rate limit 429 cleanly
    let hit429 = false;
    for (let i = 0; i < 40; i++) {
      const r = await request.post(`${API_URL}/api/auth/login`, {
        data: { phone: shopAPhone, password: 'wrong-password' },
      });
      if (r.status() === 429) {
        hit429 = true;
        const body = await r.json();
        expect(body).toHaveProperty('status', 429);
        expect(body).not.toHaveProperty('trace');
        break;
      }
    }
    expect(hit429).toBeTruthy();

    await customerCtx.close();
    await shopACtx.close();
  });
});
```

---

## 5. Run Commands & CI Gate

```bash
# 1. API E2E + Security Smoke
bash e2e/api-smoke.sh

# 2. Playwright E2E (Desktop + Mobile Chromium)
npx playwright test e2e/parchiflow-multilang.spec.ts --reporter=list,html
```

**Release Gate (28 Dec 2026):** All 4 flows (Rate Card, Zero-Login Multi-Language Parchi, Weigh-In `DECIMAL(10,2)` + `wa.me` + Udhaar, and Security IDOR/XSS/429) pass on both `chromium-desktop` and `chromium-mobile` with zero uncaught console errors.

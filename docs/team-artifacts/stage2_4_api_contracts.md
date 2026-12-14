# ParchiFlow MVP — Stage 2, 3 & 4 REST API Contracts

> **Shipped behavior is the README.** Guest read is `GET /api/public/parchis/{id}` (`X-Parchi-Token`). Hosting is Neon Postgres 18 (Singapore, direct host, `sslmode=verify-full`, role `parchi_app`), Render, and Vercel — `docs/DEPLOYMENT.md`. Money `DECIMAL(10,2)`, quantities `DECIMAL(10,3)`. No seed data. This file is the stage contract draft.

**Status:** Locked for Lean MVP (Deadline: 28 Dec 2026)  
**Source of Truth:** `backend/src/main/resources/db/migration/V1__init_schema.sql`, `SecurityConfig.java`, `ApiError.java`  
**Scope Guard:** Core MVP only. No v2 features, no helper roles, no WhatsApp Business API, no cookie sessions.

---

## 0. Global Conventions & Security Baseline

* **Auth:** Stateless JWT Bearer (`Authorization: Bearer <token>`). Shopkeeper routes require `ROLE_SHOPKEEPER` and strict single-shop tenant ownership (`shop.owner_user_id == authUser.id()`).
* **Public Routes (`SecurityConfig`):** Register exact patterns only (no `/api/public/**` wildcard):
  * `GET /api/public/shops/{slug}`
  * `POST /api/public/shops/{slug}/parchis`
  * `GET /api/public/shops/{slug}/parchis/{id}` (authorized via `X-Parchi-Token` header)
  * `POST /api/public/shops/{slug}/parchis/parse`
* **Rate Limiting (`RateLimitFilter`):** Extend per-IP rate limiting to `POST /api/public/shops/{slug}/parchis` and `POST /api/public/shops/{slug}/parchis/parse`.
* **Money & Quantities:** All monetary amounts are JSON numbers/strings serialized from `BigDecimal` scaled to `DECIMAL(10,2)` (`RoundingMode.HALF_UP`); quantities are `DECIMAL(10,3)`. No `float`/`double`.
* **Error Envelope (`ApiError`):** Every 4xx/5xx response returns:
  ```json
  {
    "timestamp": "2026-12-11T10:15:30Z",
    "status": 400,
    "error": "Bad Request",
    "message": "Human-readable validation or domain error",
    "path": "/api/parchis/42/reconcile"
  }
  ```
* **Append-Only Invariants:** `rate_history` and `udhaar_records` are strictly append-only at the service layer (no `UPDATE` or `DELETE` on historical rows; settlement appends a `CREDIT` entry or updates status only on the newly created/tracked open entry per Stage 4 contract below).

---

## STAGE 2 — Rate Card CRUD, Public Shop Lookup & Guest Parchi Submission

### 2.1 Shopkeeper Rate Card CRUD (`/api/rate-card`)
**Auth:** `ROLE_SHOPKEEPER` (scoped to caller's `shop_id`).

#### `GET /api/rate-card`
* **Query Params (optional):** `active` (`true|false`, default `true`), `inStock` (`true|false`), `q` (case-insensitive substring on `canonical_name` or `aliases_json`).
* **200 OK:**
  ```json
  [
    {
      "id": 10,
      "canonicalName": "Toor Dal",
      "aliases": ["arhar", "tuvar", "अरहर", "तूर दाल"],
      "baseUnit": "KG",
      "ratePerBaseUnit": 160.00,
      "isLoose": true,
      "inStock": true,
      "active": true,
      "updatedAt": "2026-12-11T09:00:00Z"
    }
  ]
  ```

#### `POST /api/rate-card`
* **Request DTO (`CreateRateCardItemRequest`):**
  ```json
  {
    "canonicalName": "Toor Dal",
    "aliases": ["arhar", "tuvar", "अरहर"],
    "baseUnit": "KG",
    "ratePerBaseUnit": 160.00,
    "isLoose": true,
    "inStock": true,
    "reason": "Initial morning rate"
  }
  ```
  * Validation: `canonicalName` `@NotBlank @Size(max=80)`; `aliases` serialized JSON `<= 1000` chars; `baseUnit` in `{KG, G, L, ML, PCS}`; `ratePerBaseUnit > 0` (`@DecimalMin("0.01")`); `reason` `@Size(max=255)` optional.
* **Side Effect:** Appends a row to `rate_history` (`old_rate = NULL`, `new_rate = 160.00`, `changed_by = authUser.id`).
* **Status Codes:** `201 Created` (returns item DTO), `400 Bad Request`, `409 Conflict` (`uq_rci_shop_name` duplicate `canonical_name` in same shop).

#### `PUT /api/rate-card/{id}`
* **Request DTO (`UpdateRateCardItemRequest`):** Same fields as `CreateRateCardItemRequest` plus optional `active` (`boolean`).
* **Side Effect:** If `ratePerBaseUnit` changed, appends a row to `rate_history` (`old_rate`, `new_rate`, `changed_by`, `reason`). Existing `parchi_lines.unit_rate_snapshot` values are NEVER mutated.
* **Status Codes:** `200 OK`, `400 Bad Request`, `404 Not Found` (if item does not exist or belongs to another shop — prevents cross-tenant IDOR), `409 Conflict`.

#### `PATCH /api/rate-card/{id}/stock`
* **Request DTO:** `{ "inStock": false }`
* **Status Codes:** `200 OK` (updated item DTO), `404 Not Found`.

#### `DELETE /api/rate-card/{id}`
* **Behavior:** Soft-delete (`active = false`) to preserve FK integrity with `parchi_lines` and `rate_history`.
* **Status Codes:** `204 No Content`, `404 Not Found`.

#### `GET /api/rate-card/{id}/history`
* **Behavior:** Returns append-only `rate_history` rows for `{id}` (newest first, max 50).
* **200 OK:**
  ```json
  [
    {
      "id": 3,
      "oldRate": 155.00,
      "newRate": 160.00,
      "changedBy": 1,
      "reason": "Mandi rate up",
      "changedAt": "2026-12-11T09:15:00Z"
    }
  ]
  ```

---

### 2.2 Public Shop & Rate Card Lookup (`GET /api/public/shops/{slug}`)
**Auth:** Public (`permitAll`). Uses lowercase `shop_slug` (never sequential `shop.id`).

* **200 OK (`PublicShopResponse`):**
  ```json
  {
    "shopSlug": "sharma-kirana-indiranagar",
    "shopName": "Sharma Kirana Store",
    "whatsappNumber": "919876543210",
    "address": "12th Main, Indiranagar",
    "roundOffMode": "NEAREST_RUPEE",
    "items": [
      {
        "id": 10,
        "canonicalName": "Toor Dal",
        "aliases": ["arhar", "tuvar", "अरहर"],
        "baseUnit": "KG",
        "ratePerBaseUnit": 160.00,
        "isLoose": true,
        "inStock": true
      }
    ]
  }
  ```
* **Security Invariants:**
  * Returns ONLY `active = true` rate card items.
  * Never exposes `owner_user_id`, `udhaar_default_limit`, `variance_threshold_pct`, or internal shop `id`.
* **Status Codes:** `200 OK`, `404 Not Found` (unknown slug).

---

### 2.3 Guest Parchi Submission (`POST /api/public/shops/{slug}/parchis`)
**Auth:** Public (`permitAll`, rate-limited per IP). Optional `Idempotency-Key` header.

* **Request DTO (`CreateGuestParchiRequest`):**
  ```json
  {
    "customerName": "Ramesh",
    "customerPhone": "9876543210",
    "rawParchiText": "500g toor dal\n₹50 ka dhaniya",
    "lines": [
      {
        "rateCardItemId": 10,
        "rawLineText": "500g toor dal",
        "requestedType": "WEIGHT",
        "requestedQty": 0.500,
        "requestedUnit": "KG"
      },
      {
        "rateCardItemId": null,
        "rawLineText": "₹50 ka dhaniya",
        "requestedType": "AMOUNT_INR",
        "requestedQty": 50.000,
        "requestedUnit": "INR"
      }
    ]
  }
  ```
  * Validation: `customerName` `@NotBlank @Size(max=80)`; `customerPhone` `@Pattern(regexp="^[0-9]{10,15}$")` optional/recommended; `rawParchiText` `@Size(max=2000)`; `lines` `@NotEmpty @Size(max=50)`; each `requestedQty > 0`; `requestedType` in `{WEIGHT, VOLUME, COUNT, AMOUNT_INR}`.
* **Server-Side Processing & Invariants:**
  1. **Origin & Status:** Sets `origin = 'PUBLIC'`, `status = 'ESTIMATED'` (or `'DRAFT'` if any line is `MISSING_RATE`), `payment_status = 'UNPAID'`, `version = 0`.
  2. **Pricing & Snapshot:** Server ALWAYS looks up `rate_card_items` belonging to `{slug}`'s `shop_id` (client never supplies prices). Sets `unit_rate_snapshot = item.rate_per_base_unit` and computes `estimated_line_total` (`BigDecimal`, `HALF_UP`):
     * `AMOUNT_INR`: `estimated_line_total = requested_qty` (converted to `DECIMAL(10,2)`).
     * `WEIGHT`/`VOLUME`/`COUNT`: normalizes `requested_unit` to `item.base_unit` (`G <-> KG`, `ML <-> L`, `PCS`) and multiplies by `unit_rate_snapshot`.
     * Unmatched or inactive item: `rate_card_item_id = NULL`, `unit_rate_snapshot = NULL`, `line_status = 'MISSING_RATE'`, `estimated_line_total = NULL`.
     * Matched & active item: `line_status = 'MATCHED'`.
  3. **Duplicate Parchi Detection (L1):** Computes SHA-256 hex `content_hash` over normalized `(customerPhone + sorted canonical/raw lines)`. If same `(shop_id, content_hash)` exists within last 15 minutes, still creates or flags `duplicateWarning: true` in response (never silently drops).
  4. **Guest Token Security:** Generates a CSPRNG 256-bit (32-byte) URL-safe base64 opaque `guestToken`. Stores ONLY `SHA-256(guestToken)` hex in `parchi_orders.guest_token_hash`. Returns raw `guestToken` **once** in the `201 Created` body.
* **201 Created (`GuestParchiCreatedResponse`):**
  ```json
  {
    "id": 42,
    "guestToken": "9f8c...opaque-256bit-token...",
    "status": "ESTIMATED",
    "estimatedSubtotal": 130.00,
    "duplicateWarning": false,
    "warnings": ["1 item has no rate card match (dhaniya)"],
    "lines": [
      {
        "id": 101,
        "rateCardItemId": 10,
        "canonicalName": "Toor Dal",
        "rawLineText": "500g toor dal",
        "requestedType": "WEIGHT",
        "requestedQty": 0.500,
        "requestedUnit": "KG",
        "unitRateSnapshot": 160.00,
        "estimatedLineTotal": 80.00,
        "lineStatus": "MATCHED"
      }
    ],
    "whatsappShareUrl": "https://wa.me/919876543210?text=...",
    "createdAt": "2026-12-11T10:00:00Z"
  }
  ```
* **Guest Status Read (`GET /api/public/shops/{slug}/parchis/{id}`):**
  * **Header Required:** `X-Parchi-Token: <guestToken>` (never in query params).
  * **Auth Check:** Computes `SHA-256(X-Parchi-Token)` and compares in constant time (`MessageDigest.isEqual`) against `parchi_orders.guest_token_hash` scoped to `{slug}`'s `shop_id`.
  * **Status Codes:** `200 OK` (read-only parchi + estimate/final bill view without `guestToken`), `401 Unauthorized` (missing token), `404 Not Found` (invalid token, wrong shop, or unknown id — prevents enumeration).

---

## STAGE 3 — Deterministic 12-Language Shorthand Parser

**Design Invariant:** 100% deterministic, zero LLM calls in core path, stateless, pure function over `(rawText, shopRateCard)`. Supports **12 Indian languages** (English/Hinglish, Hindi, Bengali, Gujarati, Marathi, Tamil, Telugu, Kannada, Malayalam, Punjabi, Odia, Assamese):
* **Indic Digit Normalization:** Converts Unicode digits (`०-९`, `০-৯`, `૦-૯`, `௦-௯`, `౦-౯`, `೦-೯`, `൦-൯`, `੦-੯`, `୦-୯`) to ASCII `0-9`.
* **Native-Script Units & Fractions:** Normalizes weight/volume/count units (e.g., `किलो/kg`, `ग्राम/g/gm`, `पाव/pao = 250g`, `आधा/aadha/half = 0.5`, `डेढ़/dedh = 1.5`, `सवा/sava = 1.25`, `पौन/paun = 0.75`, `लीटर/L`, `पैकेट/pcs/दर्जन/dozen = 12`).
* **Budget Mode (`AMOUNT_INR`):** Detects currency prefixes/suffixes (`₹50`, `Rs 50`, `50 rs`, `50 रुपये का`, `50 ka`, `50 takar`, `50 rupay`) -> `requestedType = "AMOUNT_INR"`, `requestedQty = 50.000`, `requestedUnit = "INR"`.
* **Canonical Multilingual Alias Matching:** Matches cleaned item tokens against the shop's active `rate_card_items` (`canonical_name` + `aliases_json`), with deterministic fuzzy/prefix fallback.

### 3.1 Public Guest Parse (`POST /api/public/shops/{slug}/parchis/parse`)
**Auth:** Public (`permitAll`, rate-limited per IP).

### 3.2 Shopkeeper Quick-Parse (`POST /api/parchis/parse`)
**Auth:** `ROLE_SHOPKEEPER` (automatically uses authenticated shopkeeper's `shop_id`).

* **Shared Request DTO (`ParseParchiRequest`):**
  ```json
  {
    "rawText": "आधा किलो अरहर दाल\n₹५० का धनिया\n2 packet maggi\nকিছু অজানা আইটেম"
  }
  ```
  * Validation: `rawText` `@NotBlank @Size(max=2000)`.
* **Shared 200 OK (`ParseParchiResponse`):**
  ```json
  {
    "parsedLines": [
      {
        "lineIndex": 0,
        "rawLineText": "आधा किलो अरहर दाल",
        "normalizedText": "0.5 kg arhar dal",
        "rateCardItemId": 10,
        "canonicalName": "Toor Dal",
        "requestedType": "WEIGHT",
        "requestedQty": 0.500,
        "requestedUnit": "KG",
        "unitRateSnapshot": 160.00,
        "estimatedLineTotal": 80.00,
        "lineStatus": "MATCHED",
        "confidence": "HIGH",
        "warnings": []
      },
      {
        "lineIndex": 1,
        "rawLineText": "₹५० का धनिया",
        "normalizedText": "INR 50 dhaniya",
        "rateCardItemId": null,
        "canonicalName": null,
        "requestedType": "AMOUNT_INR",
        "requestedQty": 50.000,
        "requestedUnit": "INR",
        "unitRateSnapshot": null,
        "estimatedLineTotal": 50.00,
        "lineStatus": "MISSING_RATE",
        "confidence": "MEDIUM",
        "warnings": ["Item not found in shop rate card"]
      }
    ],
    "estimatedSubtotal": 130.00,
    "unmatchedCount": 1
  }
  ```
* **Status Codes:** `200 OK`, `400 Bad Request` (blank or >2000 chars), `404 Not Found` (invalid slug on public route), `429 Too Many Requests`.

---

## STAGE 4 — Shopkeeper Parchi Queue, Weigh-In Reconciliation, `wa.me` Share & Simple Udhaar

### 4.1 Shopkeeper Parchi Queue & Walk-In Creation (`/api/parchis`)
**Auth:** `ROLE_SHOPKEEPER` (all queries strictly scoped to caller's `shop_id`).

#### `GET /api/parchis`
* **Query Params (optional):** `status` (`DRAFT|ESTIMATED|WEIGHING|FINALIZED|SETTLED|CANCELLED`), `paymentStatus` (`UNPAID|PARTIAL|PAID`), `page` (default `0`), `size` (default `20`, max `100`).
* **200 OK:** Paginated list of `ParchiSummaryResponse` (`id`, `customerName`, `customerPhone`, `origin`, `status`, `paymentStatus`, `paymentMode`, `estimatedSubtotal`, `finalPayable`, `lineCount`, `version`, `createdAt`, `finalizedAt`), ordered by `created_at DESC`.

#### `GET /api/parchis/{id}`
* **200 OK:** Full `ParchiDetailResponse` including all `parchi_lines`, `version`, `roundOff`, `finalPayable`, active rule warnings, and generated `whatsappShareUrl`.
* **404 Not Found:** Unknown `id` or belongs to another shop.

#### `POST /api/parchis` (Shopkeeper Walk-In / Counter Order)
* Same payload shape as `CreateGuestParchiRequest`, sets `origin = 'SHOP'`, `guest_token_hash = NULL`. Returns `201 Created` (`ParchiDetailResponse`).

---

### 4.2 Weigh-In Reconciliation & Finalization (`PUT /api/parchis/{id}/reconcile`)
**Auth:** `ROLE_SHOPKEEPER`.

* **Request DTO (`ReconcileParchiRequest`):**
  ```json
  {
    "version": 0,
    "action": "FINALIZE",
    "paymentMode": "CASH",
    "paidAmount": 136.00,
    "udhaarDueDate": null,
    "confirmVarianceOverride": true,
    "lines": [
      {
        "lineId": 101,
        "actualQty": 0.540,
        "actualUnit": "KG",
        "lineStatus": "WEIGHED",
        "substitutedItemId": null,
        "substitutionNote": null,
        "overrideUnitRate": null
      },
      {
        "lineId": 102,
        "actualQty": 1.000,
        "actualUnit": "PCS",
        "lineStatus": "WEIGHED",
        "substitutedItemId": null,
        "substitutionNote": null,
        "overrideUnitRate": 50.00
      }
    ]
  }
  ```
  * `action`: `"SAVE_WEIGHING"` (transitions to `WEIGHING`, partial progress allowed) or `"FINALIZE"` (transitions to `FINALIZED` or `SETTLED` if `paymentMode` is `CASH`/`UPI` and fully paid).
* **Optimistic Locking & Concurrency Invariant:**
  * Request MUST include `version` (`@NotNull`). JPA `@Version` checks `parchi_orders.version`.
  * On mismatch -> **`409 Conflict`** (`ApiError.message = "Parchi was modified concurrently; reload and retry"`).
* **Server-Side Calculation & L1 Rule Guardrails:**
  1. **Rate Snapshot Immutability:** If `parchi_lines.unit_rate_snapshot` is already non-null, it is NEVER overwritten (except when `lineStatus == SUBSTITUTED`, where snapshot is set from `substitutedItemId`'s active rate, or when `lineStatus` was `MISSING_RATE` and `overrideUnitRate > 0` is supplied for the first time).
  2. **Missing Rate Guard (L1):** On `action == FINALIZE`, blocks with `422 Unprocessable Entity` if any non-`OUT_OF_STOCK` line lacks `unit_rate_snapshot > 0` or `actual_qty > 0`.
  3. **Substitution Validation (L1):** If `lineStatus == SUBSTITUTED`, requires valid active `substitutedItemId` belonging to same shop and non-blank `substitutionNote`; else `400 Bad Request`.
  4. **Over-Pour Variance Check (L1):** For loose lines (`WEIGHT`/`VOLUME`), computes `variancePct = |actual - requested| / requested * 100`. If `variancePct > shop.variance_threshold_pct` and `confirmVarianceOverride != true`, returns `422 Unprocessable Entity` listing flagged lines.
  5. **Totals & Round-Off (`DECIMAL(10,2)`, `HALF_UP`):**
     * `actual_subtotal = SUM(actual_line_total)` for active lines (`OUT_OF_STOCK` = `0.00`).
     * Applies `shop.round_off_mode` (`NONE` -> `0.00`, `NEAREST_RUPEE` -> `round(subtotal) - subtotal`, `FLOOR_RUPEE` -> `floor(subtotal) - subtotal`).
     * `final_payable = actual_subtotal + round_off`.
  6. **Payment & Auto-Udhaar:**
     * `CASH` / `UPI` (full): `payment_status = 'PAID'`, `status = 'SETTLED'`.
     * `UDHAAR` or `PARTIAL`: validates `(currentUdhaarBalance + debitAmount) <= shop.udhaar_default_limit` (unless overridden), appends a `DEBIT` row in `udhaar_records`, sets `payment_status = 'UNPAID'` or `'PARTIAL'`, `status = 'FINALIZED'`.
* **200 OK (`ParchiDetailResponse`):** Includes incremented `version`, updated `lines`, `actualSubtotal`, `roundOff`, `finalPayable`, `finalizedAt`, and fresh `whatsappShareUrl`.
* **Status Codes:** `200 OK`, `400 Bad Request`, `404 Not Found`, `409 Conflict` (stale `version` or already `CANCELLED`/`SETTLED`), `422 Unprocessable Entity` (L1 rule violation).

---

### 4.3 UTF-8 `wa.me` Share URL Generation
**Invariant:** Zero external API calls. Generated deterministically server-side on `ParchiDetailResponse`, `GuestParchiCreatedResponse`, and `GET /api/parchis/{id}/share-url` (plus `GET /api/udhaar/{customerRef}/reminder-url`).

* **Format:**
  * With target phone (digits only, E.164 without `+`, e.g. `919876543210`): `https://wa.me/{digits}?text={urlEncodedUtf8Text}`
  * Without phone: `https://wa.me/?text={urlEncodedUtf8Text}`
* **Encoding Rule:** Standard RFC 3986 UTF-8 percent-encoding (`UriUtils.encodeQueryParam(text, StandardCharsets.UTF_8)` or `%20` for spaces — NOT `+` from `URLEncoder`) so Hindi/Indic scripts, `₹`, and newlines (`%0A`) render cleanly across Android, iOS, and WhatsApp Web.
* **Payload Cap:** Formatted text kept concise (`<= 1500` chars) with shop name, parchi `#id`, itemized `actualQty × rate = total` (or estimate), `roundOff`, and `finalPayable`.

---

### 4.4 Simple Udhaar Ledger (`/api/udhaar`)
**Auth:** `ROLE_SHOPKEEPER` (strictly scoped to caller's `shop_id`). Uses opaque `customerRef` (never raw sequential user IDs or raw phone numbers in URL paths).

#### `GET /api/udhaar`
* **Query Params (optional):** `status` (`OPEN|PARTIAL|SETTLED`), `customerRef`.
* **200 OK:** List of customer ledger summaries + recent entries:
  ```json
  [
    {
      "id": 18,
      "customerRef": "cust_8f3a9c12",
      "customerPhone": "9876543210",
      "parchiOrderId": 42,
      "entryType": "DEBIT",
      "amount": 250.00,
      "balanceAfter": 450.00,
      "dueDate": "2026-12-20",
      "status": "OPEN",
      "note": "Parchi #42",
      "createdAt": "2026-12-11T11:00:00Z",
      "whatsappReminderUrl": "https://wa.me/919876543210?text=..."
    }
  ]
  ```

#### `POST /api/udhaar`
* **Purpose:** Record a manual `DEBIT` (new credit) or `CREDIT` (repayment) entry.
* **Request DTO (`CreateUdhaarEntryRequest`):**
  ```json
  {
    "customerRef": "cust_8f3a9c12",
    "customerPhone": "9876543210",
    "parchiOrderId": 42,
    "entryType": "DEBIT",
    "amount": 250.00,
    "dueDate": "2026-12-20",
    "note": "Monthly grocery credit"
  }
  ```
  * Validation: `entryType` in `{DEBIT, CREDIT}`; `amount > 0` (`DECIMAL(10,2)`); if `customerRef` omitted on first entry, server generates an opaque `cust_<8-hex>` ref.
* **Server Invariants:**
  * `balance_after` is ALWAYS computed server-side inside `@Transactional` from the latest `udhaar_records` row for `(shop_id, customer_ref)` (`previousBalance + amount` for `DEBIT`, `max(0, previousBalance - amount)` for `CREDIT`). Never accepted from client.
  * Rejects `CREDIT` exceeding current balance with `422 Unprocessable Entity`.
  * Enforces `shop.udhaar_default_limit` on `DEBIT` (returns `422` unless `overrideLimit: true`).
* **Status Codes:** `201 Created`, `400 Bad Request`, `404 Not Found` (invalid `parchiOrderId`), `422 Unprocessable Entity`.

#### `PATCH /api/udhaar/{id}/settle`
* **Purpose:** Settle (partially or fully) an open `DEBIT` udhaar record by **appending** a corresponding `CREDIT` ledger entry (preserving append-only financial history).
* **Request DTO (`SettleUdhaarRequest`):**
  ```json
  {
    "amount": 250.00,
    "note": "Paid via UPI"
  }
  ```
  * Validation: `amount > 0` (`DECIMAL(10,2)`), `amount <= remaining open balance`.
* **Server Behavior (`@Transactional`):**
  1. Verifies record `{id}` belongs to caller's `shop_id` and is not already `SETTLED`.
  2. Appends a new `udhaar_records` row with `entry_type = 'CREDIT'`, `amount`, server-computed `balance_after`, `status = (balance_after == 0 ? 'SETTLED' : 'PARTIAL')`, linked to same `customer_ref` and `parchi_order_id`.
  3. If `parchi_order_id != null` and `balance_after == 0`, updates linked `parchi_orders.payment_status = 'PAID'` and `status = 'SETTLED'`.
* **Status Codes:** `200 OK` (returns the newly appended `CREDIT` ledger entry DTO with updated `balanceAfter`), `400 Bad Request`, `404 Not Found`, `409 Conflict` (already settled), `422 Unprocessable Entity` (`amount` exceeds balance).

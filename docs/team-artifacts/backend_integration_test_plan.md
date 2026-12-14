# ParchiFlow — Backend Unit & Integration Test Plan (Stages 2–4)

> **Historical plan (11 Dec 2026), not the shipped tree.** Stages 0–4 are implemented. Flyway is **V1–V6**. Local tests use H2; CI also runs them on PostgreSQL 18. Production is Neon Postgres 18 (Singapore, direct host, `sslmode=verify-full`, role `parchi_app`), Render, and Vercel — see the README and `docs/DEPLOYMENT.md`. Money is `DECIMAL(10,2)`; quantities are `DECIMAL(10,3)`. There is no seed migration.

**Scope:** JUnit 5 / MockMvc / `@DataJpaTest` / `@SpringBootTest` test matrix for the Spring Boot backend.
**Repo:** `/workspace/parchiflow-local/backend` · **Deadline:** 28 Dec 2026 (17-day lean MVP) · **Plan written:** 11 Dec 2026
**Aligned to:** repo at commit `a699a43` (Stage 0) **plus the uncommitted Stage 1 working tree** (`V3` migration, `AuthUser`, `AuthUserResolver`, `RateLimitFilter`, `ApiException`, tightened `SecurityConfig`), and the team's locked REST contract **`team-artifacts/stage2_4_api_contracts.md`** (endpoint paths, DTO field names and status codes below are taken from it verbatim). Parser/wa.me data vectors are taken from the team corpus **`team-artifacts/multilang_parser_corpus.json`** (98 cases, 12 languages). Nothing here was executed against the project (`mvn` was deliberately not run so no file outside this plan is touched); two throw-away experiments were run under `/tmp` only (Spring `UriUtils` encoding, Python `Decimal` arithmetic) — their results are quoted where used.

Legend: ✅ exists in repo today · 🔜 upcoming (class/endpoint/column not yet in repo; name fixed by contract or by this plan) · ⚠️ gap/defect/ambiguity that must be resolved for the tests to pass or be meaningful.

---

## 0. TL;DR

1. Schema for all of Stages 2–4 **already exists** (Flyway `V1`: `rate_card_items`, `rate_history`, `parchi_orders` (+`version`, `guest_token_hash CHAR(64)`, `content_hash CHAR(64)`), `parchi_lines`, `udhaar_records`; `V3`: `shops.default_language`). Tests use those exact tables/types. There is **zero** Stage 2–4 Java yet (repo has only `config`, `security`, `web`, and empty `audit/auth/shop` dirs) ⇒ the plan is test-first against contract names.
2. Tenant model: `shopId` is **never** taken from URL/body; it comes from `AuthUser(userId, shopId, role)` resolved from the DB by `JwtAuthFilter → AuthUserResolver`. Cross-tenant ⇒ **404** with a body indistinguishable from "does not exist".
3. **Blocking findings (§1.3)** — most important: (P-1) no handler maps optimistic-lock failure to **409** (would be 500); (P-11) `RateLimitFilter` matches **exact URIs** so it cannot rate-limit `/api/public/shops/{slug}/parchis`; (P-12) the contract's suggested `UriUtils.encodeQueryParam` leaves **`+` unencoded** (verified), which WhatsApp would read as a space — use `UriUtils.encode(text, UTF_8)`; (P-4) `Stage0SmokeTest` asserts all tables empty and will break once other ITs insert data; (P-13) contract lists **Assamese** among the 12 languages but the repo (DB CHECK + frontend) has **Odia + 11 others, no Assamese**.
4. Hard gates (must be 100 % green): all `IDOR-*`, `UD-ISO-*`, `GT-03…GT-10`, `PUB-SEC-01`, `OL-03/04/07`, `RND-*`, `RO-*`, `SNAP-02`, `WA-01…WA-09`, `HOS-02/03`. Coverage targets & commands: §10.

---

## 1. Codebase baseline

### 1.1 Stack & existing harness
| Item | Actual value |
|---|---|
| Build | **Maven** (`backend/pom.xml`), parent `spring-boot-starter-parent 3.5.16`, Java 21; Spring Framework 6.2.19 (from local `~/.m2`) |
| Deps | web, data-jpa, validation, security, flyway-core, h2 (runtime), jjwt 0.13.0, springdoc 2.8.17; test: `spring-boot-starter-test` (JUnit 5, Mockito, AssertJ, Hamcrest, JsonPath), `spring-security-test` |
| Absent ⚠️ | JaCoCo, Failsafe, Testcontainers, Awaitility, ArchUnit |
| Main class / packages ✅ | `com.parchiflow.ParchiFlowApplication`; `config` (`AppProperties`, `OriginParser`, `StartupConfigValidator`), `security` (`SecurityConfig`, `JwtService`, `JwtAuthFilter`, `AuthUser`, `AuthUserResolver`, `RateLimitFilter`, `RateLimiter`), `web` (`ApiException`, `ApiError`, `ErrorResponses`, `GlobalExceptionHandler`, `HealthController`); empty dirs `audit`, `auth`, `shop` |
| Existing tests ✅ | `com.parchiflow.Stage0SmokeTest` (`@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")`; autowires `MockMvc`, `JdbcTemplate`, `JwtService`, `AppProperties`), `com.parchiflow.StartupConfigValidatorTest` (`ApplicationContextRunner`). **No base class, no fixtures, no `@DataJpaTest` yet.** Surefire reports exist under `backend/target` (Stage 0 only). |

### 1.2 Config, DB, auth facts the tests rely on
- **Test profile** (`src/test/resources/application-test.yml`): H2 in-memory unless `TEST_DB_URL` is set (default `jdbc:h2:mem:parchiflow_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1`). It does not read `DB_URL`. Throwaway JWT secret; CORS `http://localhost:5173`; `app.rate-limit.auth-per-minute: 100000`. CI sets `TEST_DB_URL` to PostgreSQL 18. Main: `ddl-auto: validate`; Flyway on (`clean-disabled: true`); **`jackson.deserialization.fail-on-unknown-properties: true`** (client-supplied `shopId`, `createdBy`, totals ⇒ 400); `open-in-view: false`; error responses never contain stack/message/exception details.
- **Flyway:** shipped migrations are `V1`–`V6` (`V6__perf_indexes.sql` is checksum-sensitive; do not edit it). The list below is what this plan assumed on 11 Dec 2026: `V1__init_schema.sql`, `V2__audit_logs.sql`, `V3__stage1_auth_shop.sql` (phone nullable, `ck_users_contact`, `ux_shops_owner`, `shops.default_language` + `ck_shops_lang`).
- **Key SQL types/constraints used by tests:** money `DECIMAL(10,2)` (`rate_per_base_unit`, `unit_rate_snapshot`, `*_line_total`, `*_subtotal`, `round_off`, `final_payable`, `udhaar_records.amount/balance_after`, `shops.udhaar_default_limit`); quantities `DECIMAL(10,3)` (`requested_qty`, `actual_qty`); `shops.variance_threshold_pct DECIMAL(5,2)` default `10.00`; `round_off_mode ∈ {NONE, NEAREST_RUPEE, FLOOR_RUPEE}`; `rate_card_items`: `UNIQUE(shop_id, canonical_name)`, `base_unit ∈ {KG,G,L,ML,PCS}`, `CHECK rate > 0`, `aliases_json VARCHAR(1000)`; `parchi_orders.status ∈ {DRAFT,ESTIMATED,WEIGHING,FINALIZED,SETTLED,CANCELLED}`, `payment_status ∈ {UNPAID,PARTIAL,PAID}`, `payment_mode ∈ {CASH,UPI,UDHAAR,PARTIAL}`, `origin ∈ {PUBLIC,SHOP}`, `version BIGINT`, `UNIQUE INDEX ux_po_guest_token(guest_token_hash)`; `parchi_lines.requested_type ∈ {WEIGHT,VOLUME,COUNT,AMOUNT_INR}`, `CHECK requested_qty > 0`, `line_status ∈ {PENDING,MATCHED,WEIGHED,SUBSTITUTED,OUT_OF_STOCK,MISSING_RATE}`, `raw_line_text VARCHAR(120)`; `udhaar_records`: `entry_type ∈ {DEBIT,CREDIT}`, `status ∈ {OPEN,PARTIAL,SETTLED}`, `CHECK amount > 0`, `customer_ref VARCHAR(32)`.
- **Languages — exact 12 codes in repo (`ck_shops_lang`, `frontend/src/i18n/index.ts`):** `en, hinglish, hi, bn, mr, ta, te, gu, kn, ml, pa, or` = English, Hinglish, Hindi, Bengali, Marathi, Tamil, Telugu, Gujarati, Kannada, Malayalam, Punjabi, Odia. **10 scripts:** Latin (en, hinglish), Devanagari (hi, mr), Bengali, Tamil, Telugu, Gujarati, Kannada, Malayalam, Gurmukhi, Odia. Frontend comment: native-speaker review is a Stage-5 "Language Audit" task ⇒ lexicon rows are flagged (§6).
- **Security chain (`SecurityConfig`):** stateless Bearer JWT (HS256 only; `sub` matches `^[1-9][0-9]{0,17}$`; `role ∈ {SHOPKEEPER}`; user+shop re-read from DB each request); public = **exact** `GET /api/public/health`, `POST /api/auth/register|login`; `/api/shop/**` ⇒ `hasRole("SHOPKEEPER")`; any other `/api/**` ⇒ `authenticated()`; all else `denyAll`. Code comment: *"Stage 2 adds its public routes explicitly."* CORS allows headers `Authorization, Content-Type, X-Parchi-Token, Idempotency-Key`.
- **Error contract:** `{timestamp,status,error,message,path}`; `ApiException(HttpStatus,msg)`; `DuplicateKeyException→409 "Already exists"`; bean validation ⇒ 400 `field: msg; …` (no values echoed); malformed JSON/type mismatch ⇒ 400 `Malformed or invalid request`; any other exception ⇒ 500 `Something went wrong`.

### 1.3 ⚠️ Pre-requisites / defects to resolve (tests fail for the wrong reason otherwise)
| # | Finding | Impact | Resolution |
|---|---|---|---|
| P-1 | `GlobalExceptionHandler` has **no** handler for `ObjectOptimisticLockingFailureException` / `OptimisticLockException` | stale `version` ⇒ **500**, contract requires **409** `"Parchi was modified concurrently; reload and retry"` | add handler → 409 with that exact message |
| P-2 | no handler for JPA `DataIntegrityViolationException` (only JDBC `DuplicateKeyException`) | duplicate `(shop_id, canonical_name)` via JPA ⇒ 500, contract requires 409 | add handler → 409 `Already exists`; never echo constraint/SQL |
| P-3 | no handler for `MissingRequestHeaderException`, `MissingServletRequestParameterException`, `HandlerMethodValidationException`, `ConstraintViolationException` | missing `X-Parchi-Token` ⇒ 500; contract requires **401** | declare token header `required=false` and return 401/404 explicitly; map the others to 400 |
| P-4 | `Stage0SmokeTest.flywayV1AppliedAndCoreTablesExist` asserts `COUNT(*)=0` on all tables and inserts `users`/`shops` rows with no cleanup; context + in-mem DB are shared | order-dependent red builds as soon as other ITs insert rows | `AbstractApiIT.cleanDb()` (§2.2) invoked from that test too (avoid `@DirtiesContext`) |
| P-5 | Stage0 assertions look stale vs. Stage 1 `SecurityConfig` diff (`/api/public/nope` now **401** not 404; JWT for non-existent user `42` on placeholder `/api/shops/1/rate-card` now **401** not 404; health `stage`) | red build at start of Stage 2 | re-run `mvn test` after Stage 1 lands; update; replace placeholder path with `/api/rate-card` |
| P-6 | `@DataJpaTest` replaces the DataSource with a fresh embedded H2 *without* `MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE` | Flyway/quoted-lowercase queries differ | all slices: `@AutoConfigureTestDatabase(replace = NONE)` + `@ActiveProfiles("test")` |
| P-7 | `content_hash`/`guest_token_hash` are `CHAR(64)`; Hibernate `validate` rejects `String`(VARCHAR) vs `CHAR` | app won't boot once entity exists | `@Column(columnDefinition="char(64)")` / `@JdbcTypeCode(SqlTypes.CHAR)`; caught by **ENT-01** |
| P-8 | `parchi_lines` has no `version`; only `parchi_orders.version` | line edits wouldn't be conflict-checked | all line mutations go through `reconcile` on the order (contract does this: one `PUT …/reconcile` with `version`) |
| P-9 | **Route-prefix mismatch:** contract uses `/api/rate-card`, `/api/parchis`, `/api/udhaar`, but `SecurityConfig` applies `hasRole("SHOPKEEPER")` only to `/api/shop/**` (everything else is just `authenticated()`); `e2e_multilang_flows.md` curl script uses `/api/shop/rate-card`, `/api/shop/parchis`, `/api/shop/udhaar` | tests would target the wrong URLs / role check absent | **this plan follows the locked contract** (`/api/rate-card…`); either add explicit `requestMatchers("/api/rate-card/**","/api/parchis/**","/api/udhaar/**").hasRole("SHOPKEEPER")` (test **SEC-ROLE-01**) or align the e2e script. Effective security is still correct because `AuthUserResolver` only authenticates `SHOPKEEPER` users |
| P-10 | `shops` has no `active` column | "inactive shop" lookup untestable | contract only lists 404 for *unknown* slug ⇒ **PUB-04 dropped from MVP** (re-add with a `V4` column if wanted) |
| P-11 | `RateLimitFilter` skips unless `LIMITED.contains(req.getRequestURI())` (exact URI set; only `/api/auth/register|login`) | cannot cover `/api/public/shops/{slug}/parchis` or `…/parchis/parse` (contract requires 429) | switch to `AntPathMatcher` patterns; test **GT-16 / PARSE-RL** |
| P-12 | **Encoder choice (verified in a `/tmp` jshell run on Spring 6.2.19):** for `aloo & pyaaz +5% #1 a=b ; , $ ! ' ( ) * ~ / ? : @ ₹ \n` — `UriUtils.encodeQueryParam` ⇒ `aloo%20%26%20pyaaz%20`**`+`**`5%25%20%231…` (raw `+`, `;`, `,`, `$`, `!`, `'`, `(`, `)`, `*`, `/`, `?`, `:`, `@` left as-is); `UriUtils.encode(s, UTF_8)` ⇒ `…%2B5%25…` (everything except `A-Za-z0-9-._~` encoded); `URLEncoder` ⇒ space as `+` | a raw `+` in a `wa.me` text is decoded by WhatsApp/browsers as a space (e.g. "2 + 1") ⇒ corrupted bill text | contract §4.3 names `encodeQueryParam`; **use `UriUtils.encode(text, StandardCharsets.UTF_8)`** (or custom RFC 3986 encoder). WA-04/WA-07 will fail with `encodeQueryParam` |
| P-13 | Contract §3 lists "12 languages … Assamese"; repo CHECK/frontend has **no Assamese** and does have Odia/Marathi (the contract list names 13 entries if English and Hinglish are counted separately) | which 12 to test | plan uses the **repo's 12**; two optional Assamese rows (PAR-ASM) are tagged `@Disabled("pending language decision")` |
| P-14 | Contract inconsistency on budget lines with no catalog match: parse response example shows `AMOUNT_INR` + `MISSING_RATE` with `estimatedLineTotal 50.00`, while create says unmatched ⇒ `estimated_line_total = NULL` | totals differ between parse preview and saved parchi | plan pins: **parse preview and create agree = 50.00 for AMOUNT_INR even when unmatched** (decision D-5); tests PAR-BUD-02 / GT-05b |
| P-15 | Contract ledger ambiguity: (a) "append-only" vs `status` mutation; settle appends a CREDIT but never mutates the DEBIT row, yet "409 if already SETTLED" for a DEBIT `{id}`; (b) remaining balance = per record or per customer? (c) how guest/walk-in `customer_ref` is derived on auto-Udhaar | settle semantics untestable | plan pins: ledger is strictly append-only; **"settled" ⇔ customer balance = 0 (for DEBIT linked to a parchi: parchi's outstanding = 0)**; `customer_ref` = server-generated opaque `cust_<8-hex>` looked up by `(shop_id, customer_phone)`; see UD-* |
| P-16 | Contract §2.3 says guest read compares hash "in constant time scoped to `{slug}`'s shop" and returns the sequential `id` in the 201 body | `id` is enumerable by itself | safe only because every read requires the token; tests GT-09/GT-07 prove identical 401/404 behaviour for existing vs non-existing ids |
| P-17 | Corpus vs contract conflicts in `multilang_parser_corpus.json`: (a) corpus unit `PKT` — DB `ck_rci_unit` allows only `KG,G,L,ML,PCS` (`requested_unit VARCHAR(8)` is fine) ⇒ map `PKT`→`PCS` at the API boundary; (b) corpus reports budget lines as `qty=null, budgetRupees=50`, contract reports `requestedType=AMOUNT_INR, requestedQty=50.000, requestedUnit="INR"`; (c) corpus: no-quantity line (`pyaz`) ⇒ `matched=true, qty=null`, but `parchi_lines.requested_qty` is `NOT NULL > 0`; (d) corpus: generic words (`dal`,`tel`,`masala`…) ⇒ `matched=false, reason=ambiguous_generic`, and aliases are **unique across items** (no prefix fallback), whereas contract §3 mentions a "deterministic fuzzy/prefix fallback"; (e) corpus splits segments on `\n + ; ,` (not between digits) | the parser test adapter must translate corpus → contract shape; behaviours (c)/(d) need a decision | plan: **adapter in test** `CorpusAdapter` (a: PKT→PCS; b: `budgetRupees`→`requestedQty/AMOUNT_INR/INR`); (c) no-qty line ⇒ `lineStatus` not persisted until qty added (D-6b); (d) corpus rules win for MVP (**no prefix fallback**; ambiguous generic ⇒ `MISSING_RATE` + warning) — ALI-04 is flipped accordingly; (e) adopted (PAR-02) |

### 1.4 Stage mapping (per locked contract)
| Stage | Contract content | Status |
|---|---|---|
| 0 | scaffold, security baseline | ✅ |
| 1 | auth + solo shop | 🚧 working tree |
| **2** | Rate card CRUD (`/api/rate-card`), public shop lookup, guest parchi + token | 🔜 |
| **3** | Deterministic 12-language shorthand parser (`…/parchis/parse`, `POST /api/parchis/parse`) | 🔜 |
| **4** | Parchi queue, reconcile/weigh-in/finalize, `wa.me` share URLs, Udhaar | 🔜 |

---

## 2. Test architecture & conventions

### 2.1 Layers
| Layer | Annotations | Used for |
|---|---|---|
| **U** | plain JUnit 5 (`@ParameterizedTest`; Mockito only for collaborators) | parser, numerals, pricing, rules, token hashing, wa.me encoder, udhaar balance math |
| **S** | `@DataJpaTest @AutoConfigureTestDatabase(replace = NONE) @ActiveProfiles("test")` | entity↔schema `validate`, constraints, `@Version`, tenant-scoped repository methods |
| **IT** | `@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")` extending `AbstractApiIT` | HTTP status, security, JSON, DB state |
| **W** | `@WebMvcTest` + `@Import(SecurityConfig, GlobalExceptionHandler)` + `@MockitoBean` | **avoid** (each distinct mock set = new Spring context = slow); only for pure DTO-validation matrices if IT is too slow |

### 2.2 Shared harness 🔜 (`com.parchiflow.support`, `src/test/java`)
- `AbstractApiIT` — annotations as IT; autowires `MockMvc`, `JdbcTemplate`, `JwtService`, `ObjectMapper`; **not** `@Transactional` (locking/concurrency need real commits). `@BeforeEach cleanDb()`:
  ```sql
  SET REFERENTIAL_INTEGRITY FALSE;
  TRUNCATE TABLE udhaar_records, parchi_lines, parchi_orders, rate_history, rate_card_items, shops, users, audit_logs RESTART IDENTITY;
  SET REFERENTIAL_INTEGRITY TRUE;
  ```
  (never truncate `flyway_schema_history`).
- `TestFixtures`: `Tenant seedTenant(String slug)` → inserts `users` (`role SHOPKEEPER`) + `shops` (lowercase slug) with `JdbcTemplate`; returns `Tenant(userId, shopId, slug, bearer)` where `bearer = "Bearer " + jwtService.issue(userId,"SHOPKEEPER")`. Also `seedItem(...)`, `seedParchi(tenant, status, lines…)`, `seedUdhaar(...)`. Arrange with SQL, act through the API — a bug in one endpoint can't cascade into setup.
- `Hashes.sha256Hex(String)` — **independent** test-side implementation (JDK `MessageDigest`, lowercase hex).
- `ErrorAssert.assertCleanError(MvcResult, int status)` — body has exactly `timestamp,status,error,message,path`; `path` equals request URI; body contains none of `Exception`, `at org.`, `at com.`, `trace`, `SQL`, `JDBC`, `h2`, `constraint`, `hibernate`.
- `Json.normalizedError(MvcResult)` — strips `timestamp` and `path` for byte-equality "no existence oracle" comparisons.
- `Tenant a = seedTenant("shop-a"), b = seedTenant("shop-b")` is the standard two-tenant fixture.
- Per-request IP isolation for rate-limit tests: `.with(r -> { r.setRemoteAddr("10.0.0."+n); return r; })` (filter uses the TCP peer, ignores `X-Forwarded-For`).

### 2.3 Conventions locked by the tests
| Topic | Convention |
|---|---|
| Cross-tenant access | **404** `Resource not found`-style body identical to missing id (contract: "Unknown id or belongs to another shop" ⇒ 404). 403 only for role failures |
| Unauthenticated | 401 `Authentication required` |
| Validation | 400, `field: message`, no value echo |
| Duplicate | 409 `Already exists` |
| Stale version / already `CANCELLED`/`SETTLED` | 409 (`"Parchi was modified concurrently; reload and retry"` for version) |
| Business rule (L1) | **422** |
| Money / qty | `BigDecimal`; scale 2 / 3; `RoundingMode.HALF_UP`; JSON numbers parsed with `new BigDecimal(node.asText())` and `compareTo`, scale asserted separately; never `double` |
| Tags | `@Tag("unit")`, `@Tag("slice")`, `@Tag("it")` |
| Naming | `<Subject>Test` (U/S), `<Subject>IT` (IT); case IDs in `@DisplayName("RC-07 …")` so the plan is greppable |

---

## 3. Endpoint & class inventory (contract paths; 🔜 unless marked)

| Area | Method + path (from `stage2_4_api_contracts.md`) | Class (package) |
|---|---|---|
| Health ✅ | `GET /api/public/health` | `web.HealthController` |
| Auth 🚧 | `POST /api/auth/register|login` | `auth.*` |
| Rate card (§2.1) | `GET /api/rate-card?active&inStock&q`, `POST /api/rate-card`, `PUT /api/rate-card/{id}`, `PATCH /api/rate-card/{id}/stock`, `DELETE /api/rate-card/{id}` (soft), `GET /api/rate-card/{id}/history` | `ratecard.RateCardController`, `RateCardService`, `RateCardItem`(`rate_card_items`), `RateHistory`, `RateCardItemRepository` |
| Public shop (§2.2) | `GET /api/public/shops/{slug}` | `publicapi.PublicShopController` |
| Guest parchi (§2.3) | `POST /api/public/shops/{slug}/parchis` (201, `guestToken` once; optional `Idempotency-Key`); `GET /api/public/shops/{slug}/parchis/{id}` + header `X-Parchi-Token` | `publicapi.PublicParchiController`, `parchi.GuestTokenService` |
| Parser (§3) | `POST /api/public/shops/{slug}/parchis/parse`, `POST /api/parchis/parse` — body `{rawText}` → `{parsedLines[], estimatedSubtotal, unmatchedCount}` | `parser.ShorthandParser`, `NumeralNormalizer`, `UnitLexicon`, `AliasIndex`, `ParsedLine` |
| Parchi queue (§4.1) | `GET /api/parchis?status&paymentStatus&page&size`, `GET /api/parchis/{id}`, `POST /api/parchis` (walk-in, `origin=SHOP`) | `parchi.ParchiController`, `ParchiService`, `ParchiOrder`(`@Version`), `ParchiLine` |
| Reconcile (§4.2) | `PUT /api/parchis/{id}/reconcile` `{version, action: SAVE_WEIGHING\|FINALIZE, paymentMode, paidAmount, udhaarDueDate, confirmVarianceOverride, lines[{lineId, actualQty, actualUnit, lineStatus, substitutedItemId, substitutionNote, overrideUnitRate}]}` | `parchi.ReconcileService`, `PricingCalculator` |
| Rules (L1) | in-process | `rules.RuleEngine`, `DuplicateParchiRule`, `MissingRateRule`, `SubstitutionRule`, `OverPourVarianceRule`, `UdhaarLimitRule` |
| wa.me (§4.3) | `whatsappShareUrl` field on `ParchiDetailResponse`/`GuestParchiCreatedResponse`; `GET /api/parchis/{id}/share-url`; `GET /api/udhaar/{customerRef}/reminder-url` | `share.WhatsAppLinkBuilder` |
| Udhaar (§4.4) | `GET /api/udhaar?status&customerRef`, `POST /api/udhaar` (manual DEBIT/CREDIT), `PATCH /api/udhaar/{id}/settle` (appends CREDIT, 200) | `udhaar.UdhaarController`, `UdhaarService`, `UdhaarRecord`, `UdhaarRecordRepository` |

---

## 4. Matrix A — Rate card CRUD + strict tenant isolation (IDOR)  *(Stage 2, contract §2.1)*

**Classes:** `ratecard.RateCardRepositoryTest` (S), `ratecard.RateCardControllerIT` (IT), `ratecard.RateCardTenantIsolationIT` (IT).
**Fixture:** `a`, `b` tenants; `aItem = seedItem(a,"Potato",'["aloo","आलू"]',"KG","24.00")`, `bItem = seedItem(b,"Onion",'[]',"KG","27.50")`. `snapshot(bItem)` = full `SELECT *` of the row + `COUNT(*) FROM rate_history WHERE rate_card_item_id=?`.

### A1 CRUD & validation
| ID | Method | Layer | Setup / request | Expected |
|---|---|---|---|---|
| ENT-01 | `schemaValidatesAgainstFlywayV1toV3` (per entity repo: `RateCardItem`, `RateHistory`, `ParchiOrder`, `ParchiLine`, `UdhaarRecord`) | S | context with `ddl-auto: validate` | loads (catches P-7 CHAR/VARCHAR, column drift) |
| RC-01 | `create_returns201_persists_andWritesHistory` | IT | A: `POST /api/rate-card` `{"canonicalName":"Toor Dal","aliases":["arhar","tuvar","अरहर"],"baseUnit":"KG","ratePerBaseUnit":160.00,"isLoose":true,"inStock":true,"reason":"Initial morning rate"}` | 201 DTO (`id, canonicalName, aliases, baseUnit, ratePerBaseUnit, isLoose, inStock, active=true, updatedAt`); row `shop_id = a.shopId` (**from JWT**), `rate_per_base_unit=160.00`, `aliases_json='["arhar","tuvar","अरहर"]'`; one `rate_history(old_rate NULL, new_rate 160.00, changed_by a.userId, reason)` |
| RC-02 | `list_defaultsActiveOnly_ownTenantOnly` | IT | A: 2 active + 1 inactive; B: 3 | `GET /api/rate-card` ⇒ A's 2; `?active=false` ⇒ A's inactive; `?inStock=false`/`?q=arhar` (alias substring, case-insensitive, native script `q=अरहर`) filter correctly; **never** B's rows |
| RC-03 | `put_updatesFields_noHistoryWhenRateUnchanged` | IT | `PUT /api/rate-card/{aItem}` same rate, new aliases, `active:true` | 200; `rate_history` count unchanged; `updated_at` advanced |
| RC-04 | `put_rateChange_appendsHistory_andNeverTouchesSnapshots` | IT | A has finalized parchi line with `unit_rate_snapshot=24.00`; `PUT` rate→26.50 `reason:"mandi"` | 200; `rate_history(old 24.00,new 26.50,changed_by a.userId,reason)`; **`parchi_lines.unit_rate_snapshot` still 24.00** |
| RC-05 | `patchStock_togglesInStock` | IT | `PATCH …/{aItem}/stock {"inStock":false}` | 200; `in_stock=FALSE`; reflected in public lookup (PUB-02) |
| RC-06 | `delete_isSoftDelete_204` | IT | `DELETE /api/rate-card/{aItem}` | 204; row exists, `active=FALSE` (FKs from `parchi_lines`/`rate_history` intact); default list excludes it |
| RC-07 | `history_newestFirst_max50` | IT | 60 changes | `GET …/{id}/history` ⇒ 50 rows, descending `changedAt`; DTO fields `id, oldRate, newRate, changedBy, reason, changedAt` |
| RC-08 | `create_duplicateCanonicalName_409` | IT | POST "Toor Dal" twice as A | 409 `Already exists` (needs P-2); **B** may create the same name ⇒ 201 |
| RC-09 | `create_validation_400` (`@ParameterizedTest`) | IT | rate `0`, `-1`, `0.001`, `"abc"`, `100000000.00`; `baseUnit` `"LB"`/missing; `canonicalName` blank / 81 chars; `reason` 256 chars; `aliases` whose JSON > 1000 chars, non-string entries, > N entries | 400 `field: msg`; **no row** (DB `ck_rci_*` never reached ⇒ no 500) |
| RC-10 | `create_unknownFieldRejected_400` | IT | extra `"shopId": b.shopId`, `"id": 1`, `"active": false` on POST | 400 `Malformed or invalid request`; nothing inserted in either shop |
| RC-11 | `aliases_normalizedAndDeduped` | U/IT | `[" Aloo ","aloo","ALOO","आलू","आलू"]` | stored NFC, trimmed, case-folded (`Locale.ROOT`), deduped ⇒ `["aloo","आलू"]` |
| RC-12 | `rateScaleAlwaysTwo` | IT | POST `44`, `44.5` | stored `44.00`/`44.50`; response numeric value equal, scale 2 |
| RC-13 | `unauthenticated_andBadJwt_401` | IT | none / `alg=none` / expired / wrong key | 401 clean JSON on **every** rate-card route (one `@ParameterizedTest` over the route list) |
| RC-14 | `jwtForUserWithoutShopOrCustomerRole_401` | IT | `sub` of user w/o shop; user row `role=CUSTOMER` | 401, never 500 |
| SEC-ROLE-01 | `rateCardRoutesRequireShopkeeperRole` (P-9) | IT | principal with other role authority (via `spring-security-test` `SecurityMockMvcRequestPostProcessors.user().roles("CUSTOMER")`) | 403 (after matcher is added) |

### A2 Tenant isolation / IDOR — each case asserts **404 and `snapshot(bItem)` identical before/after**
| ID | Method | Request (as **A**, targeting **B's** `bItem`) | Expected |
|---|---|---|---|
| IDOR-01 | `a_cannotReadB` (list-then-get) | `GET /api/rate-card/{bItem}` is not a contract route ⇒ use `GET …/{bItem}/history` | 404; body ≡ body for `…/999999/history` (`Json.normalizedError`) |
| IDOR-02 | `a_cannotUpdateB` | `PUT /api/rate-card/{bItem}` valid body, rate `1.00` | 404; B row unchanged (rate `27.50`, `updated_at`) |
| IDOR-03 | `a_cannotToggleBStock` | `PATCH /api/rate-card/{bItem}/stock` | 404; `in_stock` unchanged |
| IDOR-04 | `a_cannotDeactivateB` | `DELETE /api/rate-card/{bItem}` | 404; `active` still TRUE |
| IDOR-05 | `a_cannotReadBHistory` | `GET /api/rate-card/{bItem}/history` | 404; `rate_history` count unchanged |
| IDOR-06 | `listNeverContainsB` | `GET /api/rate-card?active=false` & default & `?q=onion` | no B item/alias even when `q` matches B's name |
| IDOR-07 | `bodyShopIdRejected` | A `POST`/`PUT` with `"shopId": b.shopId` | 400 unknown property; `COUNT(*) WHERE shop_id=b.shopId` unchanged |
| IDOR-08 | `forgedJwtClaims` | JWT for A with extra claims `shopId=b.shopId`, `role=ADMIN` | `shopId` claim ignored (A's data only); `role=ADMIN` ⇒ 401 (`JwtService.ALLOWED_ROLES`) |
| IDOR-09 | `sequentialIdSweep` | A calls `PUT …/{id}` and `GET …/{id}/history` for ids `1..max+10` | 200 only on A's ids; all others 404 with **identical** normalized body (B's ids indistinguishable from unused ids) |
| IDOR-10 | `repositoryAlwaysTenantScoped` | S: `repo.findByIdAndShopId(bItem, a.shopId)` | empty; reflection test: every public `RateCardService` method signature includes `shopId` (or `AuthUser`) — no bare `findById` call path |
| IDOR-11 | `parchiLineCannotReferenceForeignItem` | A `POST /api/parchis` (walk-in) / guest create on A's slug with `lines[].rateCardItemId = bItem` | treated as **unmatched** exactly like a non-existent id (`MISSING_RATE`, `rate_card_item_id NULL`, no B price/name in response) — contract: "server ALWAYS looks up items belonging to slug's shop" |
| IDOR-12 | `historyChangedByIsPrincipal` | A `PUT` with `"changedBy": b.userId` | 400 unknown property; stored `changed_by = a.userId` |

---

## 5. Matrix B — Public `/p/:shopSlug` lookup + opaque `guestToken` hash verification  *(Stage 2, contract §2.2–2.3)*

`/p/:shopSlug` is the SPA route; backend routes are the four exact public patterns in the contract (GET shop, POST parchis, GET parchi/{id}, POST parchis/parse). **Classes:** `publicapi.PublicShopLookupIT`, `publicapi.GuestParchiIT`, `publicapi.PublicSecurityIT`, `parchi.GuestTokenServiceTest` (U), `parchi.ParchiOrderRepositoryTest` (S), `security.RateLimitIT`.

### B1 Slug lookup (`PublicShopLookupIT`)
| ID | Method | Setup/request | Expected |
|---|---|---|---|
| PUB-01 | `lookup_validSlug_200_noAuth` | A slug `sharma-kirana`, A: 2 active items, 1 inactive; B: items. `GET /api/public/shops/sharma-kirana` | 200 `PublicShopResponse` with **exactly** keys `shopSlug, shopName, whatsappNumber, address, roundOffMode, items[{id, canonicalName, aliases, baseUnit, ratePerBaseUnit, isLoose, inStock}]`; items = A's **active** only; response **never** contains `ownerUserId`, `udhaarDefaultLimit`, `varianceThresholdPct`, shop `id`, `defaultLanguage`(not in contract), B's data (assert full key-set via `assertThat(keys).containsExactlyInAnyOrder(...)`) |
| PUB-02 | `lookup_reflectsStockAndRateChanges` | RC-05 / RC-04 changes | `inStock:false` shown; new rate shown; inactive item absent |
| PUB-03 | `lookup_unknownSlug_404_clean` | `GET /api/public/shops/nope` | 404 + `assertCleanError` |
| PUB-04 | *(dropped — P-10, no `shops.active`)* | | |
| PUB-05 | `slug_caseInsensitive` | `GET …/KUMAR-Store` | 200 (input lower-cased; DB enforces lowercase via `ck_shops_slug`) |
| PUB-06 | `slug_hostilePayloads_neverCrash` (`@ParameterizedTest`) | `' OR 1=1 --`, `%27%20OR%201%3D1--`, `../../etc/passwd`, `%00`, `<script>alert(1)</script>`, 101-char, 5 000-char, emoji, `क` | 404 (or 400) — **never 200/500**; `COUNT(*)` of `shops`,`users`,`rate_card_items` unchanged; payload not echoed |
| PUB-07 | `lookup_headers` | PUB-01 | `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, JSON content-type, no `Set-Cookie`; with `Origin: https://evil.example` no `Access-Control-Allow-Origin` |
| PUB-08 | `lookup_ignoresBearer` | with B's bearer | result depends only on slug |
| PUB-SEC-01 | `onlyContractPublicRoutesOpen` | unauthenticated: the 4 contract routes ⇒ reachable (non-401); `GET /api/public/anything-else`, `GET /api/public/shops` (no slug), `DELETE /api/public/shops/x`, `GET /api/rate-card`, `GET /api/parchis`, `GET /api/udhaar`, `POST /api/parchis/parse` | everything non-contract ⇒ 401/405/404, **not 200** (guards against re-adding the wildcard `/api/public/**` that Stage 1 removed) |

### B2 Guest parchi + token (`GuestTokenServiceTest`, `GuestParchiIT`, `ParchiOrderRepositoryTest`)
**Token spec asserted:** `SecureRandom` 32 bytes → Base64URL without padding (43 chars, `^[A-Za-z0-9_-]{43}$`); stored `guest_token_hash` = lowercase hex SHA-256 (64 chars) of the token string; unique index; raw token returned **once** (201 only); verification via `MessageDigest.isEqual` on hash bytes (contract).
| ID | Method | Layer | Setup/request | Expected |
|---|---|---|---|---|
| GT-01 | `generate_is256bitUrlSafeUnique` | U | 10 000 tokens | 43 chars, regex ok, no duplicates |
| GT-02 | `hash_matchesIndependentSha256` | U | known vector SHA-256(`abc`)=`ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad`; plus random tokens vs `Hashes.sha256Hex` | equal; 64 lowercase hex |
| GT-02b | `verify_acceptsOnlyMatchingToken` | U | `verify(token, storedHash)` for match / 1-char-different / empty / null / hash-as-token | true only for the match; no exception |
| GT-03 | `create_201_returnsTokenOnce_storesOnlyHash` | IT | `POST /api/public/shops/sharma-kirana/parchis` with the contract body (`customerName`, `customerPhone:"9876543210"`, `rawParchiText`, `lines:[…]`) | 201; body has `guestToken` (43 chars), `id`, `status`, `estimatedSubtotal`, `duplicateWarning`, `warnings`, `lines[]`, `whatsappShareUrl`, `createdAt`; row: `origin='PUBLIC'`, `shop_id=A`, `payment_status='UNPAID'`, `version=0`, `guest_token_hash = sha256Hex(guestToken)` and `≠ guestToken`; `status='ESTIMATED'` (or `'DRAFT'` if any line `MISSING_RATE`) |
| GT-04 | `rawTokenNeverPersistedAnywhere` | IT | after GT-03 iterate `information_schema.columns` and scan every text/varchar column of every table | token appears in **no** column (incl. `raw_parchi_text`, `audit_logs.metadata_json`) |
| GT-05 | `serverPricesLines_clientPricesRejected` | IT | body with `unitRateSnapshot`/`estimatedLineTotal`/`status` fields ⇒ 400; honest body ⇒ `unit_rate_snapshot` = catalog rate, `estimated_line_total` computed: 0.500 kg × 160.00 = 80.00; `AMOUNT_INR` 50 ⇒ 50.00 | as stated; client numbers never stored |
| GT-05b | `unmatchedOrInactiveItem_missingRate` | IT | `rateCardItemId` null / unknown / inactive / foreign shop | `line_status='MISSING_RATE'`, `rate_card_item_id NULL`, `unit_rate_snapshot NULL`; `AMOUNT_INR` line total `50.00` (decision D-5); parchi `status='DRAFT'`; `warnings` lists unmatched |
| GT-06 | `rawTokenNeverLogged` | IT | `OutputCaptureExtension` over GT-03 + GT-07 | captured logs contain neither the token nor the `X-Parchi-Token` value |
| GT-07 | `read_withValidToken_200` | IT | `GET /api/public/shops/sharma-kirana/parchis/{id}` + `X-Parchi-Token` | 200 read-only view (`lines`, estimate/final bill), **no** `guestToken`/`guest_token_hash`/`contentHash`/`shopId`; `Cache-Control: no-store` |
| GT-08 | `read_badToken_uniform` (`@ParameterizedTest`) | IT | **missing** header ⇒ **401**; **invalid** token cases ⇒ **404**: wrong value, last char flipped, +trailing space, 42/44 chars, empty string, SQLi `' OR '1'='1`, 10 000-char value, the stored **hash** replayed as token, valid token for a **different parchi id**, valid token against **another shop's slug**, unknown id | 401 for missing, 404 (same normalized body) for every invalid; never 500 (P-3); never distinguishes "id exists" from "id doesn't" |
| GT-09 | `enumerationImpossible` | IT | parchis P1 (T1, shop A), P2 (T2, shop B). Sweep ids `1..N` with no token, with T1, with T2 against each slug | token missing ⇒ 401 for all ids alike; T1 ⇒ 200 only for `(A,P1)`, 404 for every other `(slug,id)`; T2 likewise; no response ever contains the other's `customerName/phone/rawParchiText`; response times not asserted |
| GT-10 | `tokenOnlyInHeader` | IT | `GET …/parchis/{id}?token=<valid>` / token as path suffix / `Authorization: Bearer <guestToken>` | 401/404 (never 200) |
| GT-10b | `guestTokenUnusableOnShopkeeperRoutes` | IT | `GET /api/parchis`, `GET /api/parchis/{id}`, `PUT …/reconcile` with `X-Parchi-Token: T1` | 401 |
| GT-11 | `uniqueIndexOnTokenHash` | S | two rows with same hash | `DataIntegrityViolationException`; many `NULL` hashes (origin `SHOP`) allowed |
| GT-12 | `create_validation_400` (`@ParameterizedTest`) | IT | `customerName` blank / 81 chars (contract: `@NotBlank @Size(max=80)`); `customerPhone` `"123"`, `"abc"`, 16 digits (`^[0-9]{10,15}$`); `rawParchiText` 2001 chars; `lines` empty / 51 lines; `requestedQty` `0`/`-1`; `requestedType:"WEIGHT2"`; unknown props `status`, `guestTokenHash`, `shopId`, `origin` | 400; no row |
| GT-13 | `create_unknownSlug_404_noRow` | IT | slug `nope` | 404 |
| GT-14 | `xssInName_andText_storedInert` | IT | name `<script>alert(1)</script>`, raw text `<img src=x onerror=alert(1)>` | 201; stored verbatim as data; JSON content-type + `nosniff`; `whatsappShareUrl` has them percent-encoded; no 500 |
| GT-15 | `duplicateDetection_15min` | IT | same phone + same lines (order-shuffled, `"१ kg aloo"` vs `"1 kg ALOO"`) twice; second created with `created_at` of first moved to **−14 min** then **−16 min** via SQL (inject `Clock` or UPDATE) | −14 min ⇒ 201 with `duplicateWarning:true` (never silently dropped; both rows exist); −16 min ⇒ `duplicateWarning:false`; different phone / different shop ⇒ false; `content_hash` = 64 hex, equal for equal normalized content |
| GT-16 | `publicCreate_isRateLimited` | IT (`RateLimitIT`, own context via `@TestPropertySource`/low limit) | N+1 `POST …/parchis` from same remote addr (`setRemoteAddr`) | 429 clean `ApiError` JSON for request N+1; different addr unaffected; `POST …/parchis/parse` same (P-11) |
| GT-17 | `idempotencyKey` | IT | same `Idempotency-Key` twice | pin D-8: exactly **one** parchi row; second response is 200/201 replay **without** a new token (contract only says "optional" header) |

---

## 6. Matrix C — 12-language deterministic parser (Stage 3, contract §3)

**Classes (`com.parchiflow.parser`):** `NumeralNormalizerTest`, `UnitLexiconTest`, `FractionWordsTest`, `BudgetModeTest`, `AliasIndexTest`, `ShorthandParserTest`, `ShorthandParserHostileInputTest` (all U), `ParseEndpointIT` (IT: both parse routes).
**Data-driven:** `src/test/resources/parser/lexicon-vectors.csv` (`lang,script,input,expectedQty,expectedUnit,expectedType,review`) via `@CsvFileSource`. `review=OK` rows are authoritative; `review=NATIVE_REVIEW` rows run in CI but are queued for the Stage-5 Language Audit before being treated as truth. **Hinglish/Hindi/English rows are authoritative for MVP; other-language words below are proposed seed lexicon.**

**Contract asserted (response `parsedLines[i]`):** `lineIndex, rawLineText, normalizedText, rateCardItemId, canonicalName, requestedType, requestedQty (scale 3), requestedUnit, unitRateSnapshot, estimatedLineTotal, lineStatus, confidence ∈ {HIGH,MEDIUM,LOW}, warnings[]` + top-level `estimatedSubtotal`, `unmatchedCount`. Pure function of `(rawText, shop rate card)`: no I/O, clock, randomness, locale (`Locale.ROOT`); **no LLM call** (`AppProperties.ai().enabled()` false asserted). Matching = alias/canonical exact → then **deterministic** prefix fallback (contract) with lower `confidence`.

### C0 Team corpus as primary data source (`CorpusDrivenParserTest`, U)
`team-artifacts/multilang_parser_corpus.json` (copied by the build owner to `src/test/resources/parser/multilang_parser_corpus.json`; **read-only reference — not modified by this plan**) contains: `indic_digits.flat_map` (90 chars, 9 scripts), `fractions_and_quantities.flat_token_to_value` (303 tokens) + `per_language_token_to_value` (12 languages), `units.alias_to_unit` (142), budget triggers/currency words/regex (67 words, 11 markers), `canonical_grocery_aliases` (60 items, `aliasesByLang` for all 12 languages) and **98 `test_cases`** (83 single-item `expected{}`, 15 multi-item `expectedItems[]`) distributed `hinglish 24, hi 14, en 11, ta 8, mr 7, bn 6, te/gu/ml/pa 5, kn/or 4`; categories `fraction 31, budget 15, native_digits 11, compound_fraction 9, wa_me_multiline 9, code_mixed 5, unmatched 4, ambiguous 4, plain_*, count, packet, dozen, no_qty, wa_me_url_encoded 2`.
| ID | Test | Layer | What it asserts |
|---|---|---|---|
| CORP-01 | `everyTestCase_parsesAsExpected` (`@ParameterizedTest @MethodSource` over all 98; display name `"<id> [<language>/<category>] <input>"`) | U | with a fixture rate card built from `canonical_grocery_aliases` (all languages' aliases): result `itemKey`, `qty` (compared with `BigDecimal.compareTo`), `unit` (after PKT→PCS), `budgetRupees`, `matched` equal the corpus `expected`/`expectedItems` (order-sensitive for multi-item) |
| CORP-02 | `coverageOfLanguages` | U | asserts `{test_cases.language} == {en,hinglish,hi,bn,mr,ta,te,gu,kn,ml,pa,or}` == `metadata.supportedLanguages` == the 12 codes in `ck_shops_lang` (single source of truth across backend CHECK, frontend `LANGUAGES`, and corpus — fails the build if any drifts; **corpus has no Assamese**, supporting P-13) |
| CORP-03 | `digitMap_matchesUnicode` | U | for each of `indic_digits.flat_map` entries: `Character.digit(ch,10) == mapped value` and `NumeralNormalizer` maps it (cross-validates the corpus *and* the Java normalizer) |
| CORP-04 | `fractionTokens_matchLexicon` | U | every `flat_token_to_value` entry resolves identically through `UnitLexicon` (303 tokens incl. `paav 0.25, aadha 0.5, pauna 0.75, sawa 1.25, dedh 1.5, dhai 2.5, पाव, आधा, सवा, डेढ़, அரை, கால்`); no token maps to two different values within one language (`per_language_token_to_value` consistency) |
| CORP-05 | `aliasUniquenessAcrossItems` | U | the 1 485 aliases are unique across items after NFC+lowercase (corpus claims validation; fail on duplicate) — implements decision D-7 |
| CORP-06 | `genericWordsNeverMatch` | U | each `metadata.ambiguous_generic_terms` entry alone ⇒ `matched=false` (`dal`, `tel`, `oil`, `masala`…), but `toor dal`/`arhar dal` ⇒ matched |
| CORP-07 | `budgetRegexEquivalence` | U | the corpus `budget_triggers.regex_patterns` (`prefix_amount`/`suffix_amount`) agree with the Java budget detector on all 15 `budget` cases + the 14 `examples` (`₹50 ka`, `rs 50 ki`, `50 रुपये का`, `५० रुपयांचा`, `৫০ টাকার`, `௫௦ ரூபாய்க்கு`, `౫౦ రూపాయల`, `૫૦ રૂપિયાનું`, `೫೦ ರೂಪಾಯಿಯ`, `൫൦ രൂപയുടെ`, `੫੦ ਰੁਪਏ ਦਾ`, `୫୦ ଟଙ୍କାର`, `100/-`) |
| CORP-08 | `waMeCases_useGoldenEncoding` | U | the 9 `wa_me_multiline` cases: `WhatsAppLinkBuilder.build(null, input)` equals the corpus `waMeUrl` **byte-for-byte** (I verified all 9 equal RFC 3986 percent-encoding with `%20`/`%0A`); the 2 `wa_me_url_encoded` cases: decode(`text=`) equals `decodedText` and the parser yields `expectedItems` |
| CORP-09 | `usedInHttpLayer` | IT | 10 representative corpus cases (1 per language group) via `POST /api/parchis/parse` for tenant A whose card is seeded from the corpus items; response `parsedLines[].canonicalName/requestedQty` consistent with corpus |

The hand-written matrices C1–C6 below remain as the **readable spec / extension set** (hostile input, boundaries, contract-field assertions) and add language words not in the corpus; where a row duplicates a corpus case the corpus wins.

### C1 Numerals (`NumeralNormalizerTest`) — verified digit blocks (each = 10 consecutive code points, `Character.digit` 0–9)
| ID | Script (langs) | Digits (block) | `25` written natively |
|---|---|---|---|
| NUM-01 | Devanagari (hi, mr) | `०१२३४५६७८९` U+0966–096F | `२५` |
| NUM-02 | Bengali (bn) | `০১২৩৪৫৬৭৮৯` U+09E6–09EF | `২৫` |
| NUM-03 | Gurmukhi (pa) | `੦੧੨੩੪੫੬੭੮੯` U+0A66–0A6F | `੨੫` |
| NUM-04 | Gujarati (gu) | `૦૧૨૩૪૫૬૭૮૯` U+0AE6–0AEF | `૨૫` |
| NUM-05 | Odia (or) | `୦୧୨୩୪୫୬୭୮୯` U+0B66–0B6F | `୨୫` |
| NUM-06 | Tamil (ta) | `௦௧௨௩௪௫௬௭௮௯` U+0BE6–0BEF | `௨௫` |
| NUM-07 | Telugu (te) | `౦౧౨౩౪౫౬౭౮౯` U+0C66–0C6F | `౨౫` |
| NUM-08 | Kannada (kn) | `೦೧೨೩೪೫೬೭೮೯` U+0CE6–0CEF | `೨೫` |
| NUM-09 | Malayalam (ml) | `൦൧൨൩൪൫൬൭൮൯` U+0D66–0D6F | `൨൫` |
| NUM-10 | Latin (en, hinglish) | `0–9` | `25` |
All ⇒ `"25"`. Further: **NUM-11** Arabic-Indic `٢٥` & full-width `２５` ⇒ `25`; **NUM-12** mixed scripts in one number (`२5`, `1৫`) ⇒ `25`/`15` (pin D-4); **NUM-13** decimals `१.५`→`1.5`, `.5`→`0.5`, `5.`→`5`, `१,०००`→`1000` (comma-decimal policy D-4); **NUM-14** invalid `१.२.३`, `--5`, `5e3`, `०`, `-२`, `NaN` ⇒ `UNPARSED`/not a quantity (`ck_pl_qty` requires `> 0`); **NUM-15** digits adjacent to ZWJ/ZWNJ/combining marks still normalized.

### C2 Fractions & units (`FractionWordsTest`, `UnitLexiconTest`, `ShorthandParserTest`)
**Semantics fixed (contract §3 + kirana convention):** `paav/pao/पाव`=¼ (250 g), `aadha/आधा/half`=½, `pauna/paun/पौन/पौना`=¾, `sawa/sava/सवा`=1¼, `dedh/डेढ़`=1½, `dhai/ढाई`=2½, `sade X`=X+½; unit omitted + weight item ⇒ KG; units `kg/kilo/किलो`, `g/gm/gram/ग्राम`, `l/ltr/litre/लीटर`, `ml`, `pcs/packet/पैकेट/piece`, `dozen/darjan/दर्जन`=12 PCS. Item for all rows: `Potato` (`KG`, 24.00; aliases in C4).

Hinglish/English core (`@CsvSource`, authoritative):
| ID | Input | qty / unit / type |
|---|---|---|
| FR-01 | `paav aloo` / `pao aloo` | 0.250 KG WEIGHT |
| FR-02 | `aadha kilo aloo` | 0.500 KG |
| FR-03 | `pauna kilo aloo` / `paun kilo aloo` | 0.750 KG |
| FR-04 | `sawa kilo aloo` / `sava kilo aloo` | 1.250 KG |
| FR-05 | `dedh kilo aloo` | 1.500 KG |
| FR-06 | `dhai kilo aloo` | 2.500 KG |
| FR-07 | `2 paav aloo` | 0.500 KG |
| FR-08 | `sade teen kilo aloo` | 3.500 KG |
| FR-09 | `250 gm aloo`, `250g aloo`, `250 GRAM aloo` | 0.250 KG (exact `BigDecimal`; never float) |
| FR-10 | `1/2 kg aloo`, `½ kg aloo`, `0.5kg aloo`, `.5 kg aloo` | 0.500 KG |
| FR-11 | `1½ kg aloo`, `1 1/2 kg aloo` | 1.500 KG |
| FR-12 | `aloo 2 kg`, `2 kg aloo`, `aloo - 2kg`, `aloo: 2 kg` | 2.000 KG |
| FR-13 | `12 anda` (PCS), `1 dozen anda`, `dedh dozen anda`, `2 packet maggi` | 12 / 12 / 18 / 2 PCS COUNT |
| FR-14 | `1 litre doodh`, `aadha litre doodh`, `500 ml doodh` | 1.000 / 0.500 / 0.500 L VOLUME |
| FR-15 | `AALOO  Kilo ,  2` (case/space/comma) | deterministic match, same result twice |

Native-script matrix (`UnitLexiconTest#nativeFractions`; each row = `¼, ½, ¾, 1¼, 1½, 2½` where the language has the word):
| ID | Lang | Words under test | Expected qty (kg) | review |
|---|---|---|---|---|
| FR-HI | hi | `पाव`, `आधा`, `पौन/पौना`, `सवा`, `डेढ़` (+ `डेढ` w/o nukta), `ढाई` — e.g. `आधा किलो आलू`, `२ किलो आलू` | .25 .5 .75 1.25 1.5 2.5 ; `२ किलो`=2 | OK |
| FR-MR | mr | `पाव`, `अर्धा`, `पाऊण`, `सव्वा`, `दीड`, `अडीच` + `किलो` | same | NATIVE_REVIEW |
| FR-GU | gu | `પાવ`, `અડધો`, `પોણો`, `સવા`, `દોઢ`, `અઢી` + `કિલો` | same | NATIVE_REVIEW |
| FR-PA | pa | `ਪਾ/ਪਾਅ`, `ਅੱਧਾ`, `ਪੌਣਾ`, `ਸਵਾ`, `ਡੇਢ`, `ਢਾਈ` + `ਕਿੱਲੋ` | same | NATIVE_REVIEW |
| FR-BN | bn | `পোয়া`, `আধা`, `পৌনে`, `সওয়া`, `দেড়`, `আড়াই` + `কেজি` | same | NATIVE_REVIEW |
| FR-TA | ta | `கால்`, `அரை`, `முக்கால்`, —, `ஒன்றரை`, `இரண்டரை` + `கிலோ` | .25 .5 .75 — 1.5 2.5 | NATIVE_REVIEW |
| FR-TE | te | `పావు`, `అర`, `ముప్పావు`, —, `ఒకటిన్నర`, `రెండున్నర` + `కిలో` | .25 .5 .75 — 1.5 2.5 | NATIVE_REVIEW |
| FR-KN | kn | `ಪಾವು/ಕಾಲು`, `ಅರ್ಧ`, `ಮುಕ್ಕಾಲು`, —, `ಒಂದೂವರೆ`, `ಎರಡೂವರೆ` + `ಕಿಲೋ`/`ಕೆ.ಜಿ.` | .25 .5 .75 — 1.5 2.5 | NATIVE_REVIEW |
| FR-ML | ml | `കാൽ`, `അര`, `മുക്കാൽ`, —, `ഒന്നര`, `രണ്ടര` + `കിലോ` | .25 .5 .75 — 1.5 2.5 | NATIVE_REVIEW |
| FR-OR | or | `୨ କିଲୋ`(hard OK = 2.0), `ଅଧା` (.5), `ଦେଢ଼` (1.5), `ଅଢ଼େଇ` (2.5), `ପାଆ` (.25) | listed | NATIVE_REVIEW (least certain) |
| FR-EN | en | `half kg`, `quarter kilo`, `three quarter kg`, `one and a half kg`, `2.5 kg` | .5 .25 .75 1.5 2.5 | OK |
Extra: **UNIT-01** unit tokens case-insensitive & NFC; **UNIT-02** `250 gm` on `KG` item = `0.250`, on `G` item = `250.000` (scale 3 always); **UNIT-03** incompatible unit (`2 litre aloo` on KG item) ⇒ `LOW` confidence + warning / not silently converted; **UNIT-04** qty cap: reject > 9 999.999 (`DECIMAL(10,3)` safety) and `0`.

### C3 Budget mode (`BudgetModeTest`) → `requestedType=AMOUNT_INR, requestedQty=<amount>, requestedUnit="INR"`
| ID | Input | Expected |
|---|---|---|
| BUD-01 | `₹50 ka dhaniya` | AMOUNT_INR 50.000, item dhaniya |
| BUD-02 | `50 rs ka dhaniya`, `50 rs. ka dhaniya`, `Rs 50 ka dhaniya`, `Rs50 ka dhaniya`, `50 rupay ka dhaniya`, `50 rupaye ka dhaniya`, `50 ka dhaniya`, `50 takar dhaniya`, `dhaniya ₹50 ka`, `dhaniya 50 rs` | same (contract §3 prefixes/suffixes `₹50`, `Rs 50`, `50 rs`, `50 रुपये का`, `50 ka`, `50 takar`, `50 rupay`) |
| BUD-03 | `₹५० का धनिया`, `५० रुपये का धनिया` (hi) | 50 AMOUNT_INR, alias `धनिया` |
| BUD-04 | native currency/particles (CSV, NATIVE_REVIEW): bn `৫০ টাকার ধনেপাতা`; ta `௫௦ ரூபாய்க்கு கொத்தமல்லி`; te `₹౫౦ కొత్తిమీర`; gu `₹૫૦ ના ધાણા`; mr `₹५० चे कोथिंबीर`; kn `₹೫೦ ಕೊತ್ತಂಬರಿ`; ml `₹൫൦ ന്റെ മല്ലിയില`; pa `₹੫੦ ਦਾ ਧਨੀਆ`; or `₹୫୦ ର ଧନିଆ` | 50 AMOUNT_INR; item resolved **only via alias** (language-agnostic), else `MISSING_RATE` |
| BUD-05 | `₹0 ka x`, `₹-5 ka x`, `₹50 ka` (no item), `₹100000000 ka x` | `UNPARSED`/warning; amount ≤ 99 999 999.99 |
| BUD-06 | `₹50.555 ka x` | estimated total = `50.56` (HALF_UP to DECIMAL(10,2) per contract) |
| BUD-07 | unmatched budget line, parse preview | `lineStatus=MISSING_RATE`, `estimatedLineTotal=50.00`, counted in `unmatchedCount` (D-5) |
| BUD-08 | `50 gm aloo` vs `₹50 aloo` | `50 gm` = 0.050 KG weight; amount only with explicit currency marker |

### C4 Cross-script alias matching (`AliasIndexTest`)
Item `Potato` (canonical) + aliases (illustrative, NATIVE_REVIEW): `aloo, aalu, आलू, আলু, ஆலு, உருளைக்கிழங்கு, బంగాళదుంప, બટાકા, बटाटा, ಆಲೂಗಡ್ಡೆ, ഉരുളക്കിഴങ്ങ്, ਆਲੂ, ଆଳୁ`.
| ID | Case | Expected |
|---|---|---|
| ALI-01 | `1 kg <alias>` for each alias (13 params) | `MATCHED`, `confidence=HIGH`, item Potato, qty 1.000 KG |
| ALI-02 | canonical `potato`/`POTATO`/` Potato ` | match |
| ALI-03 | alias **absent** and not a prefix of any alias (`batata`) | `MISSING_RATE`, `rateCardItemId=null`, warning `Item not found in shop rate card` |
| ALI-04 | **no prefix fallback** (corpus rule, P-17d): `alo` alone; `dal`/`tel` alone (generic) | `MISSING_RATE` + warning `ambiguous_generic`/not found; deterministic ×100 (contract §3 "prefix fallback" is **not** adopted for MVP — pin D-6) |
| ALI-05 | NFC vs NFD, with/without ZWNJ/ZWJ | same match (keys normalized both sides) |
| ALI-06 | one alias on two items (rate-card write) | **rejected at write** with 409 (corpus: aliases unique across items — D-7); index never contains duplicates |
| ALI-07 | longest-match: `dal` vs `dal makhani` | longest wins |
| ALI-08 | **tenant-scoped index**: A's parse never matches B-only aliases | `MISSING_RATE` |
| ALI-09 | inactive item | not matched; `in_stock=false` item matched but flagged (`warnings`) |
| ALI-10 | corrupt `aliases_json` (`not json`, `null`, `{}`) in DB | item skipped by index, no exception to caller |
| ALI-11 | shared Devanagari (`बटाटा` mr, `आलू` hi) both resolve irrespective of shop `default_language` | match (language is a hint only) |

### C5 Whole-text parsing & endpoint (`ShorthandParserTest#multiLine`, `ParseEndpointIT`)
- **PAR-01** `आधा किलो अरहर दाल\n₹५० का धनिया\n2 packet maggi\nকিছু অজানা আইটেম` (contract example): 4 `parsedLines` in order, `lineIndex` 0..3; line 0 `MATCHED` 0.500 KG; line 1 `AMOUNT_INR` 50; line 2 `COUNT` 2 PCS; line 3 `MISSING_RATE`; `unmatchedCount` consistent; `estimatedSubtotal` = Σ non-null `estimatedLineTotal` with `HALF_UP`.
- **PAR-02** separators `\n`, `\r\n`, `,`, `;`, bullets (`•`, `-`, `1.`, `2)`), danda `।`; blank lines skipped.
- **PAR-03** per-line isolation: a bad line never drops the others.
- **PAR-04** limits: `rawText` blank ⇒ **400**; > 2000 chars ⇒ **400**; > 50 lines ⇒ 400/`warnings`; line > 120 chars (`raw_line_text VARCHAR(120)`) ⇒ line flagged, never silently truncated into the DB.
- **PAR-05** determinism: ×100 identical output; surefire variant with `-Duser.language=tr -Duser.country=TR` (Turkish `İ/ı` casing) gives identical results.
- **PAR-06** `ParseEndpointIT`: `POST /api/public/shops/{slug}/parchis/parse` unauth ⇒ 200, uses **that slug's** rate card only; unknown slug ⇒ 404; `POST /api/parchis/parse` with A's bearer uses A's card (B's aliases never match), without bearer ⇒ 401; prices in response equal catalog snapshot (no client prices accepted); unknown JSON field ⇒ 400; both routes make **zero** external calls (no `RestClient`/`HttpClient` beans in context — assert by context bean lookup).
- **PARSE-RL** public parse rate-limited (GT-16 style) ⇒ 429 `ApiError`.
- **PAR-ASM** *(`@Disabled("pending P-13 language decision")`)*: Assamese rows (Bengali-script digits `০-৯` already covered by NUM-02).

### C6 Malformed / hostile input (`ShorthandParserHostileInputTest` U + same cases through `ParseEndpointIT`)
Expected for all: **no exception, deterministic result, input never executed/interpreted, no stack trace, no 500**; unparseable lines come back `MISSING_RATE`/`LOW` or request ⇒ 400.
| ID | Payload | Extra assertion |
|---|---|---|
| HOS-01 | `""`, `"   "`, `"\n\n\n"`, `null` | HTTP 400 (`@NotBlank`); service-level empty result |
| HOS-02 | `<script>alert(1)</script>`, `2 kg <script>alert(1)</script>`, `<img src=x onerror=alert(1)>` | line `MISSING_RATE`; if echoed only inside JSON string with `Content-Type: application/json` + `nosniff`; 200/400, never 500 |
| HOS-03 | `' OR 1=1 --`, `1 kg aloo'; DROP TABLE users;--`, `" OR ""="` | IT: `COUNT(*)` of `users`,`shops`,`rate_card_items` unchanged; U: alias lookup in-memory / bound params (repository mock `verifyNoMoreInteractions` after index build) |
| HOS-04 | `${jndi:ldap://x}`, `{{7*7}}`, `%s%n%x`, `../../etc/passwd`, `\u0000`, `\u202E`, zero-width chars | no template/format-string evaluation (output never contains `49`/`%`-expansion); NUL stripped/rejected |
| HOS-05 | `0 kg aloo`, `0.0005 kg aloo`, `99999999999 kg aloo`, `1e308`, `NaN`, `Infinity`, `-1 kg aloo`, `1 kg kg aloo`, `kg kg kg` | no `NumberFormatException`/`ArithmeticException` escapes; qty > 0 and ≤ DECIMAL(10,3) range or flagged |
| HOS-06 | 1 MB text, 10 000 lines, 100 000×`९`, `sawa sawa sawa …`, ReDoS strings (`"a"×50+"!"`) | `assertTimeoutPreemptively(500 ms)` in U; HTTP layer rejects > 2000 chars before parsing |
| HOS-07 | emoji/ZWJ, surrogate pairs, lone `\uD800`, combining-mark floods | valid UTF-8 JSON out, no crash |
| HOS-08 | extra JSON props `{"rawText":"1 kg aloo","isAdmin":true,"shopId":1}` | 400 |
| HOS-09 | wrong content-type / invalid JSON | 415 / 400 clean `ApiError` |

---

## 7. Matrix D — Reconcile (weigh-in), rounding, snapshots, optimistic locking, rules  *(Stage 4, contract §4.1–4.2)*

**Classes:** `parchi.PricingCalculatorTest` (U), `parchi.ReconcileServiceTest` (U, Mockito repos), `parchi.ParchiOrderRepositoryTest` (S), `parchi.ReconcileIT`, `parchi.ReconcileOptimisticLockIT`, `rules.RuleEngineTest` (U), `parchi.ParchiTenantIsolationIT`.

**Calculation contract asserted (`PricingCalculator`):** `lineTotal = qtyInBaseUnit × unitRateSnapshot`, `setScale(2, HALF_UP)` (one rounding per line); `actual_subtotal = Σ lineTotal` (OUT_OF_STOCK ⇒ 0.00); `round_off`: `NONE→0.00`, `NEAREST_RUPEE → round(subtotal) − subtotal` (HALF_UP), `FLOOR_RUPEE → floor(subtotal) − subtotal`; `final_payable = actual_subtotal + round_off`; scale 2 everywhere; overflow beyond `DECIMAL(10,2)` (`99 999 999.99`) ⇒ 422, never a DB error.

### D1 Exact arithmetic (U; values verified with Python `Decimal`)
| ID | qty (kg) | rate ₹ | exact product | **line total** | note |
|---|---|---|---|---|---|
| RND-01 | 0.333 | 100.00 | 33.30000 | **33.30** | |
| RND-02 | 0.250 | 45.50 | 11.37500 | **11.38** | `.005` tie ⇒ HALF_UP |
| RND-03 | 0.005 | 1.00 | 0.00500 | **0.01** | tie at smallest unit |
| RND-04 | 0.004 | 1.00 | 0.00400 | **0.00** | |
| RND-05 | 2.675 | 1.00 | 2.67500 | **2.68** | `double` gives 2.67 ⇒ proves no float |
| RND-06 | 0.125 | 33.33 | 4.16625 | **4.17** | |
| RND-07 | 1.505 | 10.00 | 15.05000 | **15.05** | exact |
| RND-08 | 0.333 | 45.50 | 15.15150 | **15.15** | |
| RND-09 | 1.250 | 24.00 | 30.00000 | **30.00** | potato |
| RND-10 | 0.500 | 27.50 | 13.75000 | **13.75** | onion |
| RND-11 | 0.540 | 160.00 | 86.40000 | **86.40** | contract example (0.540 kg toor dal) |
| RND-12 | 0.000 | 80.00 | 0 | **0.00** | out-of-stock |
| RND-13 | 9999.999 | 99999.99 | 999 999 800.00001 | **422** | exceeds DECIMAL(10,2) |
| RND-14 | 0.001 | 0.01 | 0.00001 | **0.00** | |
Plus **RND-15** every result has `scale()==2`; **RND-16** per-line rounding then sum (`15.15 + 11.38 = 26.53`) is the asserted contract; **RND-17** 10 000 random (qty 3 dp, rate 2 dp) pairs vs an independent `BigDecimal` reference.

**Reference parchi:** potato 1.250 @ 24.00 = 30.00; onion 0.500 @ 27.50 = 13.75; sugar 0.333 @ 45.50 = 15.15 ⇒ **subtotal 58.90**.
| ID | mode | subtotal | round_off | final_payable |
|---|---|---|---|---|
| RO-01 | NONE | 58.90 | 0.00 | 58.90 |
| RO-02 | NEAREST_RUPEE | 58.90 | +0.10 | 59.00 |
| RO-03 | FLOOR_RUPEE | 58.90 | −0.90 | 58.00 |
| RO-04 | NEAREST_RUPEE | 123.50 | +0.50 | 124.00 (tie up) |
| RO-05 | NEAREST_RUPEE | 123.49 | −0.49 | 123.00 |
| RO-06 | FLOOR_RUPEE | 123.99 | −0.99 | 123.00 |
| RO-07 | any | 0.00 | 0.00 | 0.00 |

### D2 Estimate → weigh-in → finalize (`ReconcileIT`)
Arrange via SQL: shop A (`variance_threshold_pct 10.00`, `NEAREST_RUPEE`), reference rate card, parchi `ESTIMATED`, `version 0`, 3 lines with `unit_rate_snapshot`/`estimated_line_total` set. All requests `PUT /api/parchis/{id}/reconcile` as A.
| ID | Method | Request | Expected |
|---|---|---|---|
| WI-01 | `saveWeighing_partial` | `{version:0, action:"SAVE_WEIGHING", lines:[{lineId:l1, actualQty:1.300, actualUnit:"KG", lineStatus:"WEIGHED"}]}` | 200; `l1.actual_qty=1.300`, `actual_line_total=31.20`, `line_status=WEIGHED`; order `status=WEIGHING`, **`version=1`** in response and DB; other lines untouched; `estimated_*` columns unchanged |
| WI-02 | `weigh_inGrams_exact` | `actualQty:250, actualUnit:"G"` on KG item @45.50 | stored `0.250` KG, total `11.38` |
| WI-03 | `outOfStock` | `lineStatus:"OUT_OF_STOCK"` | `actual_qty` 0/NULL, `actual_line_total 0.00`, excluded from subtotal; finalize allowed without qty |
| WI-04 | `finalize_cash_fullyPaid` | all lines WEIGHED, `{version:n, action:"FINALIZE", paymentMode:"CASH", paidAmount:59.00}` | 200; `actual_subtotal 58.90`, `round_off 0.10`, `final_payable 59.00`, `finalized_at` set, `payment_status=PAID`, **`status=SETTLED`**; response numbers == DB numbers; `whatsappShareUrl` present |
| WI-05 | `finalize_upi_sameAsCash` | `paymentMode:"UPI"` | as WI-04 |
| WI-06 | `finalize_missingRate_422` | non-OUT_OF_STOCK line with null/0 snapshot or no `actual_qty` | 422 listing lines; DB unchanged |
| WI-07 | `substitution_rules` | `SUBSTITUTED` with active same-shop `substitutedItemId` + note ⇒ 200, snapshot = substitute's **current** rate, total uses it; missing note / missing item ⇒ **400**; inactive item ⇒ 400/422; **B's item id ⇒ 404/400, no change** | as stated |
| WI-08 | `overPourVariance_blocks_unlessOverridden` | requested 0.500 kg, actual 0.600 (+20%) with threshold 10 | `confirmVarianceOverride` absent/false ⇒ **422** naming the flagged line; `true` ⇒ 200. Boundary: +10.00% ⇒ OK (strict `>`); +10.01% ⇒ 422. Applies to `WEIGHT`/`VOLUME` only (COUNT/AMOUNT exempt). Variance computed vs **requested** qty (contract), not vs estimate |
| WI-09 | `finalize_twice` / `weigh_afterSettled_or_cancelled` | repeat call; call on `CANCELLED`/`SETTLED` | 409; DB unchanged |
| WI-10 | `reconcile_validation_400` (`@ParameterizedTest`) | missing `version`; `action` unknown; `actualQty` `-1`/`1.2345`/`10000000`; `actualUnit:"LB"`; `lineId` repeated; `paymentMode:"BITCOIN"`; `paidAmount` negative/3 dp | 400; no change |
| WI-11 | `clientCannotSetTotals` | extra fields `actualLineTotal`, `actualSubtotal`, `finalPayable`, `unitRateSnapshot`, `status` | 400 unknown property |
| WI-12 | `paymentMode_paidAmountConsistency` | CASH with `paidAmount` < `final_payable` | 422 (pin D-9) — never marks `PAID` on a short payment |
| WI-13 | `estimateStableForever` | after WI-01/04 | `estimated_line_total`/`estimated_subtotal` identical to pre-snapshot |
| WI-14 | `partialSave_thenFinalize_sequence` | SAVE (v0→1) then FINALIZE (v1→2) | versions 1, 2; state machine `ESTIMATED→WEIGHING→FINALIZED/SETTLED`; no skipped/illegal transitions (`DRAFT` with `MISSING_RATE` lines cannot finalize until resolved) |

### D3 Budget-mode (`AMOUNT_INR`) reconciliation (`PricingCalculatorTest#budget`, `ReconcileIT`)
Derived display qty = `amount ÷ rate` scale 3 HALF_UP; **billed amount stays the requested rupees** when no actual weight is entered (contract: `estimated_line_total = requested_qty`).
| ID | amount | rate/kg | derived qty | billed | note |
|---|---|---|---|---|---|
| WI-BUD-01 | 50 | 80.00 | 0.625 | **50.00** | exact |
| WI-BUD-02 | 50 | 30.00 | 1.667 | **50.00** (not 50.01) | billed ≠ rounded-qty × rate |
| WI-BUD-03 | 10 | 120.00 | 0.083 | **10.00** (not 9.96) | |
| WI-BUD-04 | 50 | 70.00 | 0.714 | **50.00** (not 49.98) | |
| WI-BUD-05 | 50 @30.00, weighed 1.700 kg | | | actual_line_total **51.00** | weigh overrides budget billing |
| WI-BUD-06 | `AMOUNT_INR` + `MISSING_RATE` + first-time `overrideUnitRate:50.00` (contract exception) | | | snapshot set once = 50.00, then immutable | |

### D4 Rate-snapshot immutability
| ID | Method | Layer | Steps | Expected |
|---|---|---|---|---|
| SNAP-01 | `snapshotCapturedAtCreate` | IT | create parchi when potato = 24.00 | `unit_rate_snapshot = 24.00` |
| SNAP-02 | `catalogChangeDoesNotAffectOpenParchi` | IT | `PUT /api/rate-card/{potato}` → 30.00 **after** estimate; then reconcile 1.000 kg & finalize | `actual_line_total = 24.00`; catalog = 30.00; `rate_history` has the change; a **new** parchi uses 30.00 |
| SNAP-03 | `serviceNeverOverwritesNonNullSnapshot` | U | `ArgumentCaptor<ParchiLine>` over weigh/substitute/re-weigh paths | unchanged **except** the two contract exceptions (SUBSTITUTED ⇒ substitute rate; MISSING_RATE + `overrideUnitRate>0` first time) |
| SNAP-04 | `overrideUnitRate_onMatchedLine_rejectedOrIgnored` | IT | `overrideUnitRate:1.00` on a `MATCHED` line with snapshot | 400/422 (pin) **or** ignored; snapshot unchanged — never applied |
| SNAP-05 | `dbTriggerBlocksSnapshotUpdate` *(Stage 4 hardening; `@EnabledIf` trigger exists)* | S | `UPDATE parchi_lines SET unit_rate_snapshot=1.00` | `DataAccessException` |
| SNAP-06 | `rateHistoryAppendOnly` | S/IT | no code path updates/deletes `rate_history`; repository exposes no delete/update | pass |

### D5 Optimistic locking → `409 Conflict` *(no `@Transactional` on these tests)*
| ID | Method | Layer | Steps | Expected |
|---|---|---|---|---|
| OL-01 | `version_incrementsOnUpdate` | S | save `ParchiOrder` (0) → change → flush | `1` |
| OL-02 | `staleEntity_throwsOptimisticLockingFailure` | S | same row in two `EntityManager`s/`TransactionTemplate`s, both update | second flush ⇒ `ObjectOptimisticLockingFailureException`; DB = first writer |
| OL-03 | `reconcile_staleVersion_409` | IT | read parchi (v0); R1 `SAVE_WEIGHING` v0 ⇒ 200 (v1); R2 `SAVE_WEIGHING` another line with **v0** | **409**, `message = "Parchi was modified concurrently; reload and retry"`, `assertCleanError` (no Hibernate/SQL text); DB: R2's line unchanged, `version=1`, R1 data intact |
| OL-04 | `finalize_staleVersion_409` | IT | weigh (→n+1) then FINALIZE with old `version` | 409; `status` still `WEIGHING`; `final_payable IS NULL`; **no `udhaar_records` row** even with `paymentMode=UDHAAR` (transaction rolled back) |
| OL-05 | `currentVersion_succeeds_returnsNext` | IT | | 200, response `version = prev+1`, usable for next call |
| OL-06 | `missing/negative/future version` | IT | omitted / `-1` / `999` | 400 / 400 / 409 |
| OL-07 | `concurrentFinalize_exactlyOneWins` | IT | 2 threads (`ExecutorService` + `CountDownLatch`) same `version`, `paymentMode=UDHAAR` | exactly one 200 and one 409; one `finalized_at`; **exactly one DEBIT row** |
| OL-08 | `bothLinesDifferentButSameVersion` (P-8) | IT | two reconcile calls touching **different lines** with the same version | second 409 |
| OL-09 | `409_isIdempotentSafe` | IT | repeat the stale request 3× | always 409, never partial writes |
| OL-10 | `cancelledOrSettled_409` | IT | reconcile on `SETTLED`/`CANCELLED` | 409 |

### D6 Parchi queue + tenant isolation (`ParchiTenantIsolationIT`; every case 404 + B's rows unchanged)
| ID | Request (as A vs B's parchi `bp`) | Expected |
|---|---|---|
| PQ-01 | `GET /api/parchis/{bp}` | 404 (body ≡ unknown id) |
| PQ-02 | `PUT /api/parchis/{bp}/reconcile` valid body | 404; B's `version`, totals unchanged |
| PQ-03 | `GET /api/parchis/{bp}/share-url` | 404 |
| PQ-04 | `GET /api/parchis` / `?status=` / `?page=0&size=100` | only A's rows; `size=101` clamped/400; ordered `created_at DESC` |
| PQ-05 | A reconcile own parchi with `lineId` of B's parchi / of another A parchi | 404/400; nothing changes |
| PQ-06 | `POST /api/parchis` (walk-in) | 201; `origin='SHOP'`, `guest_token_hash IS NULL`, `shop_id=A`; body `shopId`/`origin` ⇒ 400 |
| PQ-07 | sequential id sweep on `GET /api/parchis/{id}` | 200 only for A's ids; identical 404 elsewhere |

### D7 Rule engine (L1 guardrails; `RuleEngineTest`, U)
| ID | Rule | Input | Expected |
|---|---|---|---|
| D-RULE-01 | `DuplicateParchiRule` | see GT-15 (15-minute window, warn not drop) | warning flag only |
| D-RULE-02 | `MissingRateRule` | FINALIZE with unpriced line | 422 (WI-06) |
| D-RULE-03 | `SubstitutionRule` | see WI-07 | 400 |
| D-RULE-04 | `OverPourVarianceRule` | see WI-08 | 422 unless override |
| D-RULE-05 | `UdhaarLimitRule` | balance 1 500.00 + DEBIT 600.00, limit `2000.00` | 422 `UDHAAR_LIMIT_EXCEEDED`; exactly `2000.00` allowed; `2000.01` rejected; `overrideLimit:true` allows (manual `POST /api/udhaar`) |
| D-RULE-06 | engine purity | same inputs ⇒ same ordered violations; time injected via `Clock` |

---

## 8. Matrix E — Udhaar + `wa.me`  *(Stage 4, contract §4.3–4.4)*

### 8.1 Udhaar (`udhaar.UdhaarServiceTest` U, `udhaar.UdhaarRecordRepositoryTest` S, `udhaar.UdhaarIT`, `udhaar.UdhaarTenantIsolationIT`)
Per `(shop_id, customer_ref)` ledger; DEBIT = owed, CREDIT = repayment; `balance_after` server-only. Contract formulas: DEBIT ⇒ `prev + amount`; CREDIT ⇒ `max(0, prev − amount)` but CREDIT > balance ⇒ 422. Ledger is append-only (P-15).
| ID | Method | Layer | Setup / request | Expected |
|---|---|---|---|---|
| UD-01 | `reconcileUdhaar_createsDebit` | IT | finalize reference parchi (`final_payable 59.00`) with `paymentMode:"UDHAAR"` | 1 `udhaar_records` DEBIT: `amount 59.00`, `balance_after 59.00`, `parchi_order_id` set, `shop_id=A`, `customer_ref` matches `^cust_[0-9a-f]{8}$` (stable for same phone), `status=OPEN`; parchi `payment_status=UNPAID`, **`status=FINALIZED`** |
| UD-02 | `partialPayment_debitForRemainder` | IT | `paymentMode:"PARTIAL", paidAmount:20.00` | DEBIT `39.00`; `payment_status=PARTIAL`, `status=FINALIZED` |
| UD-03 | `manualDebit_post` | IT | `POST /api/udhaar` `{customerRef, customerPhone, parchiOrderId, entryType:"DEBIT", amount:250.00, dueDate, note}` | 201; row stored; `balance_after = prev+250.00`; omitted `customerRef` ⇒ server generates `cust_<8-hex>`; client `balanceAfter` field ⇒ 400 |
| UD-04 | `settlePartial` | IT | balance 59.00; `PATCH /api/udhaar/{debitId}/settle {"amount":20.00,"note":"Paid via UPI"}` | **200**, body = **new CREDIT** entry (`entryType:"CREDIT"`, `balanceAfter 39.00`, `status:"PARTIAL"`); DB has a new row, **original DEBIT row byte-identical**; same `customer_ref`/`parchi_order_id` |
| UD-05 | `settleFull_marksSettledAndParchiPaid` | IT | settle remaining 39.00 | CREDIT `balance_after 0.00`, `status SETTLED`; linked `parchi_orders.payment_status=PAID`, `status=SETTLED` (contract step 3) |
| UD-06 | `settleAlreadySettled_409` | IT | settle again after UD-05 | 409; no new row |
| UD-07 | `overSettlement_422` | IT | balance 39.00, settle `39.01`; also `POST /api/udhaar` CREDIT 39.01 | 422; no row |
| UD-08 | `invalidAmounts_400` (`@ParameterizedTest`) | IT | `0`, `-5`, `"abc"`, `10.005`, `100000000.00`, missing, `entryType:"REFUND"` | 400; no row (`ck_ur_amount` never reached ⇒ no 500) |
| UD-09 | `settleOnCreditRow_orUnknownId` | IT | `{id}` of a CREDIT row / non-existent | 400/422 / 404 |
| UD-10 | `balanceAccuracy` | U | DEBIT 33.30, 11.38, 15.15; CREDIT 0.01, 59.82 | balances 33.30 → 44.68 → 59.83 → 59.82 → 0.00, scale 2, no drift over 1 000 random ops vs `BigDecimal` reference |
| UD-11 | `concurrentSettle_neverOverdraws` | IT | 2 threads each settle `40.00` on balance `59.00` | exactly one 200, other 422 (or 409); final balance 19.00, never negative (needs row/customer lock — `udhaar_records` has no `version`) |
| UD-12 | `limitOnDebit_422_rollsBackParchi` | IT | limit 2000.00, balance 1 500.00, finalize UDHAAR 600.00 | 422; **no** DEBIT row; parchi still unfinalized/`version` unchanged (transaction rollback); `overrideLimit:true` on `POST /api/udhaar` ⇒ 201 |
| UD-13 | `listAndFilters` | IT | `GET /api/udhaar?status=OPEN&customerRef=…` | A's customers only; summaries + recent entries; `whatsappReminderUrl` present |
| UD-14 | `appendOnlyInvariant` | S/IT | snapshot all rows before/after every operation above | existing rows never UPDATEd/DELETEd; repository exposes no delete; (Stage-4 trigger test `@EnabledIf`) |
| UD-15 | `customerRefOpaque` | IT | responses/URLs | refs never equal/derivable-by-prefix from phone; **no raw phone or sequential user id in any URL path** (`reminder-url` uses `customerRef`) |

**Tenant isolation (`UdhaarTenantIsolationIT`; 404 + B's ledger rows & balance unchanged):**
| ID | Request (as A, targeting B) | Expected |
|---|---|---|
| UD-ISO-01 | `PATCH /api/udhaar/{bDebitId}/settle` | 404 |
| UD-ISO-02 | `GET /api/udhaar?customerRef={bRef}` | empty list (200) — no leak, identical to unknown ref |
| UD-ISO-03 | `GET /api/udhaar/{bRef}/reminder-url` | 404 |
| UD-ISO-04 | `POST /api/udhaar` CREDIT using `customerRef={bRef}` | 422 (A's balance for that ref is 0) — and B's ledger untouched; same `customerRef` string existing in **both** shops are independent (key = `shop_id+customer_ref`) |
| UD-ISO-05 | `POST /api/udhaar` with `parchiOrderId` of B's parchi | **404** (contract: invalid `parchiOrderId`); no row |
| UD-ISO-06 | body `"shopId": b.shopId` | 400 unknown property |
| UD-ISO-07 | guest token / no auth on any `/api/udhaar*` | 401 |
| UD-ISO-08 | sequential id sweep on `PATCH /api/udhaar/{id}/settle` | 404 for all non-A ids, identical bodies |

### 8.2 `wa.me` URL (`share.WhatsAppLinkBuilderTest` U, `share.ShareUrlIT`; the frontend Vitest must consume the **same** golden file `src/test/resources/golden/wa-me-vectors.json`, seeded from the 9 `waMeUrl` vectors in `multilang_parser_corpus.json` — see CORP-08 — plus the rows below)
Contract (§4.3): `https://wa.me/{digits}?text={encoded}` or `https://wa.me/?text={encoded}`; RFC 3986 UTF-8 percent-encoding, spaces `%20` (not `+`), newlines `%0A`; formatted text ≤ **1500 chars**; zero external calls. **Implementation must use `UriUtils.encode(text, UTF_8)` or equivalent (P-12) — `encodeQueryParam` leaves `+` raw.** Golden vectors are byte-exact only for characters where encoders legitimately differ is avoided (`! ' ( ) * ~` are asserted by **round-trip**, not byte equality).
| ID | Input text | Expected encoded (generated with RFC 3986 percent-encoding, Python) |
|---|---|---|
| WA-01 | `₹` | `%E2%82%B9` |
| WA-02 | `Total: ₹59.00` | `Total%3A%20%E2%82%B959.00` |
| WA-03 | `\n` (and `\r\n` ⇒ normalized to `\n` first) | `%0A` |
| WA-04 | `aloo & pyaaz +5% #1` | `aloo%20%26%20pyaaz%20%2B5%25%20%231` (**fails with `encodeQueryParam`**) |
| WA-05 | spaces | `%20`; output contains no `+` unless produced from `%2B`; no raw space |
| WA-06 | per-script names: hi `पाव` → `%E0%A4%AA%E0%A4%BE%E0%A4%B5`; bn `আধা` → `%E0%A6%86%E0%A6%A7%E0%A6%BE`; ta `கால்` → `%E0%AE%95%E0%AE%BE%E0%AE%B2%E0%AF%8D`; te `అర` → `%E0%B0%85%E0%B0%B0`; gu `અડધો` → `%E0%AA%85%E0%AA%A1%E0%AA%A7%E0%AB%8B`; kn `ಅರ್ಧ` → `%E0%B2%85%E0%B2%B0%E0%B3%8D%E0%B2%A7`; ml `അര` → `%E0%B4%85%E0%B4%B0`; pa `ਅੱਧਾ` → `%E0%A8%85%E0%A9%B1%E0%A8%A7%E0%A8%BE`; or `ଅଧା` → `%E0%AC%85%E0%AC%A7%E0%AC%BE`; mr `पाऊण`, en `Potato`, hinglish `aloo` (generated, one row per each of the **12 languages**) | exact match **and** `URLDecoder.decode(encoded.replace("+","%2B"), UTF_8)` round-trip equals input |
| WA-07 | reserved/unsafe: `& + % # = ? / : ; , @ $ " < > \ | { } [ ]` | all `%XX` encoded (assert via regex `^[A-Za-z0-9\-._~%!'()*]*$` on output and decode round-trip) |
| WA-08 | `🙏`; lone surrogate | `%F0%9F%99%8F`; lone surrogate ⇒ `%EF%BF%BD`, no exception |
| WA-09 | phone normalization (`@CsvSource`): `9876543210`, `+91 98765 43210`, `+91-98765-43210`, `09876543210`, `919876543210`, `0091 9876543210`, `(98765) 43210` | all ⇒ `919876543210` |
| WA-10 | invalid phones: `12345`, `5876543210` (must start 6–9), `98765432101`, `abcdefghij`, `+1 415 555 2671`, `""`, `null` | phone-less `https://wa.me/?text=…` (pin D-10); never throws, never malformed path |
| WA-11 | reference parchi template: shop name, `#id`, lines `Potato 1.250 kg × ₹24.00 = ₹30.00`, subtotal, round-off, `Total: ₹59.00` | decode(encoded) equals template exactly; money formatted via `BigDecimal` with 2 dp (never `59.0`, `5.9E1`) |
| WA-12 | long parchi: 50 lines × Indic names | formatted **text ≤ 1500 chars** (contract), truncated at a **line boundary**, with a trailing "…more" line; encoded URL has no partial `%X` escape and no split UTF-8 sequence. Encoded length for pure Indic text can reach ~9× chars (≈13.5 k) — **WhatsApp/browser URL-length tolerance is unverified**; decision D-11 sets an encoded cap (default proposed **8 000**) and the test asserts it |
| WA-13 | user-controlled strings (name/items) containing `%0A`, `%0D%0A` (literal text), `javascript:`, `https://evil.example`, `<script>` | `%` ⇒ `%25`; literal `%0A` text never becomes a real newline; text only ever in the `text=` value |
| WA-14 | host/scheme fixed | URL always starts `https://wa.me/`; never from input; digits-only path segment |
| WA-15 | `ShareUrlIT`: `GET /api/parchis/{id}/share-url` | 200 `{url}`; A cannot fetch B's (404); unauthenticated 401; `GET /api/udhaar/{customerRef}/reminder-url` contains balance and uses `customerRef` only; `whatsappShareUrl` present on `ParchiDetailResponse` and `GuestParchiCreatedResponse` and **equal** to `share-url` output; `Cache-Control: no-store` |

---

## 9. Cross-cutting regressions (already ✅ — keep green)
Security headers (`nosniff`, `DENY`, `no-referrer`, CSP, `no-store`), exact-origin CORS without credentials, no cookies, non-`/api` paths denied (`/h2-console`, `/actuator/env`, swagger off), JWT rejection matrix (`alg=none`, wrong key, expired, garbage), clean error JSON with no stack, Flyway applied, `shop_slug` UNIQUE, AI disabled by default, fail-fast on blank/short/placeholder `JWT_SECRET` and `ALLOWED_ORIGIN=*`. **Additions:** `ShopRoutesRequireAuthIT` (one `@ParameterizedTest` over every contract route that is not public ⇒ unauthenticated 401); every new error path runs through `ErrorAssert.assertCleanError`.

---

## 10. Execution, profile, budget, coverage

### 10.1 Commands (Maven; run from `/workspace/parchiflow-local/backend`; JDK 21, Maven 3.9; no `JWT_SECRET` needed — test profile supplies a throwaway; no Docker/Postgres)
```bash
mvn -q test                                              # everything (surefire runs *Test and *IT; no Failsafe configured)
mvn -q test -Dgroups=unit                                # fast loop (after @Tag("unit") is applied) – target < 20 s
mvn -q test -Dtest='ShorthandParser*Test,NumeralNormalizerTest,UnitLexiconTest,FractionWordsTest,BudgetModeTest,AliasIndexTest'
mvn -q test -Dtest='PricingCalculatorTest,ReconcileServiceTest,RuleEngineTest,UdhaarServiceTest,WhatsAppLinkBuilderTest,GuestTokenServiceTest'
mvn -q test -Dtest='*IT'                                 # integration only (MockMvc + H2)
mvn -q test -Dtest='RateCardTenantIsolationIT,ParchiTenantIsolationIT,UdhaarTenantIsolationIT,GuestParchiIT,PublicSecurityIT'   # security gate
mvn -q test -Dtest='ReconcileOptimisticLockIT'           # 409 / concurrency (run 3x in CI)
mvn -q test -DargLine="-Duser.language=tr -Duser.country=TR" -Dtest='ShorthandParser*Test,AliasIndexTest'   # locale-safety (PAR-05)
```

### 10.2 Test DB / profile
Reuse **`application-test.yml`** (H2 in-memory PostgreSQL mode unless `TEST_DB_URL` is set; it does not read `DB_URL`; Flyway runs V1–V6; `ddl-auto: validate`). CI runs the same suite against PostgreSQL 18 via `TEST_DB_*`. H2↔PostgreSQL deltas: `CHAR(64)` padding (hashes are exactly 64 ⇒ safe), `TIMESTAMP WITH TIME ZONE`.

### 10.3 CI execution budget
Unit ≤ 20 s · slice ≤ 30 s · integration ≤ 2 min (context boot ≈ 8–12 s, ~1 s/test) · **full `mvn test` ≤ 3 min locally / ≤ 5 min CI**; if it exceeds 6 min split `*IT` into a second job. Concurrency tests (OL-07, UD-11) use latches with ≤ 5 s timeouts.

### 10.4 Coverage targets (JaCoCo is **not** in `pom.xml`; adding `jacoco-maven-plugin` `prepare-agent`+`report`+`check` is a one-time ~10-line change for the build owner — **not made by this task**)
| Package | Line | Branch |
|---|---|---|
| `parser` | **≥ 90 %** | ≥ 85 % |
| `parchi` (`PricingCalculator`, `ReconcileService`) | **≥ 90 %** | ≥ 85 % |
| `rules`, `udhaar`, `share`, `GuestTokenService` | ≥ 85 % | ≥ 75 % |
| `ratecard`, `publicapi`, `parchi` controllers/services | ≥ 80 % | ≥ 65 % |
| `security`, `web` | ≥ 80 % | — |
| config, entities, DTO records, `ParchiFlowApplication` | excluded | |
| **Backend overall** | **≥ 75 % line** (stretch 80 %) | ≥ 65 % |
Coverage is secondary to the hard gates listed in §0.

### 10.5 Schedule vs 28 Dec 2026 (today = 11 Dec; 17 days)
| Window | Deliver |
|---|---|
| 11–13 Dec | land Stage 1; fix P-1…P-6, P-9, P-11; harness; green baseline |
| 14–17 Dec | rate card + IDOR (A), public lookup + guest token (B), **parser** (C) incl. CSV lexicon |
| 18–22 Dec | pricing/rounding, reconcile, snapshot, optimistic locking, rule engine (D) |
| 23–25 Dec | udhaar + wa.me (E) + frontend Vitest on shared golden vectors |
| 26–27 Dec | coverage, flake pass (3× concurrency), Language-Audit fixes to CSV |
| 28 Dec | freeze; final full run |
**Cut list (lowest value first):** GT-17 idempotency, GT-16/PARSE-RL (if rate-limit slips), RND-17 property test, ALI-04/06 refinements, SNAP-05 + UD-14 trigger variants, WA-12 tuning, HOS-06 timing, non-Hindi native rows beyond one per script.

---

## 11. Decisions to pin (default used above)
**D-1** cross-tenant ⇒ 404. **D-2** guest read: missing token 401, invalid/wrong-shop/unknown 404 (contract). **D-3** token only in `X-Parchi-Token` header. **D-4** mixed-script and comma-decimal numerals (NUM-12/13). **D-5** `AMOUNT_INR` estimated total = amount even when unmatched (resolves P-14). **D-6** no prefix fallback (corpus) vs contract's "prefix fallback"; D-6b no-quantity line handling. **D-7** duplicate alias across items ⇒ reject at write (corpus). **D-8** `Idempotency-Key` semantics. **D-9** CASH/UPI with short `paidAmount` ⇒ 422. **D-10** invalid phone ⇒ phone-less link vs 400. **D-11** encoded-URL length cap (default 8 000; text cap 1 500 per contract). **D-12** settle semantics per P-15. **D-13** language list: repo's 12 (no Assamese) vs contract's list (P-13). **D-14** route prefix (`/api/rate-card…` vs `/api/shop/…`, P-9).

*Non-Hindi/Hinglish/English lexicon words are test seeds and need native-speaker confirmation in the Stage-5 Language Audit.*

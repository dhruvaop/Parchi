const BASE = (import.meta.env.VITE_API_BASE_URL ?? "").replace(/\/+$/, "");

/** `commit` is set on Render from `RENDER_GIT_COMMIT`. Local responses omit it. */
export type Health = { status: string; app: string; stage: number; commit?: string };
export type User = { id: number; ownerName: string; phone: string | null; email: string | null; role: string };
export type Shop = {
  id: number;
  shopName: string;
  shopSlug: string;
  whatsappPhone: string | null;
  address: string | null;
  defaultLanguage: string;
};
export type AuthResponse = { accessToken: string; expiresInSeconds: number; user: User; shop: Shop };

export type RegisterInput = {
  phone?: string;
  email?: string;
  password: string;
  ownerName: string;
  shopName: string;
  shopSlug?: string;
  whatsappPhone?: string;
};
export type ShopUpdateInput = {
  shopName: string;
  shopSlug: string;
  whatsappPhone: string | null;
  address: string | null;
  defaultLanguage: string;
};

/** Error with the HTTP status; `message` is server text (plain string — render only as a text node). */
export class ApiError extends Error {
  readonly status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

async function request<T>(path: string, opts: { method?: string; body?: unknown; token?: string; signal?: AbortSignal } = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (opts.body !== undefined) headers["Content-Type"] = "application/json";
  if (opts.token) headers.Authorization = `Bearer ${opts.token}`; // token lives in React memory only
  let res: Response;
  try {
    res = await fetch(`${BASE}${path}`, {
      method: opts.method ?? "GET",
      headers,
      body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
      signal: opts.signal,
      credentials: "omit", // Bearer header auth only; never send cookies
      cache: "no-store",
    });
  } catch (e) {
    if (e instanceof DOMException && e.name === "AbortError") throw e;
    throw new ApiError(0, "Network error");
  }
  let data: unknown = null;
  try {
    data = await res.json();
  } catch {
    /* empty or non-JSON body */
  }
  if (!res.ok) {
    const msg = typeof data === "object" && data !== null && typeof (data as { message?: unknown }).message === "string"
      ? (data as { message: string }).message
      : `HTTP ${res.status}`;
    throw new ApiError(res.status, msg);
  }
  return data as T;
}

export async function fetchHealth(signal?: AbortSignal): Promise<Health> {
  const data = await request<unknown>("/api/public/health", { signal });
  if (
    typeof data === "object" && data !== null &&
    typeof (data as Health).status === "string" &&
    typeof (data as Health).app === "string" &&
    typeof (data as Health).stage === "number"
  ) {
    return data as Health;
  }
  throw new ApiError(0, "Unexpected health payload");
}

export const registerShopkeeper = (input: RegisterInput) =>
  request<AuthResponse>("/api/auth/register", { method: "POST", body: input });

export const login = (identifier: string, password: string) =>
  request<AuthResponse>("/api/auth/login", { method: "POST", body: { identifier, password } });

export const getMyShop = (token: string, signal?: AbortSignal) => request<Shop>("/api/shop/me", { token, signal });

export const updateMyShop = (token: string, input: ShopUpdateInput) =>
  request<Shop>("/api/shop/me", { method: "PUT", token, body: input });

// ------------------------------------------------------------------ Stage 2: rate card (shopkeeper)

export type BaseUnit = "KG" | "G" | "L" | "ML" | "PCS" | "PKT";
export type RateItem = {
  id: number;
  canonicalName: string;
  aliases: string[];
  baseUnit: BaseUnit;
  ratePerBaseUnit: number;
  isLoose: boolean;
  inStock: boolean;
  active: boolean;
  updatedAt: string;
};
export type RateItemInput = {
  canonicalName: string;
  aliases: string[];
  baseUnit: BaseUnit;
  ratePerBaseUnit: number;
  isLoose: boolean;
  inStock: boolean;
  active?: boolean;
  reason?: string;
};

export const listRateCard = (token: string, active: "true" | "false" | "all", signal?: AbortSignal) =>
  request<RateItem[]>(`/api/rate-card?active=${active}`, { token, signal });
export const createRateItem = (token: string, input: RateItemInput) =>
  request<RateItem>("/api/rate-card", { method: "POST", token, body: input });
export const updateRateItem = (token: string, id: number, input: RateItemInput) =>
  request<RateItem>(`/api/rate-card/${id}`, { method: "PUT", token, body: input });
export const deleteRateItem = (token: string, id: number) =>
  request<null>(`/api/rate-card/${id}`, { method: "DELETE", token });

// ------------------------------------------------------------------ Stage 2: public customer parchi (no login)

export type PublicItem = {
  id: number;
  canonicalName: string;
  aliases: string[];
  baseUnit: BaseUnit;
  ratePerBaseUnit: number;
  isLoose: boolean;
  inStock: boolean;
};
export type PublicShop = {
  shopSlug: string;
  shopName: string;
  whatsappNumber: string | null;
  address: string | null;
  roundOffMode: string;
  defaultLanguage: string;
  items: PublicItem[];
};
export type RequestedType = "WEIGHT" | "VOLUME" | "COUNT" | "AMOUNT_INR";
export type GuestLineInput = {
  rateCardItemId: number | null;
  rawLineText: string;
  requestedType: RequestedType;
  requestedQty: string | number;
  requestedUnit: string;
};
export type GuestParchiInput = { customerName: string; customerPhone?: string; lines: GuestLineInput[] };
export type GuestLine = {
  id: number;
  rateCardItemId: number | null;
  canonicalName: string | null;
  rawLineText: string | null;
  requestedType: RequestedType;
  requestedQty: number;
  requestedUnit: string;
  unitRateSnapshot: number | null;
  estimatedLineTotal: number | null;
  lineStatus: string;
};
export type GuestParchiCreated = {
  parchiId: number;
  guestToken: string; // returned once; keep in memory only
  status: string;
  estimatedTotal: number;
  duplicateWarning: boolean;
  warnings: string[];
  lines: GuestLine[];
};
export type GuestParchiView = {
  parchiId: number;
  shopName: string;
  shopSlug: string;
  customerName: string;
  status: string;
  paymentStatus: string;
  estimatedTotal: number | null;
  finalPayable: number | null;
  lines: GuestLine[];
  createdAt: string;
};

const slugPath = (slug: string) => encodeURIComponent(slug);
export const getPublicShop = (slug: string, signal?: AbortSignal) =>
  request<PublicShop>(`/api/public/shops/${slugPath(slug)}`, { signal });
export const submitGuestParchi = (slug: string, body: GuestParchiInput) =>
  request<GuestParchiCreated>(`/api/public/shops/${slugPath(slug)}/parchis`, { method: "POST", body });
export const getGuestParchi = async (id: number, guestToken: string): Promise<GuestParchiView> => {
  // Token goes in a header only (never in the URL).
  const res = await fetch(`${BASE}/api/public/parchis/${id}`, {
    headers: { Accept: "application/json", "X-Parchi-Token": guestToken },
    credentials: "omit",
    cache: "no-store",
  });
  if (!res.ok) throw new ApiError(res.status, `HTTP ${res.status}`);
  return (await res.json()) as GuestParchiView;
};

// ------------------------------------------------------------------ Stage 3: deterministic shorthand parser

export type ParsedLine = {
  lineIndex: number;
  rawLineText: string;
  normalizedText: string;
  itemKey: string | null;
  matched: boolean;
  rateCardItemId: number | null;
  canonicalName: string | null;
  requestedType: RequestedType;
  requestedQty: number;
  requestedUnit: string;
  budgetRupees: number | null;
  unitRateSnapshot: number | null;
  estimatedLineTotal: number | null;
  lineStatus: string;
  confidence: string;
  reason: string | null;
  warnings: string[];
};
export type ParseResponse = { parsedLines: ParsedLine[]; estimatedSubtotal: number; unmatchedCount: number; ignoredLines: string[] };

export const parsePublic = (slug: string, rawText: string) =>
  request<ParseResponse>(`/api/public/shops/${slugPath(slug)}/parchis/parse`, { method: "POST", body: { rawText } });
export const parseShop = (token: string, rawText: string) =>
  request<ParseResponse>("/api/parchis/parse", { method: "POST", token, body: { rawText } });

/** Parsed line -> submit line (unpriced/mismatched lines go as free-text notes so the server never rejects them). */
export function parsedToLine(p: ParsedLine): GuestLineInput {
  return {
    rateCardItemId: p.lineStatus === "MISSING_RATE" ? null : p.rateCardItemId,
    rawLineText: p.rawLineText.slice(0, 120),
    requestedType: p.requestedType,
    requestedQty: p.requestedQty,
    requestedUnit: p.requestedUnit,
  };
}

// ------------------------------------------------------------------ Stage 4: shopkeeper parchis + udhaar

export type ParchiSummary = {
  id: number; customerName: string | null; customerPhone: string | null; origin: string; status: string; paymentStatus: string;
  paymentMode: string | null; estimatedSubtotal: number | null; finalPayable: number | null; lineCount: number; version: number; createdAt: string;
};
export type ParchiLine = {
  id: number; rateCardItemId: number | null; canonicalName: string | null; rawLineText: string | null; requestedType: RequestedType;
  requestedQty: number; requestedUnit: string; actualQty: number | null; actualUnit: string | null; unitRateSnapshot: number | null;
  rateUnit: string | null; estimatedLineTotal: number | null; actualLineTotal: number | null; lineStatus: string;
};
export type ParchiDetail = {
  id: number; shopName: string; customerName: string | null; customerPhone: string | null; origin: string; status: string;
  paymentStatus: string; paymentMode: string | null; estimatedSubtotal: number | null; actualSubtotal: number | null; roundOff: number | null;
  finalPayable: number | null; version: number; createdAt: string; lines: ParchiLine[]; udhaarRecorded: boolean; warnings: string[];
  shareText: string; whatsappShareUrl: string;
};
export type ReconcileLineInput = {
  lineId: number; actualQty?: string | null; actualUnit?: string | null; lineStatus: string; overrideUnitRate?: string | null;
};

export const listParchis = (token: string, status?: string) =>
  request<ParchiSummary[]>(`/api/parchis?size=50${status ? `&status=${encodeURIComponent(status)}` : ""}`, { token });
export const getParchi = (token: string, id: number) => request<ParchiDetail>(`/api/parchis/${id}`, { token });
export const createShopParchi = (token: string, body: GuestParchiInput) =>
  request<ParchiDetail>("/api/parchis", { method: "POST", token, body });
export const reconcileParchi = (token: string, id: number, body: { version: number; finalize?: boolean; lines: ReconcileLineInput[] }) =>
  request<ParchiDetail>(`/api/parchis/${id}/reconcile`, { method: "PUT", token, body });
export const deleteParchi = (token: string, id: number) =>
  request<null>(`/api/parchis/${id}`, { method: "DELETE", token });

export type UdhaarEntry = {
  id: number; customerRef: string; customerName: string | null; customerPhone: string | null; parchiOrderId: number | null;
  entryType: "DEBIT" | "CREDIT"; amount: number; balanceAfter: number; status: string; note: string | null; createdAt: string;
};
export type CustomerBalance = {
  customerRef: string; customerName: string | null; customerPhone: string | null; balance: number; status: string; lastEntryId: number;
  lastEntryAt: string; whatsappReminderUrl: string | null;
};
export type UdhaarLedger = { customers: CustomerBalance[]; entries: UdhaarEntry[]; totalOutstanding: number };

export const getUdhaar = (token: string) => request<UdhaarLedger>("/api/udhaar", { token });
export const addUdhaar = (token: string, body: { customerRef?: string; customerName?: string; customerPhone?: string; parchiOrderId?: number; amount: string; note?: string; overrideLimit?: boolean }) =>
  request<UdhaarEntry>("/api/udhaar", { method: "POST", token, body });
export const settleUdhaar = (token: string, id: number, amount: string) =>
  request<UdhaarEntry>(`/api/udhaar/${id}/settle`, { method: "PATCH", token, body: { amount } });

/**
 * Verified wa.me link: the server URL is used only if it is on https://wa.me/ with a digits-only path and its text decodes to the
 * plain share text; otherwise we rebuild it with encodeURIComponent. Never rendered as HTML.
 */
export function safeWaMe(serverUrl: string | null, text: string, phone91?: string | null): string {
  const fallback = `https://wa.me/${phone91 && /^91[6-9]\d{9}$/.test(phone91) ? phone91 : ""}?text=${encodeURIComponent(text)}`;
  if (!serverUrl) return fallback;
  const m = /^https:\/\/wa\.me\/(\d{0,15})\?text=([A-Za-z0-9%._~-]*)$/.exec(serverUrl);
  if (!m) return fallback;
  try {
    return decodeURIComponent(m[2]) === text ? serverUrl : fallback;
  } catch {
    return fallback;
  }
}

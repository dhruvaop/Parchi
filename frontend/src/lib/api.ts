const BASE = (import.meta.env.VITE_API_BASE_URL ?? "").replace(/\/+$/, "");

export type Health = { status: string; app: string; stage: number };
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

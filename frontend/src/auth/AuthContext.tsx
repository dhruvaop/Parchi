import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from "react";
import {
  login as apiLogin, loginCustomer, logoutSession, refreshSession, registerCustomer, registerShopkeeper,
  type RegisterInput, type Shop, type User,
} from "@/lib/api";
import { LANGUAGES, useI18n, type LangCode } from "@/i18n";
import { shouldRefreshSession } from "@/auth/sessionHint";

/** Access token lives in React state only. The refresh cookie is what survives a reload. */
export type Session = { token: string; user: User; shop: Shop | null };

type Ctx = {
  ready: boolean;
  session: Session | null;
  login: (identifier: string, password: string) => Promise<void>;
  register: (input: RegisterInput) => Promise<void>;
  loginAsCustomer: (phone: string, password: string) => Promise<void>;
  registerCustomerAccount: (input: { name: string; phone: string; password: string }) => Promise<void>;
  logout: () => Promise<void>;
  setShop: (shop: Shop) => void;
};

const AuthContext = createContext<Ctx | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null);
  const [ready, setReady] = useState(false);
  const { setLang } = useI18n();

  const applyShopLanguage = useCallback((shop: Shop | null) => {
    if (shop && LANGUAGES.some((l) => l.code === shop.defaultLanguage)) setLang(shop.defaultLanguage as LangCode);
  }, [setLang]);

  useEffect(() => {
    let cancelled = false;
    // No session hint means the visitor is anonymous. Do not call refresh: that POST is rejected and shows a 403.
    if (!shouldRefreshSession(sessionStorage.getItem("pf_csrf"))) {
      setReady(true);
      return;
    }
    refreshSession()
      .then((r) => {
        if (cancelled) return;
        if (!r) {
          sessionStorage.removeItem("pf_csrf");
          return;
        }
        setSession({ token: r.accessToken, user: r.user, shop: r.shop });
        applyShopLanguage(r.shop);
      })
      .finally(() => { if (!cancelled) setReady(true); });
    return () => { cancelled = true; };
  }, [applyShopLanguage]);

  const value = useMemo<Ctx>(() => ({
    ready,
    session,
    login: async (identifier, password) => {
      const r = await apiLogin(identifier, password);
      setSession({ token: r.accessToken, user: r.user, shop: r.shop });
      applyShopLanguage(r.shop);
    },
    register: async (input) => {
      const r = await registerShopkeeper(input);
      setSession({ token: r.accessToken, user: r.user, shop: r.shop });
      applyShopLanguage(r.shop);
    },
    loginAsCustomer: async (phone, password) => {
      const r = await loginCustomer(phone, password);
      setSession({ token: r.accessToken, user: r.user, shop: null });
    },
    registerCustomerAccount: async (input) => {
      const r = await registerCustomer(input);
      setSession({ token: r.accessToken, user: r.user, shop: null });
    },
    logout: async () => {
      try { await logoutSession(); } catch { /* cookie may already be gone */ }
      sessionStorage.removeItem("pf_csrf");
      setSession(null);
    },
    setShop: (shop) => setSession((s) => (s ? { ...s, shop } : s)),
  }), [ready, session, applyShopLanguage]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): Ctx {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside <AuthProvider>");
  return ctx;
}

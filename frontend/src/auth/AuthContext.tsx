import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from "react";
import { login as apiLogin, registerShopkeeper, type AuthResponse, type RegisterInput, type Shop, type User } from "@/lib/api";
import { LANGUAGES, useI18n, type LangCode } from "@/i18n";

/**
 * Session lives in React state ONLY. The JWT is never written to localStorage / sessionStorage / cookies / IndexedDB,
 * so a page reload signs the user out (by design for the MVP: 15-minute access token, no refresh token).
 */
type Session = { token: string; user: User; shop: Shop };

type Ctx = {
  session: Session | null;
  login: (identifier: string, password: string) => Promise<void>;
  register: (input: RegisterInput) => Promise<void>;
  logout: () => void;
  setShop: (shop: Shop) => void;
};

const AuthContext = createContext<Ctx | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null);
  const { setLang } = useI18n();

  const accept = useCallback(
    (r: AuthResponse) => {
      setSession({ token: r.accessToken, user: r.user, shop: r.shop });
      if (LANGUAGES.some((l) => l.code === r.shop.defaultLanguage)) setLang(r.shop.defaultLanguage as LangCode);
    },
    [setLang],
  );

  const value = useMemo<Ctx>(
    () => ({
      session,
      login: async (identifier, password) => accept(await apiLogin(identifier, password)),
      register: async (input) => accept(await registerShopkeeper(input)),
      logout: () => setSession(null),
      setShop: (shop) => setSession((s) => (s ? { ...s, shop } : s)),
    }),
    [session, accept],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): Ctx {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside <AuthProvider>");
  return ctx;
}

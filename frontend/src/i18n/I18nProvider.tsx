import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from "react";
import { LANGUAGES, translations, type LangCode, type Messages } from "./translations";

const STORAGE_KEY = "pf.lang"; // UI preference only — never put tokens/secrets in localStorage.

// BCP-47 tags for <html lang>; Hinglish is Hindi in Latin script.
const HTML_LANG: Record<LangCode, string> = {
  en: "en", hinglish: "hi-Latn", hi: "hi", bn: "bn", mr: "mr", ta: "ta", te: "te", gu: "gu", kn: "kn", ml: "ml", pa: "pa", or: "or",
};

type Ctx = { lang: LangCode; setLang: (l: LangCode) => void; t: Messages };
const I18nContext = createContext<Ctx | null>(null);

function isLang(v: string | null): v is LangCode {
  return !!v && LANGUAGES.some((l) => l.code === v);
}

/** True if the user (or a previous session) explicitly chose a UI language. */
export function hasSavedLang(): boolean {
  try {
    return isLang(localStorage.getItem(STORAGE_KEY));
  } catch {
    return false;
  }
}

function initialLang(): LangCode {
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    if (isLang(saved)) return saved; // allowlist check: ignore tampered values
  } catch {
    /* storage unavailable */
  }
  return "en";
}

export function I18nProvider({ children }: { children: ReactNode }) {
  const [lang, setLangState] = useState<LangCode>(initialLang);

  const setLang = useCallback((l: LangCode) => {
    setLangState(l);
    try {
      localStorage.setItem(STORAGE_KEY, l);
    } catch {
      /* ignore */
    }
  }, []);

  useEffect(() => {
    document.documentElement.lang = HTML_LANG[lang];
  }, [lang]);

  const value = useMemo(() => ({ lang, setLang, t: translations[lang] }), [lang, setLang]);
  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}

export function useI18n(): Ctx {
  const ctx = useContext(I18nContext);
  if (!ctx) throw new Error("useI18n must be used inside <I18nProvider>");
  return ctx;
}

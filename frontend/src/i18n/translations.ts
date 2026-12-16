/**
 * 12-language dictionary (Language Audit MVP set + a few Stage 2 additions). Source of truth: ./messages.json.
 * Plain strings only: always rendered as text nodes (never as HTML). "ParchiFlow" and "Dhruva Bhattacharya" stay untranslated.
 * The twelve languages are English, Hindi, Bengali, Gujarati, Marathi, Tamil, Telugu, Kannada, Malayalam, Punjabi, Odia and Assamese.
 */
import raw from "./messages.json";

export const LANGUAGES = [
  { code: "en", label: "English" },
  { code: "hi", label: "हिन्दी" },
  { code: "bn", label: "বাংলা" },
  { code: "gu", label: "ગુજરાતી" },
  { code: "mr", label: "मराठी" },
  { code: "ta", label: "தமிழ்" },
  { code: "te", label: "తెలుగు" },
  { code: "kn", label: "ಕನ್ನಡ" },
  { code: "ml", label: "മലയാളം" },
  { code: "pa", label: "ਪੰਜਾਬੀ" },
  { code: "or", label: "ଓଡ଼ିଆ" },
  { code: "as", label: "অসমীয়া" },
] as const;

export type LangCode = (typeof LANGUAGES)[number]["code"];
export type Messages = (typeof raw)["en"];
export type MessageKey = keyof Messages;

// Compile-time guarantee that every language has every key (type error if messages.json is missing one).
export const translations: Record<LangCode, Messages> = raw;

/** Plain-text `{name}` interpolation (e.g. "{n} items", "at least {min} characters"). No HTML is ever produced. */
export function fmt(template: string, vars: Record<string, string | number>): string {
  return template.replace(/\{(\w+)\}/g, (m, k: string) => (k in vars ? String(vars[k]) : m));
}

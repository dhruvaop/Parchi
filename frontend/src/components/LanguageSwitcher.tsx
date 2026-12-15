import { LANGUAGES, useI18n, type LangCode } from "@/i18n";

export function LanguageSwitcher() {
  const { lang, setLang, t } = useI18n();
  return (
    <label className="inline-flex items-center">
      <span className="sr-only">{t.language}</span>
      <select
        value={lang}
        onChange={(e) => setLang(e.target.value as LangCode)}
        className="h-11 max-w-[9.5rem] rounded-full border border-border bg-white px-3 text-sm font-semibold text-foreground focus-visible:outline-none sm:max-w-none"
        aria-label={t.language}
      >
        {LANGUAGES.map((l) => (
          <option key={l.code} value={l.code}>
            {l.label}
          </option>
        ))}
      </select>
    </label>
  );
}

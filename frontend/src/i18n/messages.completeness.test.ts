import { describe, expect, it } from "vitest";
import raw from "./messages.json";
import { LANGUAGES } from "./translations";

const LANGS = ["en", "hi", "bn", "gu", "mr", "ta", "te", "kn", "ml", "pa", "or", "as"] as const;

describe("i18n key completeness", () => {
  it("lists exactly the 12 locales", () => {
    expect(Object.keys(raw).sort()).toEqual([...LANGS].sort());
    expect(LANGUAGES.map((l) => l.code).sort()).toEqual([...LANGS].sort());
  });

  it("gives every locale every English key", () => {
    const en = raw.en;
    const keys = Object.keys(en).sort();
    const placeholders = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map((m) => m[1]).sort();
    for (const lang of LANGS) {
      const block = raw[lang];
      expect(Object.keys(block).sort(), lang).toEqual(keys);
      for (const key of keys) {
        const value = block[key as keyof typeof block];
        expect(value.trim().length, `${lang}.${key}`).toBeGreaterThan(0);
        expect(placeholders(value), `${lang}.${key}`).toEqual(placeholders(en[key as keyof typeof en]));
      }
    }
  });
});

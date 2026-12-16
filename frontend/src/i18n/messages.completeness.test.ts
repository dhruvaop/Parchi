import { describe, expect, it } from "vitest";
import raw from "./messages.json";
import { LANGUAGES } from "./translations";

const LANGS = ["en", "hi", "bn", "gu", "mr", "ta", "te", "kn", "ml", "pa", "or", "as"] as const;

describe("i18n key completeness", () => {
  it("lists exactly the 12 locales", () => {
    expect(Object.keys(raw).sort()).toEqual([...LANGS].sort());
    expect(LANGUAGES.map((l) => l.code).sort()).toEqual([...LANGS].sort());
  });

  it("keeps Assamese distinct from Bengali", () => {
    const as = raw.as;
    const bn = raw.bn;
    const keys = Object.keys(as);
    const same = keys.filter((key) => as[key as keyof typeof as] === bn[key as keyof typeof bn]);
    expect(same.length / keys.length).toBeLessThanOrEqual(0.1);
    for (const value of Object.values(as)) {
      expect(value.includes("র")).toBe(false);
    }
  });

  it("does not leave a non-English locale copying the English string", () => {
    // Units and the creator credit stay in English on purpose. Brand words are listed
    // so a future string that is only "UPI" or "GST" is not flagged.
    const mayMatchEnglish = new Set([
      "kg", "g", "L", "ml", "pcs", "pkt",
      "ParchiFlow", "UPI", "GST",
      "Created by Dhruva Bhattacharya",
    ]);
    const en = raw.en;
    const copied: string[] = [];
    for (const lang of LANGS) {
      if (lang === "en") continue;
      const block = raw[lang];
      for (const key of Object.keys(en) as (keyof typeof en)[]) {
        const value = block[key];
        if (value === en[key] && !mayMatchEnglish.has(value)) copied.push(`${lang}.${key}`);
      }
    }
    expect(copied).toEqual([]);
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

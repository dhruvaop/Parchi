import catalog from "@/data/grocery-images.json";

/** Curated Wikimedia map. Field names match the curator file. Images are never stored in the database. */
export type GroceryImage = {
  key: string;
  english_name: string;
  hindi_name: string;
  hindi_name_roman: string;
  image_url: string;
  source_page_url: string;
  licence: string;
  licence_url: string;
  attribution: string;
  commons_file: string;
};

const images = (catalog as { items: GroceryImage[] }).items;

function fold(value: string): string {
  return value.toLowerCase().normalize("NFC").replace(/\s+/g, " ").trim();
}

/** English name, Hindi name, roman Hindi, and the key, including slash-separated aliases. */
function namesOf(image: GroceryImage): string[] {
  const raw = [image.key.replace(/_/g, " "), image.english_name, image.hindi_name, image.hindi_name_roman];
  const names: string[] = [];
  for (const bit of raw) {
    for (const part of bit.split("/")) {
      const trimmed = part.trim();
      if (!trimmed) continue;
      names.push(trimmed);
      for (const paren of trimmed.matchAll(/\(([^)]+)\)/g)) names.push(paren[1]);
      const bare = trimmed.replace(/\([^)]*\)/g, " ").replace(/\s+/g, " ").trim();
      if (bare) names.push(bare);
    }
  }
  return names;
}

function containsPhrase(hay: string, needle: string): boolean {
  if (!needle) return false;
  if (hay === needle) return true;
  return ` ${hay} `.includes(` ${needle} `);
}

/** Longest English, Hindi, or roman name contained in the rate-card name and aliases. */
export function matchGroceryImage(name: string, aliases: string[] = []): GroceryImage | null {
  const hay = fold([name, ...aliases].filter(Boolean).join(" "));
  if (!hay) return null;
  let best: GroceryImage | null = null;
  let bestLen = 0;
  for (const image of images) {
    if (!image.image_url) continue;
    for (const raw of namesOf(image)) {
      const needle = fold(raw);
      if (needle.length > bestLen && containsPhrase(hay, needle)) {
        best = image;
        bestLen = needle.length;
      }
    }
  }
  return best;
}

/** CC BY and CC BY-SA need the credit line. CC0 and public domain do not. */
export function requiresCredit(licence: string): boolean {
  return /^CC BY\b/i.test(licence);
}

export function attributionsFor(items: { name: string; aliases?: string[] }[]): string[] {
  const seen = new Set<string>();
  const lines: string[] = [];
  for (const item of items) {
    const hit = matchGroceryImage(item.name, item.aliases ?? []);
    if (!hit || !requiresCredit(hit.licence) || seen.has(hit.attribution)) continue;
    seen.add(hit.attribution);
    lines.push(hit.attribution);
  }
  return lines;
}

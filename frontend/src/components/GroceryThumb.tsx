import { useState } from "react";
import { useI18n } from "@/i18n";
import { attributionsFor, matchGroceryImage } from "@/lib/groceryImages";

/** Product photo from the curated JSON, or a drawn placeholder. Never reads an image column from the API. */
export function GroceryThumb({ name, aliases, className = "" }: { name: string; aliases?: string[]; className?: string }) {
  const hit = matchGroceryImage(name, aliases);
  const [failed, setFailed] = useState(false);
  if (!hit || failed) return <Placeholder className={className} />;
  return (
    <img
      src={hit.image_url}
      alt={name}
      width={64}
      height={64}
      loading="lazy"
      referrerPolicy="no-referrer"
      className={`size-16 shrink-0 rounded-2xl object-cover ring-1 ring-border ${className}`}
      onError={() => setFailed(true)}
    />
  );
}

export function ImageCredit({ items }: { items: { name: string; aliases?: string[] }[] }) {
  const { t } = useI18n();
  const lines = attributionsFor(items);
  if (lines.length === 0) return null;
  return (
    <p className="text-xs leading-relaxed text-muted-foreground">
      <span className="font-semibold">{t.imageCredit}. </span>
      {lines.join(" ")}
    </p>
  );
}

function Placeholder({ className = "" }: { className?: string }) {
  return (
    <svg viewBox="0 0 64 64" aria-hidden="true" className={`size-16 shrink-0 rounded-2xl bg-secondary text-primary ring-1 ring-border ${className}`}>
      <rect x="8" y="14" width="48" height="36" rx="8" fill="currentColor" opacity="0.12" />
      <circle cx="24" cy="28" r="5" fill="currentColor" opacity="0.55" />
      <path d="M14 44l12-10 8 7 6-5 10 8v4H14z" fill="currentColor" opacity="0.45" />
    </svg>
  );
}

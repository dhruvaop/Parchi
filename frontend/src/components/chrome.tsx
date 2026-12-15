import { useI18n } from "@/i18n";
import { LanguageSwitcher } from "@/components/LanguageSwitcher";

export function SiteHeader() {
  const { t } = useI18n();
  return (
    <header className="sticky top-0 z-30 border-b border-border/80 bg-background/80 backdrop-blur-md">
      <a className="skip-link" href="#content">{t.skipToContent}</a>
      <div className="mx-auto flex h-16 max-w-6xl items-center justify-between gap-3 px-4 sm:px-6">
        <span className="text-[1.35rem] font-extrabold tracking-[-0.04em] text-foreground">
          Parchi<span className="text-primary">Flow</span>
        </span>
        <LanguageSwitcher />
      </div>
    </header>
  );
}

/** Multilingual brand mark. Scripts are decorative; the heading text carries the accessible name. */
export function Wordmark() {
  return (
    <span className="wordmark-scripts" aria-hidden="true">
      <span lang="hi">पर्ची</span>
      <span lang="kn">ಪರ್ಚಿ</span>
      <span lang="gu">પર્ચી</span>
      <span lang="bn">পার্চি</span>
    </span>
  );
}

export function SiteFooter() {
  const { t } = useI18n();
  return (
    <footer className="mt-auto border-t border-border/80">
      <div className="mx-auto flex max-w-6xl flex-col items-center gap-1 px-4 py-8 text-center sm:px-6">
        <p className="text-sm font-extrabold tracking-[-0.04em] text-foreground">
          Parchi<span className="text-primary">Flow</span>
        </p>
        <p className="text-sm text-muted-foreground">{t.creatorFooter}</p>
      </div>
    </footer>
  );
}

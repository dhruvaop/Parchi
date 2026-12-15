import { useState } from "react";
import { Loader2, Wand2 } from "lucide-react";
import { useUnitLabel } from "@/components/UnitText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { useI18n } from "@/i18n";
import type { ParseResponse, ParsedLine } from "@/lib/api";
import { alertClass, focusRing } from "@/lib/controls";
import { errorText } from "@/lib/errors";
import { formatQty, formatRupees } from "@/lib/money";

/** Free-text shorthand in any of the 12 languages -> server parse preview -> caller adds the lines. Text-only rendering. */
export function QuickParse({ parse, onAdd, actionLabel }: {
  parse: (text: string) => Promise<ParseResponse>;
  onAdd: (lines: ParsedLine[]) => void;
  actionLabel?: string;
}) {
  const { t } = useI18n();
  const unitLabel = useUnitLabel();
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<ParseResponse | null>(null);

  async function run() {
    if (!text.trim()) return;
    setBusy(true);
    setError(null);
    try {
      setResult(await parse(text.slice(0, 2000)));
    } catch (e) {
      setError(errorText(e, t));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel p-5 sm:p-6">
      <h2 className="text-lg font-extrabold tracking-[-0.03em]">{t.shortTitle}</h2>
      <p className="mt-1 text-sm leading-relaxed text-muted-foreground">{t.shortHint}</p>
      <textarea
        value={text} onChange={(e) => setText(e.target.value)} maxLength={2000} rows={4} placeholder={t.shortPlaceholder}
        aria-label={t.shortTitle}
        className={`mt-4 w-full rounded-xl border border-input bg-white px-3 py-3 text-base leading-relaxed placeholder:text-placeholder ${focusRing}`}
      />
      <div className="mt-3 flex flex-wrap gap-2">
        <Button type="button" onClick={() => void run()} disabled={busy || !text.trim()}>
          {busy ? <Loader2 className="animate-spin" aria-hidden /> : <Wand2 aria-hidden />}{t.shortParse}
        </Button>
        <Button type="button" variant="outline" onClick={() => { setText(""); setResult(null); }}>{t.shortClear}</Button>
      </div>
      {error && <p role="alert" className={`mt-3 ${alertClass}`}>{error}</p>}
      {result && result.parsedLines.length === 0 && (
        <p className="mt-3 text-sm text-muted-foreground">{t.estNoItems}</p>
      )}
      {result && result.parsedLines.length > 0 && (
        <div className="receipt mt-4 p-4">
          <ul className="space-y-3">
            {result.parsedLines.map((l) => (
              <li key={l.lineIndex} className="flex items-start justify-between gap-3 text-sm">
                <div className="min-w-0">
                  <p className="truncate font-semibold">{l.canonicalName ?? l.rawLineText}</p>
                  <p className="text-xs text-muted-foreground">
                    {l.requestedType === "AMOUNT_INR" ? `${formatRupees(l.requestedQty)}` : `${formatQty(l.requestedQty)} ${unitLabel(l.requestedUnit)}`}
                    {l.canonicalName ? ` · ${l.rawLineText}` : ""}
                  </p>
                </div>
                {l.lineStatus === "MISSING_RATE" ? (
                  <Badge variant="check">{t.unmBadge}</Badge>
                ) : l.lineStatus === "OUT_OF_STOCK" ? (
                  <Badge variant="stop">{t.statusOutOfStock}</Badge>
                ) : (
                  <span className="font-bold tabular-nums">{formatRupees(l.estimatedLineTotal)}</span>
                )}
              </li>
            ))}
          </ul>
          <div className="receipt-rule mt-3 flex flex-wrap items-center justify-between gap-2 pt-3 text-sm">
            <span className="font-extrabold">{t.estTotal}: {formatRupees(result.estimatedSubtotal)}</span>
            <Button type="button" size="sm" disabled={result.parsedLines.length === 0}
              onClick={() => { onAdd(result.parsedLines); setResult(null); setText(""); }}>
              {actionLabel ?? t.pubAdd}
            </Button>
          </div>
        </div>
      )}
    </section>
  );
}

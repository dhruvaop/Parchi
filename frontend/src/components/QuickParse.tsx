import { useState } from "react";
import { Loader2, Wand2 } from "lucide-react";
import { useUnitLabel } from "@/components/UnitText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { useI18n } from "@/i18n";
import type { ParseResponse, ParsedLine } from "@/lib/api";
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
    <Card>
      <CardHeader>
        <CardTitle className="text-base">{t.shortTitle}</CardTitle>
        <CardDescription>{t.shortHint}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <textarea
          value={text} onChange={(e) => setText(e.target.value)} maxLength={2000} rows={4} placeholder={t.shortPlaceholder}
          aria-label={t.shortTitle}
          className="w-full rounded-md border border-input bg-transparent px-3 py-2 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        />
        <div className="flex gap-2">
          <Button type="button" onClick={() => void run()} disabled={busy || !text.trim()}>
            {busy ? <Loader2 className="animate-spin" aria-hidden /> : <Wand2 aria-hidden />}{t.shortParse}
          </Button>
          <Button type="button" variant="outline" onClick={() => { setText(""); setResult(null); }}>{t.shortClear}</Button>
        </div>
        {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
        {result && (
          <div className="space-y-2">
            <ul className="divide-y rounded-md border">
              {result.parsedLines.map((l) => (
                <li key={l.lineIndex} className="flex items-center justify-between gap-3 p-2 text-sm">
                  <div className="min-w-0">
                    <p className="truncate font-medium">{l.canonicalName ?? l.rawLineText}</p>
                    <p className="text-xs text-muted-foreground">
                      {l.requestedType === "AMOUNT_INR" ? `${formatRupees(l.requestedQty)}` : `${formatQty(l.requestedQty)} ${unitLabel(l.requestedUnit)}`}
                      {l.canonicalName ? ` · ${l.rawLineText}` : ""}
                    </p>
                  </div>
                  {l.lineStatus === "MISSING_RATE" ? (
                    <Badge variant="outline">{t.unmBadge}</Badge>
                  ) : l.lineStatus === "OUT_OF_STOCK" ? (
                    <Badge variant="secondary">{t.statusOutOfStock}</Badge>
                  ) : (
                    <span>{formatRupees(l.estimatedLineTotal)}</span>
                  )}
                </li>
              ))}
            </ul>
            <div className="flex items-center justify-between text-sm">
              <span className="font-semibold">{t.estTotal}: {formatRupees(result.estimatedSubtotal)}</span>
              <Button type="button" size="sm" disabled={result.parsedLines.length === 0}
                onClick={() => { onAdd(result.parsedLines); setResult(null); setText(""); }}>
                {actionLabel ?? t.pubAdd}
              </Button>
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}

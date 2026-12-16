import { useEffect, useState } from "react";
import { useAuth } from "@/auth/AuthContext";
import { fmt, useI18n } from "@/i18n";
import { getInsights, type Insights } from "@/lib/api";
import { formatRupees } from "@/lib/money";

export function InsightsStrip() {
  const { t } = useI18n();
  const { session } = useAuth();
  const [data, setData] = useState<Insights | null>(null);
  useEffect(() => {
    if (!session) return;
    const ac = new AbortController();
    getInsights(session.token).then(setData).catch(() => setData(null));
    return () => ac.abort();
  }, [session]);
  if (!data) return null;
  const cards = [
    [t.insightsParchis, String(data.parchiCount)],
    [t.insightsEstimated, formatRupees(data.estimatedTotal)],
    [t.insightsFinalised, formatRupees(data.finalisedTotal)],
    [t.insightsVariance, formatRupees(data.varianceTotal)],
    [t.insightsPending, String(data.pendingWeighIn)],
    [t.insightsCustomers, String(data.customerSubmissions)],
  ] as const;
  return (
    <section className="space-y-3" aria-label={t.insightsTitle}>
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="text-lg font-extrabold tracking-[-0.03em]">{t.insightsTitle}</h2>
        <p className="text-xs font-semibold text-muted-foreground">{fmt(t.insightsWindow, { n: data.windowDays })}</p>
      </div>
      <ul className="grid grid-cols-2 gap-2 sm:grid-cols-3">
        {cards.map(([label, value]) => (
          <li key={label} className="rounded-2xl border bg-white px-3 py-3">
            <p className="text-xs font-semibold text-muted-foreground">{label}</p>
            <p className="mt-1 text-lg font-extrabold tabular-nums tracking-[-0.03em]">{value}</p>
          </li>
        ))}
      </ul>
      {data.recentRateChanges.length > 0 && (
        <ul className="text-sm text-muted-foreground">
          {data.recentRateChanges.map((r) => (
            <li key={`${r.itemName}-${r.changedAt}`}>{t.insightsRates}: {r.itemName} {formatRupees(r.newRate)}</li>
          ))}
        </ul>
      )}
    </section>
  );
}

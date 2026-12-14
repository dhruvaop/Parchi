import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Loader2, MessageCircle } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { useI18n } from "@/i18n";
import { ApiError, addUdhaar, getUdhaar, settleUdhaar, type CustomerBalance, type UdhaarLedger } from "@/lib/api";
import { errorText } from "@/lib/errors";
import { formatRupees } from "@/lib/money";

export function UdhaarTab() {
  const { t } = useI18n();
  const { session, logout } = useAuth();
  const token = session?.token ?? "";
  const [ledger, setLedger] = useState<UdhaarLedger | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [pay, setPay] = useState<Record<string, string>>({});

  const handle = useCallback((e: unknown) => {
    if (e instanceof ApiError && e.status === 401) { logout(); return; }
    setError(errorText(e, t));
  }, [logout, t]);
  const reload = useCallback(async () => {
    try { setLedger(await getUdhaar(token)); } catch (e) { handle(e); }
  }, [token, handle]);
  useEffect(() => { void reload(); }, [reload]);

  async function run(fn: () => Promise<unknown>) {
    setBusy(true); setError(null);
    try { await fn(); await reload(); } catch (e) { handle(e); } finally { setBusy(false); }
  }

  async function onAdd(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    const get = (k: string) => String(f.get(k) ?? "").trim();
    await run(async () => {
      await addUdhaar(token, {
        customerName: get("name") || undefined, customerPhone: get("phone") || undefined,
        amount: get("amount").replace(",", "."), note: get("note") || undefined, overrideLimit: true,
      });
      form.reset();
    });
  }

  function settle(c: CustomerBalance, amount: string) {
    void run(() => settleUdhaar(token, c.lastEntryId, amount.replace(",", ".")));
  }

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader><CardTitle>{t.udhaarTotalDue}: {formatRupees(ledger?.totalOutstanding ?? 0)}</CardTitle></CardHeader>
        <CardContent className="space-y-3">
          {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
          {ledger === null ? <p className="text-sm text-muted-foreground">{t.commonLoading}</p>
            : ledger.customers.length === 0 ? <p className="text-sm text-muted-foreground">{t.udhaarNoHistory}</p> : (
              <ul className="divide-y rounded-md border">
                {ledger.customers.map((c) => (
                  <li key={c.customerRef} className="space-y-2 p-3 text-sm">
                    <div className="flex items-center justify-between gap-2">
                      <div className="min-w-0">
                        <p className="truncate font-medium">{c.customerName ?? c.customerRef}</p>
                        <p className="text-xs text-muted-foreground">{c.customerPhone ?? ""} · {c.customerRef}</p>
                      </div>
                      <div className="flex items-center gap-2">
                        <Badge variant={c.status === "SETTLED" ? "secondary" : "outline"}>{c.status === "SETTLED" ? t.statusPaid : c.status === "PARTIAL" ? t.statusPartialPaid : t.statusUnpaid}</Badge>
                        <span className="font-semibold">{formatRupees(c.balance)}</span>
                      </div>
                    </div>
                    {c.balance > 0 && (
                      <div className="flex flex-wrap items-center gap-2">
                        <Input aria-label={t.udhaarAmountPaid} placeholder={t.udhaarAmountPaid} className="w-32" inputMode="decimal" maxLength={11}
                          value={pay[c.customerRef] ?? ""} onChange={(e) => setPay({ ...pay, [c.customerRef]: e.target.value })} />
                        <Button size="sm" variant="outline" disabled={busy || !(pay[c.customerRef] ?? "").trim()} onClick={() => settle(c, pay[c.customerRef] ?? "")}>
                          {t.udhaarPartialPay}
                        </Button>
                        <Button size="sm" disabled={busy} onClick={() => settle(c, c.balance.toFixed(2))}>{t.udhaarMarkPaid}</Button>
                        {c.whatsappReminderUrl && /^https:\/\/wa\.me\/\d{0,15}\?text=[A-Za-z0-9%._~-]*$/.test(c.whatsappReminderUrl) && (
                          <Button asChild size="sm" variant="ghost">
                            <a href={c.whatsappReminderUrl} target="_blank" rel="noopener noreferrer"><MessageCircle aria-hidden />{t.shareWhatsapp}</a>
                          </Button>
                        )}
                      </div>
                    )}
                  </li>
                ))}
              </ul>
            )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader><CardTitle className="text-base">{t.udhaarAdd}</CardTitle></CardHeader>
        <CardContent>
          <form onSubmit={onAdd} className="space-y-3" noValidate>
            <Field label={t.udhaarCustomer} name="name" required maxLength={80} />
            <Field label={t.pubCustomerPhone} name="phone" type="tel" inputMode="numeric" optional maxLength={20} />
            <Field label={t.commonAmount} name="amount" inputMode="decimal" required maxLength={11} />
            <Field label={t.pubCustomNote} name="note" optional maxLength={255} />
            <Button type="submit" disabled={busy}>{busy && <Loader2 className="animate-spin" aria-hidden />}{t.udhaarAdd}</Button>
          </form>
        </CardContent>
      </Card>

      <Card>
        <CardHeader><CardTitle className="text-base">{t.udhaarLedger}</CardTitle></CardHeader>
        <CardContent>
          {ledger && ledger.entries.length > 0 ? (
            <ul className="divide-y rounded-md border text-sm">
              {ledger.entries.slice(0, 50).map((e) => (
                <li key={e.id} className="flex justify-between gap-2 p-2">
                  <span className="truncate">{new Date(e.createdAt).toLocaleDateString()} · {e.customerName ?? e.customerRef} · {e.entryType === "DEBIT" ? t.statusUdhaar : t.udhaarPayment}</span>
                  <span className={e.entryType === "DEBIT" ? "text-destructive" : "text-primary"}>{e.entryType === "DEBIT" ? "+" : "−"}{formatRupees(e.amount)} → {formatRupees(e.balanceAfter)}</span>
                </li>
              ))}
            </ul>
          ) : <p className="text-sm text-muted-foreground">{t.udhaarNoHistory}</p>}
        </CardContent>
      </Card>
    </div>
  );
}

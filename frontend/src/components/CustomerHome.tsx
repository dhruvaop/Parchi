import { useEffect, useState, type FormEvent } from "react";
import { Loader2 } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { SiteFooter, SiteHeader } from "@/components/chrome";
import { Field } from "@/components/Field";
import { statusLabel, toneOf } from "@/components/status";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { fmt, useI18n } from "@/i18n";
import { myParchis, type CustomerParchiRow } from "@/lib/api";
import { alertClass } from "@/lib/controls";
import { authError } from "@/lib/errors";
import { formatRupees } from "@/lib/money";

type Mode = "login" | "register";

/** Customer account and the cross-shop parchi list. Guests never need this page. */
export function CustomerHome() {
  const { t } = useI18n();
  const { ready, session, loginAsCustomer, registerCustomerAccount, logout } = useAuth();
  const [mode, setMode] = useState<Mode>("login");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [rows, setRows] = useState<CustomerParchiRow[] | null>(null);

  const customer = session?.user.role === "CUSTOMER" ? session : null;

  useEffect(() => {
    if (!customer) return;
    myParchis(customer.token).then(setRows).catch(() => setRows([]));
  }, [customer]);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const phone = String(f.get("phone") ?? "").trim();
    const password = String(f.get("password") ?? "");
    const name = String(f.get("name") ?? "").trim();
    if (!/^[6-9]\d{9}$/.test(phone.replace(/\D/g, "").slice(-10))) { setError(t.valPhone); return; }
    if (password.length < 8) { setError(fmt(t.valPasswordMin, { min: 8 })); return; }
    if (mode === "register" && !name) { setError(t.valRequired); return; }
    setBusy(true);
    setError(null);
    try {
      if (mode === "login") await loginAsCustomer(phone, password);
      else await registerCustomerAccount({ name, phone, password });
    } catch (err) {
      setError(authError(err, t));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-svh flex-col">
      <SiteHeader detail={t.custMyParchis} />
      <main id="content" tabIndex={-1} className="mx-auto w-full max-w-3xl flex-1 px-4 py-8 sm:px-6">
        {!ready && <p className="text-sm text-muted-foreground">{t.authRestoring}</p>}
        {ready && session?.user.role === "SHOPKEEPER" && (
          <p className="text-sm">{t.custGuest} <a className="font-semibold text-primary underline" href="/">{t.navShop}</a></p>
        )}
        {ready && !customer && session?.user.role !== "SHOPKEEPER" && (
          <section className="panel mx-auto max-w-md p-5 sm:p-6">
            <h1 className="text-2xl font-extrabold tracking-[-0.03em]">{mode === "login" ? t.custSignIn : t.custCreate}</h1>
            <p className="mt-1 text-sm text-muted-foreground">{t.custGuest}</p>
            <form key={mode} onSubmit={onSubmit} className="mt-5 space-y-4" noValidate>
              {mode === "register" && <Field label={t.custName} name="name" required maxLength={120} autoComplete="name" />}
              <Field label={t.phone} name="phone" type="tel" inputMode="numeric" required maxLength={20} autoComplete="tel-national" />
              <Field label={t.password} name="password" type="password" required minLength={8} maxLength={72} autoComplete={mode === "login" ? "current-password" : "new-password"} hint={t.passwordHint} />
              {error && <p role="alert" className={alertClass}>{error}</p>}
              <Button type="submit" className="w-full" disabled={busy}>{busy && <Loader2 className="animate-spin" aria-hidden />}{mode === "login" ? t.custSignIn : t.custCreate}</Button>
            </form>
            <button type="button" className="mt-3 min-h-11 text-sm font-semibold text-primary" onClick={() => { setMode(mode === "login" ? "register" : "login"); setError(null); }}>
              {mode === "login" ? t.custCreate : t.custSignIn}
            </button>
          </section>
        )}
        {customer && (
          <section className="space-y-4">
            <div className="flex items-center justify-between gap-3">
              <h1 className="text-2xl font-extrabold tracking-[-0.03em]">{t.custMyParchis}</h1>
              <Button variant="outline" size="sm" onClick={() => void logout()}>{t.signOut}</Button>
            </div>
            <p className="text-sm text-muted-foreground">{customer.user.ownerName}</p>
            {rows === null && <p className="text-sm text-muted-foreground">{t.commonLoading}</p>}
            {rows && rows.length === 0 && <p className="text-sm text-muted-foreground">{t.custEmpty}</p>}
            {rows && rows.length > 0 && (
              <ul className="space-y-2">
                {rows.map((r) => (
                  <li key={r.parchiId} className="panel flex items-center justify-between gap-3 p-4">
                    <div className="min-w-0">
                      <p className="truncate font-semibold">{r.shopName}</p>
                      <p className="text-xs text-muted-foreground">#{r.parchiId}</p>
                    </div>
                    <div className="flex shrink-0 flex-col items-end gap-1">
                      <Badge variant={toneOf(r.status)}>{statusLabel(r.status, t)}</Badge>
                      <span className="text-sm font-bold tabular-nums">{formatRupees(r.finalPayable ?? r.estimatedTotal)}</span>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </section>
        )}
      </main>
      <SiteFooter />
    </div>
  );
}

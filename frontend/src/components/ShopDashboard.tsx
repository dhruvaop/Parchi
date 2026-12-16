import { useState, type FormEvent } from "react";
import { Check, Copy, Loader2, LogOut } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { RateCardTab } from "@/components/RateCardTab";
import { ParchisTab } from "@/components/ParchisTab";
import { InsightsStrip } from "@/components/InsightsStrip";
import { ShopPageTab } from "@/components/ShopPageTab";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { LANGUAGES, useI18n } from "@/i18n";
import { ApiError, updateMyShop } from "@/lib/api";
import { alertClass, selectClass } from "@/lib/controls";
import { errorText } from "@/lib/errors";

const TABS = ["parchis", "rates", "page", "shop"] as const;

export function ShopDashboard() {
  const { t } = useI18n();
  const { session, setShop, logout } = useAuth();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [tab, setTab] = useState<(typeof TABS)[number]>("parchis");
  const [copied, setCopied] = useState(false);
  if (!session?.shop || session.user.role !== "SHOPKEEPER") return null;
  const { shop, user, token } = session;

  const langLabel = LANGUAGES.find((l) => l.code === shop.defaultLanguage)?.label ?? shop.defaultLanguage;
  const publicLink = `${window.location.origin}/p/${shop.shopSlug}`;
  const tabLabel = {
    parchis: t.navParchis,
    rates: t.navRateCard,
    page: t.shopPage,
    shop: t.navShop,
  } as const;

  async function copyLink() {
    try {
      await navigator.clipboard.writeText(publicLink);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      /* clipboard unavailable (e.g. insecure context): the link is shown above for manual copy */
    }
  }

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const get = (k: string) => String(f.get(k) ?? "").trim();
    setBusy(true);
    setError(null);
    setSaved(false);
    try {
      const updated = await updateMyShop(token, {
        shopName: get("shopName"),
        shopSlug: get("shopSlug").toLowerCase(),
        whatsappPhone: get("whatsappPhone") || null,
        address: get("address") || null,
        defaultLanguage: get("defaultLanguage"),
        upiId: get("upiId") || null,
        roundOffMode: get("roundOffMode"),
        varianceThresholdPct: Number(get("varianceThresholdPct")),
      });
      setShop(updated);
      setSaved(true);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        logout(); // token expired / invalid
        return;
      }
      setError(errorText(err, t));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-6">
      <section className="panel overflow-hidden">
        <div className="flex items-center justify-between gap-3 px-4 py-3 sm:items-start sm:px-7 sm:py-6">
          <div className="min-w-0">
            <p className="kicker hidden sm:block">{t.navShop}</p>
            <h1 className="truncate text-xl font-extrabold tracking-[-0.04em] sm:mt-2 sm:text-4xl">{shop.shopName}</h1>
            <p className="truncate text-sm text-muted-foreground">{user.ownerName}</p>
          </div>
          <Button variant="outline" size="sm" className="shrink-0" onClick={() => void logout()}>
            <LogOut aria-hidden />
            {t.signOut}
          </Button>
        </div>
        <div className="flex items-center justify-between gap-2 border-t bg-paper-strip px-4 py-2 sm:px-7 sm:py-4">
          <div className="min-w-0">
            <p className="hidden text-xs font-bold uppercase tracking-[0.14em] text-muted-foreground sm:block">{t.publicLink}</p>
            <p className="truncate font-mono text-xs sm:mt-1 sm:break-all sm:text-sm">
              <span className="sr-only sm:hidden">{t.publicLink} </span>
              {publicLink}
            </p>
          </div>
          <Button variant="outline" size="sm" className="shrink-0" onClick={() => void copyLink()}>
            {copied ? <Check aria-hidden /> : <Copy aria-hidden />}
            {copied ? t.commonCopied : t.shopCopyLink}
          </Button>
        </div>
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 px-4 py-2 text-xs sm:gap-x-6 sm:px-7 sm:py-4 sm:text-sm">
          <p>
            <span className="text-muted-foreground">{t.contactNumber}: </span>
            <span className="font-semibold">{shop.whatsappPhone ? `+91 ${shop.whatsappPhone}` : "—"}</span>
            <span className="mx-2 text-border">·</span>
            <span className="text-muted-foreground">{t.shopUpi}: </span>
            <span className="font-semibold">{shop.upiId ?? "—"}</span>
          </p>
          <div className="inline-flex items-center gap-2">
            <span className="text-muted-foreground">{t.defaultLanguage}</span>
            <Badge variant="secondary">{langLabel}</Badge>
          </div>
        </div>
      </section>

      <div className="-mx-4 overflow-x-auto px-4 sm:mx-0 sm:px-0">
        <div className="flex w-max min-w-full gap-1 rounded-full bg-white p-1 ring-1 ring-border" role="tablist">
          {TABS.map((k) => (
            <Button key={k} type="button" role="tab" aria-selected={tab === k} size="sm"
              variant={tab === k ? "default" : "ghost"} className="h-11 shrink-0 rounded-full px-4" onClick={() => setTab(k)}>
              {tabLabel[k]}
            </Button>
          ))}
        </div>
      </div>

      {tab === "parchis" && <><InsightsStrip /><ParchisTab /></>}
      {tab === "rates" && <RateCardTab />}
      {tab === "page" && <ShopPageTab />}

      {tab === "shop" && (
        <section className="panel p-5 sm:p-6">
          <h2 className="text-lg font-extrabold tracking-[-0.03em]">{t.shopProfile}</h2>
          <form onSubmit={onSubmit} className="mt-5 space-y-4" noValidate>
            <Field label={t.shopName} name="shopName" defaultValue={shop.shopName} required maxLength={120} />
            <Field label={t.shopSlug} name="shopSlug" defaultValue={shop.shopSlug} required maxLength={60} hint={t.shopSlugHint} autoCapitalize="none" />
            <Field label={t.contactNumber} name="whatsappPhone" type="tel" inputMode="numeric" defaultValue={shop.whatsappPhone ?? ""} optional maxLength={20} />
            <Field label={t.shopUpi} name="upiId" defaultValue={shop.upiId ?? ""} optional maxLength={100} hint={t.shopUpiHint} autoCapitalize="none" />
            <Field label={t.address} name="address" defaultValue={shop.address ?? ""} optional maxLength={255} />
            <div className="space-y-1.5">
              <label htmlFor="f-defaultLanguage" className="text-sm font-semibold">{t.defaultLanguage}</label>
              <select
                id="f-defaultLanguage"
                name="defaultLanguage"
                defaultValue={shop.defaultLanguage}
                className={`${selectClass} w-full`}
              >
                {LANGUAGES.map((l) => (
                  <option key={l.code} value={l.code}>{l.label}</option>
                ))}
              </select>
            </div>
            <div className="space-y-1.5">
              <label htmlFor="f-roundOffMode" className="text-sm font-semibold">{t.roundOffMode}</label>
              <select id="f-roundOffMode" name="roundOffMode" defaultValue={shop.roundOffMode} className={`${selectClass} w-full`}>
                <option value="NONE">{t.roundNone}</option>
                <option value="NEAREST_RUPEE">{t.roundNearest}</option>
                <option value="FLOOR_RUPEE">{t.roundFloor}</option>
              </select>
            </div>
            <Field label={t.varianceThreshold} name="varianceThresholdPct" type="number" inputMode="decimal"
              defaultValue={String(shop.varianceThresholdPct)} required maxLength={6} />
            {error && <p role="alert" className={alertClass}>{error}</p>}
            <div className="flex items-center gap-3">
              <Button type="submit" disabled={busy}>
                {busy && <Loader2 className="animate-spin" aria-hidden />}
                {t.saveChanges}
              </Button>
              {saved && (
                <span role="status" className="inline-flex items-center gap-1 text-sm font-semibold text-ok-fg">
                  <Check className="size-4" aria-hidden />
                  {t.saved}
                </span>
              )}
            </div>
          </form>
        </section>
      )}
    </div>
  );
}

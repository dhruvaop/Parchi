import { useState, type FormEvent } from "react";
import { Check, Copy, Link2, Loader2, LogOut, MessageCircle, Store } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { RateCardTab } from "@/components/RateCardTab";
import { ParchisTab } from "@/components/ParchisTab";
import { UdhaarTab } from "@/components/UdhaarTab";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { LANGUAGES, useI18n } from "@/i18n";
import { ApiError, updateMyShop } from "@/lib/api";
import { errorText } from "@/lib/errors";

export function ShopDashboard() {
  const { t } = useI18n();
  const { session, setShop, logout } = useAuth();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [tab, setTab] = useState<"parchis" | "rates" | "udhaar" | "shop">("parchis");
  const [copied, setCopied] = useState(false);
  if (!session) return null;
  const { shop, user, token } = session;

  const langLabel = LANGUAGES.find((l) => l.code === shop.defaultLanguage)?.label ?? shop.defaultLanguage;
  const publicLink = `${window.location.origin}/p/${shop.shopSlug}`;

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
      <Card>
        <CardHeader className="flex-row items-start justify-between gap-4">
          <div className="min-w-0 space-y-1">
            <CardTitle className="flex items-center gap-2 text-xl">
              <Store className="size-5 text-primary" aria-hidden />
              <span className="truncate">{shop.shopName}</span>
            </CardTitle>
            <CardDescription>{user.ownerName}</CardDescription>
          </div>
          <Button variant="outline" size="sm" onClick={logout}>
            <LogOut aria-hidden />
            {t.signOut}
          </Button>
        </CardHeader>
        <CardContent className="space-y-3 text-sm">
          <div className="flex items-start gap-2">
            <Link2 className="mt-0.5 size-4 shrink-0 text-muted-foreground" aria-hidden />
            <div className="min-w-0">
              <p className="text-xs text-muted-foreground">{t.publicLink}</p>
              <p className="break-all font-mono">{publicLink}</p>
              <Button variant="outline" size="sm" className="mt-2" onClick={() => void copyLink()}>
                {copied ? <Check aria-hidden /> : <Copy aria-hidden />}
                {copied ? t.commonCopied : t.shopCopyLink}
              </Button>
            </div>
          </div>
          <div className="flex items-center gap-2">
            <MessageCircle className="size-4 shrink-0 text-muted-foreground" aria-hidden />
            <span className="text-muted-foreground">{t.whatsappPhone}:</span>
            <span>{shop.whatsappPhone ? `+91 ${shop.whatsappPhone}` : "—"}</span>
          </div>
          <div className="flex items-center gap-2">
            <span className="text-muted-foreground">{t.defaultLanguage}:</span>
            <Badge variant="secondary">{langLabel}</Badge>
          </div>
        </CardContent>
      </Card>

      <div className="grid grid-cols-4 gap-1 rounded-lg bg-muted p-1" role="tablist">
        {(["parchis", "rates", "udhaar", "shop"] as const).map((k) => (
          <Button key={k} type="button" role="tab" aria-selected={tab === k} size="sm"
            variant={tab === k ? "default" : "ghost"} onClick={() => setTab(k)}>
            {k === "rates" ? t.navRateCard : k === "parchis" ? t.navParchis : k === "udhaar" ? t.navUdhaar : t.navShop}
          </Button>
        ))}
      </div>

      {tab === "rates" && <RateCardTab />}
      {tab === "parchis" && <ParchisTab />}
      {tab === "udhaar" && <UdhaarTab />}

      {tab === "shop" && (
      <Card>
        <CardHeader>
          <CardTitle>{t.shopProfile}</CardTitle>
        </CardHeader>
        <CardContent>
          <form onSubmit={onSubmit} className="space-y-4" noValidate>
            <Field label={t.shopName} name="shopName" defaultValue={shop.shopName} required maxLength={120} />
            <Field label={t.shopSlug} name="shopSlug" defaultValue={shop.shopSlug} required maxLength={60} hint={t.shopSlugHint} autoCapitalize="none" />
            <Field label={t.whatsappPhone} name="whatsappPhone" type="tel" inputMode="numeric" defaultValue={shop.whatsappPhone ?? ""} optional maxLength={20} />
            <Field label={t.address} name="address" defaultValue={shop.address ?? ""} optional maxLength={255} />
            <div className="space-y-1.5">
              <label htmlFor="f-defaultLanguage" className="text-sm font-medium">{t.defaultLanguage}</label>
              <select
                id="f-defaultLanguage"
                name="defaultLanguage"
                defaultValue={shop.defaultLanguage}
                className="flex h-9 w-full rounded-md border border-input bg-background px-3 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                {LANGUAGES.map((l) => (
                  <option key={l.code} value={l.code}>{l.label}</option>
                ))}
              </select>
            </div>
            {error && (
              <p role="alert" className="rounded-md border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive">
                {error}
              </p>
            )}
            <div className="flex items-center gap-3">
              <Button type="submit" disabled={busy}>
                {busy && <Loader2 className="animate-spin" aria-hidden />}
                {t.saveChanges}
              </Button>
              {saved && (
                <span role="status" className="inline-flex items-center gap-1 text-sm text-primary">
                  <Check className="size-4" aria-hidden />
                  {t.saved}
                </span>
              )}
            </div>
          </form>
        </CardContent>
      </Card>
      )}
    </div>
  );
}

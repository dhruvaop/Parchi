import { useEffect, useMemo, useState, type FormEvent } from "react";
import { CheckCircle2, Loader2, Plus, ShoppingBasket, Trash2 } from "lucide-react";
import { Field } from "@/components/Field";
import { LanguageSwitcher } from "@/components/LanguageSwitcher";
import { QuickParse } from "@/components/QuickParse";
import { useUnitLabel } from "@/components/UnitText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { LANGUAGES, fmt, hasSavedLang, useI18n, type LangCode } from "@/i18n";
import {
  ApiError, getGuestParchi, getPublicShop, parsePublic, parsedToLine, submitGuestParchi, type ParsedLine,
  type BaseUnit, type GuestLine, type GuestLineInput, type GuestParchiView, type PublicItem, type PublicShop,
} from "@/lib/api";
import { errorText } from "@/lib/errors";
import { UNITS_FOR_BASE, formatPaise, formatQty, formatRupees, lineTotalPaise, toMilli, toPaise, typeForUnit } from "@/lib/money";

type DraftLine = {
  key: number;
  item: PublicItem | null; // null = free-text note line
  text: string;
  qty: string;
  unit: BaseUnit;
  parsed?: ParsedLine; // from the shorthand parser (priced by the server preview)
};

let nextKey = 1;

/** Zero-login customer parchi builder served at /p/:shopSlug. Everything the server returns is rendered as text nodes. */
export function CustomerParchi({ slug }: { slug: string }) {
  const { t, setLang } = useI18n();
  const unitLabel = useUnitLabel();
  const [shop, setShop] = useState<PublicShop | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [lines, setLines] = useState<DraftLine[]>([]);
  const [note, setNote] = useState("");
  const [noteQty, setNoteQty] = useState("1");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // The guest token is kept in component memory only (never localStorage/sessionStorage/cookies/URL).
  const [submitted, setSubmitted] = useState<{ view: GuestParchiView; warnings: string[] } | null>(null);

  useEffect(() => {
    const ac = new AbortController();
    getPublicShop(slug, ac.signal)
      .then((s) => {
        setShop(s);
        if (!hasSavedLang() && LANGUAGES.some((l) => l.code === s.defaultLanguage)) setLang(s.defaultLanguage as LangCode);
      })
      .catch((e: unknown) => {
        if (e instanceof DOMException && e.name === "AbortError") return;
        setLoadError(e instanceof ApiError && e.status === 404 ? t.pubShopNotFound : t.errGeneric);
      });
    return () => ac.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [slug]);

  const totals = useMemo(() => {
    let sum = 0n;
    let unpriced = 0;
    const per = lines.map((l) => {
      if (l.parsed) {
        if (l.parsed.estimatedLineTotal === null || l.parsed.lineStatus === "OUT_OF_STOCK") { unpriced += 1; return null; }
        const p = toPaise(l.parsed.estimatedLineTotal);
        sum += p;
        return p;
      }
      const q = toMilli(l.qty);
      if (!l.item || q === null) { unpriced += l.item ? 0 : 1; return null; }
      const p = lineTotalPaise(q, l.unit, l.item.baseUnit, toPaise(l.item.ratePerBaseUnit));
      if (p !== null) sum += p;
      return p;
    });
    return { sum, per, unpriced };
  }, [lines]);

  function addItem(item: PublicItem, qty: string, unit: BaseUnit) {
    if (toMilli(qty) === null) return;
    setLines((ls) => [...ls, { key: nextKey++, item, text: item.canonicalName, qty, unit }]);
  }

  function addNote() {
    const text = note.trim();
    if (!text || toMilli(noteQty) === null) return;
    setLines((ls) => [...ls, { key: nextKey++, item: null, text: text.slice(0, 80), qty: noteQty, unit: "PCS" }]);
    setNote("");
    setNoteQty("1");
  }

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const name = String(f.get("customerName") ?? "").trim();
    const phone = String(f.get("customerPhone") ?? "").trim();
    if (!name || lines.length === 0) return;
    const payload: GuestLineInput[] = lines.map((l) => l.parsed ? parsedToLine(l.parsed) : ({
      rateCardItemId: l.item ? l.item.id : null,
      rawLineText: `${formatQty(Number(toMilli(l.qty)) / 1000)} ${unitLabel(l.unit)} ${l.text}`.slice(0, 120),
      requestedType: typeForUnit(l.unit),
      requestedQty: (l.qty.trim().replace(",", ".")),
      requestedUnit: l.unit,
    }));
    setBusy(true);
    setError(null);
    try {
      const created = await submitGuestParchi(slug, { customerName: name, customerPhone: phone || undefined, lines: payload });
      const view = await getGuestParchi(created.parchiId, created.guestToken); // read-only view via X-Parchi-Token
      setSubmitted({ view, warnings: created.warnings });
    } catch (err) {
      setError(errorText(err, t));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-svh flex-col">
      <header className="border-b bg-card">
        <div className="mx-auto flex max-w-3xl items-center justify-between gap-4 px-4 py-3">
          <div className="flex min-w-0 items-center gap-2">
            <ShoppingBasket className="size-6 shrink-0 text-primary" aria-hidden />
            <span className="truncate text-lg font-bold tracking-tight">{shop ? shop.shopName : t.brand}</span>
          </div>
          <LanguageSwitcher />
        </div>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 space-y-6 px-4 py-8">
        {loadError && <p role="alert" className="rounded-md border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive">{loadError}</p>}
        {!shop && !loadError && <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="size-4 animate-spin" aria-hidden />{t.commonLoading}</p>}

        {shop && submitted && <SubmittedView view={submitted.view} warnings={submitted.warnings} />}

        {shop && !submitted && (
          <>
            <section>
              <h1 className="text-2xl font-bold tracking-tight">{t.pubTitle}</h1>
              {shop.address && <p className="mt-1 text-sm text-muted-foreground">{shop.address}</p>}
            </section>

            <Card>
              <CardHeader><CardTitle>{t.pubTodayRates}</CardTitle></CardHeader>
              <CardContent>
                {shop.items.length === 0 ? (
                  <p className="text-sm text-muted-foreground">{t.commonEmpty}</p>
                ) : (
                  <ul className="divide-y rounded-md border">
                    {shop.items.map((it) => <ItemRow key={it.id} item={it} onAdd={addItem} />)}
                  </ul>
                )}
              </CardContent>
            </Card>

            <QuickParse
              parse={(text) => parsePublic(slug, text)}
              onAdd={(ps) => setLines((ls) => [...ls, ...ps.slice(0, Math.max(0, 50 - ls.length)).map((p) => ({
                key: nextKey++, item: null, text: p.canonicalName ?? p.rawLineText,
                qty: String(p.requestedQty), unit: (p.requestedUnit === "INR" ? "PCS" : p.requestedUnit) as BaseUnit, parsed: p,
              }))])}
            />

            <Card>
              <CardHeader><CardTitle className="text-base">{t.pubCustomNote}</CardTitle><CardDescription>{t.unmHelp}</CardDescription></CardHeader>
              <CardContent className="flex flex-wrap items-end gap-2">
                <div className="min-w-40 flex-1">
                  <label htmlFor="note" className="text-sm font-medium">{t.commonItem}</label>
                  <Input id="note" value={note} maxLength={80} onChange={(e) => setNote(e.target.value)} />
                </div>
                <div className="w-24">
                  <label htmlFor="noteQty" className="text-sm font-medium">{t.commonQty}</label>
                  <Input id="noteQty" inputMode="decimal" value={noteQty} maxLength={9} onChange={(e) => setNoteQty(e.target.value)} />
                </div>
                <Button type="button" variant="outline" onClick={addNote}><Plus aria-hidden />{t.pubAdd}</Button>
              </CardContent>
            </Card>

            <form onSubmit={onSubmit} noValidate className="space-y-4">
              <Card>
                <CardHeader>
                  <CardTitle>{t.pubYourParchi}</CardTitle>
                  <CardDescription>{fmt(t.estItemsCount, { n: lines.length })}</CardDescription>
                </CardHeader>
                <CardContent className="space-y-4">
                  {lines.length === 0 ? (
                    <p className="text-sm text-muted-foreground">{t.estNoItems}</p>
                  ) : (
                    <ul className="divide-y rounded-md border">
                      {lines.map((l, idx) => {
                        const p = totals.per[idx];
                        return (
                          <li key={l.key} className="flex items-center justify-between gap-3 p-3 text-sm">
                            <div className="min-w-0">
                              <p className="truncate font-medium">{l.text}</p>
                              <p className="text-muted-foreground">{l.parsed?.requestedType === "AMOUNT_INR" ? formatRupees(l.parsed.requestedQty) : `${formatQty(Number(toMilli(l.qty) ?? 0n) / 1000)} ${unitLabel(l.unit)}`}</p>
                            </div>
                            <div className="flex items-center gap-2">
                              {p !== null && p !== undefined ? <span>{formatPaise(p)}</span> : <Badge variant="outline">{t.unmQuoteLater}</Badge>}
                              <Button type="button" variant="ghost" size="icon" aria-label={t.estRemoveLine}
                                onClick={() => setLines((ls) => ls.filter((x) => x.key !== l.key))}>
                                <Trash2 aria-hidden />
                              </Button>
                            </div>
                          </li>
                        );
                      })}
                    </ul>
                  )}
                  <div className="flex items-center justify-between border-t pt-3">
                    <span className="font-semibold">{t.estTotal}</span>
                    <span className="text-lg font-bold">{formatPaise(totals.sum)}</span>
                  </div>
                  {totals.unpriced > 0 && <p className="text-xs text-muted-foreground">{t.unmHelp}</p>}
                  <p className="text-xs text-muted-foreground">{t.estLooseNote}</p>
                </CardContent>
              </Card>

              <Card>
                <CardContent className="space-y-4 pt-6">
                  <Field label={t.pubCustomerName} name="customerName" required maxLength={80} autoComplete="name" />
                  <Field label={t.pubCustomerPhone} name="customerPhone" type="tel" inputMode="numeric" optional maxLength={20} autoComplete="tel-national" />
                  {error && <p role="alert" className="rounded-md border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p>}
                  <Button type="submit" className="w-full" disabled={busy || lines.length === 0}>
                    {busy && <Loader2 className="animate-spin" aria-hidden />}{t.pubSubmit}
                  </Button>
                </CardContent>
              </Card>
            </form>
          </>
        )}
        <p className="text-center text-xs text-muted-foreground">{t.disclaimerNotGst}</p>
      </main>

      <footer className="border-t bg-card">
        <p className="mx-auto max-w-3xl px-4 py-3 text-center text-xs text-muted-foreground">{t.brand} · {t.creatorFooter}</p>
      </footer>
    </div>
  );
}

function ItemRow({ item, onAdd }: { item: PublicItem; onAdd: (item: PublicItem, qty: string, unit: BaseUnit) => void }) {
  const { t } = useI18n();
  const unitLabel = useUnitLabel();
  const [qty, setQty] = useState("");
  const [unit, setUnit] = useState<BaseUnit>(item.baseUnit);
  const options = UNITS_FOR_BASE[item.baseUnit];
  const valid = item.inStock && toMilli(qty) !== null;
  return (
    <li className="flex flex-wrap items-center justify-between gap-3 p-3">
      <div className="min-w-0">
        <p className="truncate font-medium">{item.canonicalName}</p>
        <p className="text-sm text-muted-foreground">{formatRupees(item.ratePerBaseUnit)} / {unitLabel(item.baseUnit)}</p>
      </div>
      {item.inStock ? (
        <div className="flex items-center gap-2">
          <Input aria-label={t.commonQty} className="w-20" inputMode="decimal" placeholder="0.5" maxLength={9} value={qty} onChange={(e) => setQty(e.target.value)} />
          {options.length > 1 ? (
            <select aria-label={t.rateUnit} value={unit} onChange={(e) => setUnit(e.target.value as BaseUnit)}
              className="h-9 rounded-md border border-input bg-background px-2 text-sm">
              {options.map((u) => <option key={u} value={u}>{unitLabel(u)}</option>)}
            </select>
          ) : <span className="text-sm">{unitLabel(unit)}</span>}
          <Button type="button" size="sm" disabled={!valid} onClick={() => { onAdd(item, qty, unit); setQty(""); }}>
            <Plus aria-hidden />{t.pubAdd}
          </Button>
        </div>
      ) : (
        <Badge variant="secondary">{t.statusOutOfStock}</Badge>
      )}
    </li>
  );
}

function SubmittedView({ view, warnings }: { view: GuestParchiView; warnings: string[] }) {
  const { t } = useI18n();
  const unitLabel = useUnitLabel();
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><CheckCircle2 className="size-5 text-primary" aria-hidden />{t.pubSent}</CardTitle>
        <CardDescription>#{view.parchiId} · {view.customerName}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        <ul className="divide-y rounded-md border">
          {view.lines.map((l: GuestLine) => (
            <li key={l.id} className="flex items-center justify-between gap-3 p-3 text-sm">
              <div className="min-w-0">
                <p className="truncate font-medium">{l.canonicalName ?? l.rawLineText}</p>
                <p className="text-muted-foreground">{formatQty(l.requestedQty)} {unitLabel(l.requestedUnit)}</p>
              </div>
              {l.estimatedLineTotal !== null ? <span>{formatRupees(l.estimatedLineTotal)}</span> : <Badge variant="outline">{t.unmQuoteLater}</Badge>}
            </li>
          ))}
        </ul>
        <div className="flex items-center justify-between border-t pt-3">
          <span className="font-semibold">{t.estTotal}</span>
          <span className="text-lg font-bold">{formatRupees(view.estimatedTotal)}</span>
        </div>
        {warnings.length > 0 && <p className="text-xs text-muted-foreground">{t.unmHelp}</p>}
        <p className="rounded-md bg-muted px-3 py-2 text-sm">{t.pubKeepOpen}</p>
      </CardContent>
    </Card>
  );
}

import { useEffect, useMemo, useState, type FormEvent } from "react";
import { CheckCircle2, Loader2, Plus, Trash2 } from "lucide-react";
import { SiteFooter, SiteHeader } from "@/components/chrome";
import { GroceryThumb, ImageCredit } from "@/components/GroceryThumb";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { QuickParse } from "@/components/QuickParse";
import { useUnitLabel } from "@/components/UnitText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { LANGUAGES, fmt, hasSavedLang, useI18n, type LangCode } from "@/i18n";
import {
  ApiError, getGuestParchi, getPublicShop, parsePublic, parsedToLine, submitGuestParchi, type ParsedLine,
  type BaseUnit, type GuestLine, type GuestLineInput, type GuestParchiView, type PublicItem, type PublicShop,
} from "@/lib/api";
import { alertClass, selectClass } from "@/lib/controls";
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
  const { session } = useAuth();
  const customerToken = session?.user.role === "CUSTOMER" ? session.token : undefined;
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
      const created = await submitGuestParchi(slug, { customerName: name, customerPhone: phone || undefined, lines: payload }, customerToken);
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
      <SiteHeader detail={shop?.shopName ?? slug} />
      <main id="content" tabIndex={-1} className="mx-auto w-full max-w-6xl flex-1 space-y-8 px-4 py-8 sm:px-6 sm:py-12">
        {loadError && <p role="alert" className={alertClass}>{loadError}</p>}
        {!shop && !loadError && <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="size-4 animate-spin" aria-hidden />{t.commonLoading}</p>}

        {shop && (
          <header className="rise">
            <p className="kicker">{t.pubTitle}</p>
            <h1 className="mt-2 text-4xl font-extrabold tracking-[-0.04em] sm:text-5xl">{shop.shopName}</h1>
            {shop.address && <p className="mt-2 text-muted-foreground">{shop.address}</p>}
            {shop.upiId && <p className="mt-2 text-sm"><span className="text-muted-foreground">{t.shopUpi}: </span><span className="font-semibold">{shop.upiId}</span></p>}
            <p className="mt-2 max-w-xl text-sm text-muted-foreground">{t.payOutside}</p>
          </header>
        )}

        {shop && submitted && <SubmittedView view={submitted.view} warnings={submitted.warnings} />}

        {shop && !submitted && (
          <div className="grid items-start gap-8 lg:grid-cols-[minmax(0,1.05fr)_minmax(0,0.95fr)] lg:gap-10">
            <section className="space-y-4">
              <div>
                <span className="text-4xl font-extrabold tracking-[-0.04em] text-primary">01</span>
                <h2 className="mt-1 text-2xl font-extrabold tracking-[-0.03em]">{t.pubTodayRates}</h2>
              </div>
              {shop.items.length === 0 ? (
                <p className="text-sm text-muted-foreground">{t.commonEmpty}</p>
              ) : (
                <>
                <ul className="grid gap-3">
                  {shop.items.map((it) => <ItemRow key={it.id} item={it} onAdd={addItem} />)}
                </ul>
                <ImageCredit items={shop.items.map((it) => ({ name: it.canonicalName, aliases: it.aliases }))} />
                </>
              )}
            </section>

            <div className="space-y-8 lg:sticky lg:top-20">
            <section className="space-y-4">
              <span className="text-4xl font-extrabold tracking-[-0.04em] text-primary">02</span>
              <QuickParse
                parse={(text) => parsePublic(slug, text)}
                onAdd={(ps) => setLines((ls) => [...ls, ...ps.slice(0, Math.max(0, 50 - ls.length)).map((p) => ({
                  key: nextKey++, item: null, text: p.canonicalName ?? p.rawLineText,
                  qty: String(p.requestedQty), unit: (p.requestedUnit === "INR" ? "PCS" : p.requestedUnit) as BaseUnit, parsed: p,
                }))])}
              />
              <section className="panel p-5 sm:p-6">
                <h3 className="text-base font-extrabold tracking-[-0.03em]">{t.pubCustomNote}</h3>
                <p className="mt-1 text-sm text-muted-foreground">{t.unmHelp}</p>
                <div className="mt-4 flex flex-wrap items-end gap-2">
                  <div className="min-w-40 flex-1">
                    <label htmlFor="note" className="text-sm font-semibold">{t.commonItem}</label>
                    <Input id="note" value={note} maxLength={80} onChange={(e) => setNote(e.target.value)} />
                  </div>
                  <div className="w-28">
                    <label htmlFor="noteQty" className="text-sm font-semibold">{t.commonQty}</label>
                    <Input id="noteQty" inputMode="decimal" value={noteQty} maxLength={9} onChange={(e) => setNoteQty(e.target.value)} />
                  </div>
                  <Button type="button" variant="outline" onClick={addNote}><Plus aria-hidden />{t.pubAdd}</Button>
                </div>
              </section>
            </section>

            <form onSubmit={onSubmit} noValidate className="space-y-4">
              <div>
                <span className="text-4xl font-extrabold tracking-[-0.04em] text-primary">03</span>
                <h2 className="mt-1 text-2xl font-extrabold tracking-[-0.03em]">{t.pubYourParchi}</h2>
              </div>
              <div className="receipt p-5 sm:p-6">
                <p className="text-sm text-muted-foreground">{fmt(t.estItemsCount, { n: lines.length })}</p>
                {lines.length === 0 ? (
                  <p className="mt-3 text-sm text-muted-foreground">{t.estNoItems}</p>
                ) : (
                  <ul className="mt-3 space-y-2">
                    {lines.map((l, idx) => {
                      const p = totals.per[idx];
                      return (
                        <li key={l.key} className="flex items-center justify-between gap-3 rounded-2xl border border-receipt-edge bg-white/70 p-3 text-sm">
                          <div className="min-w-0">
                            <p className="truncate font-semibold">{l.text}</p>
                            <p className="text-muted-foreground">{l.parsed?.requestedType === "AMOUNT_INR" ? formatRupees(l.parsed.requestedQty) : `${formatQty(Number(toMilli(l.qty) ?? 0n) / 1000)} ${unitLabel(l.unit)}`}</p>
                          </div>
                          <div className="flex items-center gap-2">
                            {p !== null && p !== undefined ? <span className="font-bold tabular-nums">{formatPaise(p)}</span> : <Badge variant="check">{t.unmQuoteLater}</Badge>}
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
                <div className="receipt-rule mt-4 flex items-center justify-between pt-3">
                  <span className="font-extrabold">{t.estTotal}</span>
                  <span className="text-xl font-extrabold tabular-nums">{formatPaise(totals.sum)}</span>
                </div>
                {totals.unpriced > 0 && <p className="mt-2 text-xs text-muted-foreground">{t.unmHelp}</p>}
                <p className="mt-2 text-xs leading-relaxed text-muted-foreground">{t.estLooseNote}</p>
              </div>

              <section className="panel p-5 sm:p-6">
                <div className="space-y-4">
                  <Field label={t.pubCustomerName} name="customerName" required maxLength={80} autoComplete="name" />
                  <Field label={t.pubCustomerPhone} name="customerPhone" type="tel" inputMode="numeric" optional maxLength={20} autoComplete="tel-national" />
                  {error && <p role="alert" className={alertClass}>{error}</p>}
                  <Button type="submit" className="w-full" disabled={busy || lines.length === 0}>
                    {busy && <Loader2 className="animate-spin" aria-hidden />}{t.pubSubmit}
                  </Button>
                </div>
              </section>
            </form>
            </div>
          </div>
        )}
        <p className="text-center text-xs text-muted-foreground">{t.disclaimerNotGst}</p>
      </main>
      <SiteFooter />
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
    <li className="panel p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex min-w-0 gap-3">
          <GroceryThumb name={item.canonicalName} aliases={item.aliases} />
          <div className="min-w-0">
          <p className="truncate font-semibold">{item.canonicalName}</p>
          <p className="text-sm text-muted-foreground">{formatRupees(item.ratePerBaseUnit)} / {unitLabel(item.baseUnit)}</p>
          </div>
        </div>
        {!item.inStock && <Badge variant="stop">{t.statusOutOfStock}</Badge>}
      </div>
      {item.inStock && (
        <div className="mt-3 flex flex-wrap items-center gap-2">
          <Input aria-label={t.commonQty} className="h-11 w-24" inputMode="decimal" placeholder="0.5" maxLength={9} value={qty} onChange={(e) => setQty(e.target.value)} />
          {options.length > 1 ? (
            <select aria-label={t.rateUnit} value={unit} onChange={(e) => setUnit(e.target.value as BaseUnit)}
              className={`${selectClass} h-11 w-auto`}>
              {options.map((u) => <option key={u} value={u}>{unitLabel(u)}</option>)}
            </select>
          ) : <span className="text-sm font-semibold">{unitLabel(unit)}</span>}
          <Button type="button" size="sm" className="h-11" disabled={!valid} onClick={() => { onAdd(item, qty, unit); setQty(""); }}>
            <Plus aria-hidden />{t.pubAdd}
          </Button>
        </div>
      )}
    </li>
  );
}

function SubmittedView({ view, warnings }: { view: GuestParchiView; warnings: string[] }) {
  const { t } = useI18n();
  const unitLabel = useUnitLabel();
  return (
    <section className="receipt p-5 sm:p-6">
      <div className="flex items-start gap-3">
        <CheckCircle2 className="mt-0.5 size-6 shrink-0 text-ok-fg" aria-hidden />
        <div>
          <h2 className="text-xl font-extrabold tracking-[-0.03em]">{t.pubSent}</h2>
          <p className="mt-1 text-sm text-muted-foreground">#{view.parchiId} · {view.customerName}</p>
        </div>
      </div>
      <ul className="mt-4 space-y-2">
        {view.lines.map((l: GuestLine) => (
          <li key={l.id} className="flex items-center justify-between gap-3 rounded-2xl border border-receipt-edge bg-white/70 p-3 text-sm">
            <div className="min-w-0">
              <p className="truncate font-semibold">{l.canonicalName ?? l.rawLineText}</p>
              <p className="text-muted-foreground">{formatQty(l.requestedQty)} {unitLabel(l.requestedUnit)}</p>
            </div>
            {l.estimatedLineTotal !== null ? <span className="font-bold tabular-nums">{formatRupees(l.estimatedLineTotal)}</span> : <Badge variant="check">{t.unmQuoteLater}</Badge>}
          </li>
        ))}
      </ul>
      <div className="receipt-rule mt-4 flex items-center justify-between pt-3">
        <span className="font-extrabold">{t.estTotal}</span>
        <span className="text-xl font-extrabold tabular-nums">{formatRupees(view.estimatedTotal)}</span>
      </div>
      {warnings.length > 0 && <p className="mt-2 text-xs text-muted-foreground">{t.unmHelp}</p>}
      <p className="mt-3 rounded-xl bg-white/70 px-3 py-2 text-sm leading-relaxed">{t.pubKeepOpen}</p>
    </section>
  );
}

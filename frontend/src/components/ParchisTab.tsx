import { useCallback, useEffect, useRef, useState } from "react";
import { ArrowLeft, Check, Loader2, Printer, Trash2 } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { QuickParse } from "@/components/QuickParse";
import { statusLabel, toneOf } from "@/components/status";
import { useUnitLabel } from "@/components/UnitText";
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { fmt, useI18n } from "@/i18n";
import {
  ApiError, createShopParchi, deleteParchi, getParchi, listParchis, listRateCard, parseShop, parsedToLine, reconcileParchi,
  type ParchiDetail, type ParchiLine, type ParchiSummary, type RateItem, type ReconcileLineInput,
} from "@/lib/api";
import { alertClass, focusRing, selectClass } from "@/lib/controls";
import { errorText } from "@/lib/errors";
import { formatQty, formatRupees } from "@/lib/money";
import { WEIGH_LINE_STATUSES } from "@/components/weighLineStatuses";

const STATUSES = ["", "DRAFT", "ESTIMATED", "WEIGHING", "FINALIZED", "CANCELLED"];

type DeleteTarget = { id: number; name: string };

function slipName(name: string | null, id: number) {
  const trimmed = name?.trim();
  return trimmed ? trimmed : `#${id}`;
}

export function ParchisTab() {
  const { t } = useI18n();
  const { session, logout } = useAuth();
  const token = session?.token ?? "";
  const [items, setItems] = useState<ParchiSummary[] | null>(null);
  const [filter, setFilter] = useState("");
  const [openId, setOpenId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [walkInName, setWalkInName] = useState("");
  const [pending, setPending] = useState<DeleteTarget | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [dialogError, setDialogError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const deletingRef = useRef(false);
  const restoreFocus = useRef(false);
  const headingRef = useRef<HTMLHeadingElement>(null);

  const handle = useCallback((e: unknown, opts?: { authFailure?: boolean }) => {
    // Expired / invalid session token on an authenticated call -> sign out cleanly (the login screen's 401 keeps its message).
    if (e instanceof ApiError && e.status === 401 && opts?.authFailure !== false) { logout(); return; }
    setError(errorText(e, t));
  }, [logout, t]);

  const reload = useCallback(async () => {
    try { setItems(await listParchis(token, filter || undefined)); } catch (e) { handle(e); }
  }, [token, filter, handle]);
  useEffect(() => { void reload(); }, [reload]);
  useEffect(() => {
    if (!notice) return;
    const timer = window.setTimeout(() => setNotice(null), 4000);
    return () => window.clearTimeout(timer);
  }, [notice]);
  useEffect(() => {
    if (!restoreFocus.current || openId !== null) return;
    headingRef.current?.focus();
  }, [openId, notice, items]);

  async function confirmDelete() {
    if (!pending || deletingRef.current) return;
    deletingRef.current = true;
    setDeleting(true);
    setDialogError(null);
    const target = pending;
    const gone = (message: string) => {
      setItems((prev) => prev?.filter((row) => row.id !== target.id) ?? prev);
      if (openId === target.id) setOpenId(null);
      void reload();
      restoreFocus.current = true;
      setDialogError(null);
      setNotice(message);
      setPending(null);
    };
    try {
      await deleteParchi(token, target.id);
      gone(t.parchiDeleted);
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) { logout(); return; }
      // Already deleted on another device: same 404 as a missing id. Do not show the English server text.
      if (e instanceof ApiError && e.status === 404) { gone(t.parchiAlreadyGone); return; }
      setDialogError(errorText(e, t));
    } finally {
      deletingRef.current = false;
      setDeleting(false);
    }
  }

  function askDelete(target: DeleteTarget) {
    setDialogError(null);
    setPending(target);
  }

  return (
    <div className="space-y-4">
      {openId !== null ? (
        <ReconcileView id={openId} onBack={() => { setOpenId(null); void reload(); }} onAskDelete={askDelete} />
      ) : (
      <>
      <QuickParse
        parse={(text) => parseShop(token, text)}
        actionLabel={t.shortParse}
        onAdd={async (lines) => {
          setError(null);
          try {
            const d = await createShopParchi(token, { customerName: walkInName.trim() || t.walkIn, lines: lines.slice(0, 50).map(parsedToLine) });
            setOpenId(d.id);
          } catch (e) { handle(e); }
        }}
      />
      <Input aria-label={t.pubCustomerName} placeholder={t.pubCustomerName} value={walkInName} maxLength={80}
        onChange={(e) => setWalkInName(e.target.value)} />
      <section className="panel p-5 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 ref={headingRef} tabIndex={-1} className="rounded-md text-lg font-extrabold tracking-[-0.03em] focus:outline focus:outline-2 focus:outline-offset-2 focus:outline-[#182473]">{t.navParchis}</h2>
          <select aria-label={t.weighMarkAs} value={filter} onChange={(e) => setFilter(e.target.value)}
            className={`${selectClass} w-auto`}>
            {STATUSES.map((s) => <option key={s} value={s}>{s ? statusLabel(s, t) : "—"}</option>)}
          </select>
        </div>
        {error && <p role="alert" className={`mt-3 ${alertClass}`}>{error}</p>}
        <div className="mt-4">
          {items === null ? (
            <p className="text-sm text-muted-foreground">{t.commonLoading}</p>
          ) : items.length === 0 ? (
            <p className="text-sm text-muted-foreground">{t.commonEmpty}</p>
          ) : (
            <ul className="space-y-2">
              {items.map((p) => (
                <li key={p.id} className="flex items-stretch gap-1 rounded-2xl border bg-white pr-1">
                  <button type="button" onClick={() => setOpenId(p.id)} className={`flex min-h-11 flex-1 items-center justify-between gap-3 rounded-2xl px-4 py-3 text-left transition-colors hover:bg-muted ${focusRing}`}>
                    <div className="min-w-0">
                      <p className="truncate font-semibold">{p.parchiRef} · {p.customerName ?? "—"}</p>
                      <p className="text-xs text-muted-foreground">{fmtInt(p.lineCount)} · {new Date(p.createdAt).toLocaleString()}</p>
                    </div>
                    <div className="flex shrink-0 items-center gap-2">
                      <Badge variant={toneOf(p.status)}>{statusLabel(p.status, t)}</Badge>
                      <span className="text-sm font-bold tabular-nums">{formatRupees(p.finalPayable ?? p.estimatedSubtotal)}</span>
                    </div>
                  </button>
                  <Button type="button" variant="ghost" size="icon" className="my-auto text-stop-fg hover:bg-stop-bg hover:text-stop-fg"
                    aria-label={`${t.parchiDelete}: ${slipName(p.customerName, p.id)}`}
                    onClick={() => askDelete({ id: p.id, name: slipName(p.customerName, p.id) })}>
                    <Trash2 aria-hidden />
                  </Button>
                </li>
              ))}
            </ul>
          )}
        </div>
      </section>
      </>
      )}
      <AlertDialog open={pending !== null} onOpenChange={(open) => { if (!open && !deleting) { setPending(null); setDialogError(null); } }}>
        <AlertDialogContent
          onCloseAutoFocus={(event) => {
            if (!restoreFocus.current) return;
            event.preventDefault();
            restoreFocus.current = false;
            requestAnimationFrame(() => headingRef.current?.focus());
          }}
        >
          <AlertDialogTitle>{t.parchiDeleteTitle}</AlertDialogTitle>
          <AlertDialogDescription asChild>
            <div className="mt-2 space-y-2 text-sm leading-relaxed text-muted-foreground">
              <p>{fmt(t.parchiDeleteBody, { name: pending?.name ?? "" })}</p>
            </div>
          </AlertDialogDescription>
          {dialogError && <p role="alert" className={`mt-3 ${alertClass}`}>{dialogError}</p>}
          <div className="mt-6 flex flex-wrap justify-end gap-2">
            <AlertDialogCancel type="button" disabled={deleting}>{t.commonCancel}</AlertDialogCancel>
            <AlertDialogAction type="button" disabled={deleting} onClick={(event) => { event.preventDefault(); void confirmDelete(); }}>
              {deleting && <Loader2 className="animate-spin" aria-hidden />}
              {deleting ? t.parchiDeleting : t.parchiDelete}
            </AlertDialogAction>
          </div>
        </AlertDialogContent>
      </AlertDialog>
      {notice && (
        <div role="status" className="fixed bottom-4 left-1/2 z-50 max-w-[min(100%-2rem,24rem)] -translate-x-1/2 rounded-full border border-ok-fg/20 bg-ok-bg px-4 py-3 text-center text-sm font-semibold text-ok-fg shadow-lg">
          {notice}
        </div>
      )}
    </div>
  );
}

function fmtInt(n: number) {
  return `${n} ×`;
}

type Edit = { qty: string; status: string; rate: string; subId: string; note: string };

function ReconcileView({ id, onBack, onAskDelete }: { id: number; onBack: () => void; onAskDelete: (target: DeleteTarget) => void }) {
  const { t } = useI18n();
  const unitLabel = useUnitLabel();
  const { session, logout } = useAuth();
  const token = session?.token ?? "";
  const [p, setP] = useState<ParchiDetail | null>(null);
  const [edits, setEdits] = useState<Record<number, Edit>>({});
  const [catalog, setCatalog] = useState<RateItem[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handle = useCallback((e: unknown) => {
    if (e instanceof ApiError && e.status === 401) { logout(); return; }
    setError(errorText(e, t));
  }, [logout, t]);

  const load = useCallback((d: ParchiDetail) => {
    setP(d);
    const e: Record<number, Edit> = {};
    d.lines.forEach((l) => {
      e[l.id] = {
        qty: l.requestedType === "AMOUNT_INR" ? (l.actualQty !== null ? String(l.actualQty) : "") : String(l.actualQty ?? l.requestedQty),
        status: (WEIGH_LINE_STATUSES as readonly string[]).includes(l.lineStatus) ? l.lineStatus : "FULFILLED",
        rate: "",
        subId: l.rateCardItemId == null ? "" : "",
        note: "",
      };
    });
    setEdits(e);
  }, []);

  useEffect(() => {
    getParchi(token, id).then(load).catch((e: unknown) => {
      handle(e);
    });
    listRateCard(token, "true").then(setCatalog).catch(() => setCatalog([]));
  }, [token, id, load, handle]);

  const final = p !== null && (p.status === "FINALIZED" || p.status === "SETTLED" || p.status === "CANCELLED");

  async function save(finalize: boolean) {
    if (!p) return;
    setBusy(true);
    setError(null);
    const lines: ReconcileLineInput[] = p.lines.map((l: ParchiLine) => {
      const e = edits[l.id];
      const qty = e.qty.trim().replace(",", ".");
      return {
        lineId: l.id,
        lineStatus: e.status,
        actualQty: e.status === "OUT_OF_STOCK" || qty === "" ? null : qty,
        actualUnit: e.status === "OUT_OF_STOCK" || qty === "" ? null : (l.requestedType === "AMOUNT_INR" ? l.rateUnit : l.requestedUnit),
        overrideUnitRate: l.unitRateSnapshot === null && e.rate.trim() ? e.rate.trim() : null,
        substitutedItemId: e.status === "SUBSTITUTED" && e.subId ? Number(e.subId) : null,
        substitutionNote: e.status === "SUBSTITUTED" ? e.note.trim() : null,
      };
    });
    try {
      load(await reconcileParchi(token, p.id, { version: p.version, finalize, lines }));
    } catch (err) {
      handle(err);
      if (err instanceof ApiError && err.status === 409) getParchi(token, p.id).then(load).catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }

  if (!p) return <p className="text-sm text-muted-foreground">{error ?? t.commonLoading}</p>;

  return (
    <div className="space-y-4">
      <Button variant="ghost" size="sm" onClick={onBack}><ArrowLeft aria-hidden />{t.commonBack}</Button>
      <section className="receipt p-5 sm:p-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 className="text-lg font-extrabold tracking-[-0.03em]">{t.weighTitle} · {p.parchiRef}</h2>
            <p className="mt-1 text-sm text-muted-foreground">{p.customerName ?? "—"}</p>
          </div>
          <Badge variant={toneOf(p.status)}>{statusLabel(p.status, t)}</Badge>
        </div>
        <ul className="mt-4 space-y-3">
          {p.lines.map((l) => {
            const e = edits[l.id];
            return (
              <li key={l.id} className="rounded-2xl border border-receipt-edge bg-white/70 p-3 text-sm">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <p className="truncate font-semibold">{l.canonicalName ?? l.rawLineText ?? "—"}</p>
                    <p className="text-xs text-muted-foreground">
                      {t.weighRequested}: {l.requestedType === "AMOUNT_INR" ? formatRupees(l.requestedQty) : `${formatQty(l.requestedQty)} ${unitLabel(l.requestedUnit)}`}
                      {l.unitRateSnapshot !== null ? ` · ${formatRupees(l.unitRateSnapshot)}/${unitLabel(l.rateUnit ?? "")}` : ""}
                    </p>
                  </div>
                  <span className="shrink-0 font-bold tabular-nums">{formatRupees(l.actualLineTotal ?? l.estimatedLineTotal)}</span>
                </div>
                {!final && e && (
                  <div className="mt-2 flex flex-wrap items-center gap-2">
                    <Input aria-label={t.weighEnterWeight} className="h-11 w-24" inputMode="decimal" maxLength={10} value={e.qty}
                      placeholder={l.requestedType === "AMOUNT_INR" ? (l.rateUnit ? unitLabel(l.rateUnit) : "") : ""}
                      disabled={e.status === "OUT_OF_STOCK" || (l.requestedType === "AMOUNT_INR" && !l.rateUnit)}
                      onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, qty: ev.target.value } })} />
                    <span className="text-xs font-semibold">{unitLabel(l.requestedType === "AMOUNT_INR" ? (l.rateUnit ?? "") : l.requestedUnit)}</span>
                    <select aria-label={t.weighMarkAs} value={e.status} onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, status: ev.target.value } })}
                      className={`${selectClass} h-11 w-auto ${e.status === "FULFILLED" ? "bg-ok-bg text-ok-fg" : e.status === "PARTIAL" ? "bg-check-bg text-check-fg" : "bg-stop-bg text-stop-fg"}`}>
                      <option value="FULFILLED">{t.statusFulfilled}</option>
                      <option value="PARTIAL">{t.statusPartial}</option>
                      <option value="OUT_OF_STOCK">{t.statusOutOfStock}</option>
                      <option value="SUBSTITUTED">{t.statusSubstituted}</option>
                    </select>
                    {e.status === "SUBSTITUTED" && (
                      <>
                        <select aria-label={t.substituteItem} value={e.subId}
                          onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, subId: ev.target.value } })}
                          className={`${selectClass} h-11 w-auto`}>
                          <option value="">{t.substituteItem}</option>
                          {catalog.map((item) => <option key={item.id} value={item.id}>{item.canonicalName}</option>)}
                        </select>
                        <Input aria-label={t.substituteNote} className="h-11 w-40" maxLength={255} value={e.note}
                          placeholder={t.substituteNote}
                          onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, note: ev.target.value } })} />
                      </>
                    )}
                    {l.unitRateSnapshot === null && l.requestedType !== "AMOUNT_INR" && (
                      <Input aria-label={t.unmSetPrice} placeholder={`${t.unmSetPrice} ₹`} className="h-11 w-32" inputMode="decimal" maxLength={9}
                        value={e.rate} onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, rate: ev.target.value } })} />
                    )}
                  </div>
                )}
                {final && l.actualQty !== null && (
                  <p className="mt-1 text-xs">{t.weighActual}: {formatQty(l.actualQty)} {unitLabel(l.actualUnit ?? "")}</p>
                )}
              </li>
            );
          })}
        </ul>
        <div className="receipt-rule mt-4 space-y-1 pt-3 text-sm">
          <div className="flex justify-between"><span>{t.weighSubtotal}</span><span className="tabular-nums font-semibold">{formatRupees(p.actualSubtotal ?? p.estimatedSubtotal)}</span></div>
          {p.roundOff !== null && <div className="flex justify-between"><span>{t.weighRoundOff}</span><span className="tabular-nums">{formatRupees(p.roundOff)}</span></div>}
          {final && <div className="flex justify-between text-base font-extrabold"><span>{t.weighFinalTotal}</span><span className="tabular-nums">{formatRupees(p.finalPayable)}</span></div>}
        </div>
        {p.warnings.map((w, i) => <p key={i} className="mt-2 text-xs font-medium text-check-fg">{w}</p>)}
        {error && <p role="alert" className={`mt-3 ${alertClass}`}>{error}</p>}
        {!final ? (
          <div className="mt-4 flex flex-wrap gap-2">
            <Button variant="outline" disabled={busy} onClick={() => void save(false)}>{busy && <Loader2 className="animate-spin" aria-hidden />}{t.commonSave}</Button>
            <Button disabled={busy} onClick={() => void save(true)}>{t.weighFinalize}</Button>
          </div>
        ) : (
          <p className="mt-4 flex items-center gap-1 text-sm font-semibold text-ok-fg"><Check className="size-4" aria-hidden />{t.weighFinalized}</p>
        )}
        {p.upiId && <p className="mt-3 text-sm"><span className="text-muted-foreground">{t.shopUpi}: </span><span className="font-semibold">{p.upiId}</span></p>}
        <p className="mt-2 text-xs leading-relaxed text-muted-foreground">{t.payOutside}</p>
        <div className="no-print mt-4 flex flex-wrap gap-2 border-t border-receipt-edge pt-4">
          <Button type="button" variant="outline" onClick={() => window.print()}><Printer aria-hidden />{t.printParchi}</Button>
          <Button type="button" variant="destructive" disabled={busy} onClick={() => onAskDelete({ id: p.id, name: slipName(p.customerName, p.id) })}>
            <Trash2 aria-hidden />{t.parchiDelete}
          </Button>
        </div>
      </section>
    </div>
  );
}

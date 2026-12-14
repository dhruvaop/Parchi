import { useCallback, useEffect, useState } from "react";
import { ArrowLeft, Check, Copy, Loader2, MessageCircle, Wallet } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { QuickParse } from "@/components/QuickParse";
import { useUnitLabel } from "@/components/UnitText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { useI18n } from "@/i18n";
import {
  ApiError, addUdhaar, createShopParchi, getParchi, listParchis, parseShop, parsedToLine, reconcileParchi, safeWaMe,
  type ParchiDetail, type ParchiLine, type ParchiSummary, type ReconcileLineInput,
} from "@/lib/api";
import { errorText } from "@/lib/errors";
import { formatQty, formatRupees } from "@/lib/money";

const STATUSES = ["", "DRAFT", "ESTIMATED", "WEIGHING", "FINALIZED", "SETTLED"];
const LINE_STATUSES = ["FULFILLED", "PARTIAL", "OUT_OF_STOCK"] as const;

export function ParchisTab() {
  const { t } = useI18n();
  const { session, logout } = useAuth();
  const token = session?.token ?? "";
  const [items, setItems] = useState<ParchiSummary[] | null>(null);
  const [filter, setFilter] = useState("");
  const [openId, setOpenId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [walkInName, setWalkInName] = useState("");

  const handle = useCallback((e: unknown, opts?: { authFailure?: boolean }) => {
    // Expired / invalid session token on an authenticated call -> sign out cleanly (the login screen's 401 keeps its message).
    if (e instanceof ApiError && e.status === 401 && opts?.authFailure !== false) { logout(); return; }
    setError(errorText(e, t));
  }, [logout, t]);

  const reload = useCallback(async () => {
    try { setItems(await listParchis(token, filter || undefined)); } catch (e) { handle(e); }
  }, [token, filter, handle]);
  useEffect(() => { void reload(); }, [reload]);

  if (openId !== null) {
    return <ReconcileView id={openId} onBack={() => { setOpenId(null); void reload(); }} />;
  }

  return (
    <div className="space-y-4">
      <QuickParse
        parse={(text) => parseShop(token, text)}
        actionLabel={t.shortParse}
        onAdd={async (lines) => {
          setError(null);
          try {
            const d = await createShopParchi(token, { customerName: walkInName.trim() || t.udhaarCustomer, lines: lines.slice(0, 50).map(parsedToLine) });
            setOpenId(d.id);
          } catch (e) { handle(e); }
        }}
      />
      <Input aria-label={t.pubCustomerName} placeholder={t.pubCustomerName} value={walkInName} maxLength={80}
        onChange={(e) => setWalkInName(e.target.value)} />
      <Card>
        <CardHeader className="flex-row items-center justify-between gap-3">
          <CardTitle>{t.navParchis}</CardTitle>
          <select aria-label={t.weighMarkAs} value={filter} onChange={(e) => setFilter(e.target.value)}
            className="h-9 rounded-md border border-input bg-background px-2 text-sm">
            {STATUSES.map((s) => <option key={s} value={s}>{s || "—"}</option>)}
          </select>
        </CardHeader>
        <CardContent>
          {error && <p role="alert" className="mb-3 text-sm text-destructive">{error}</p>}
          {items === null ? (
            <p className="text-sm text-muted-foreground">{t.commonLoading}</p>
          ) : items.length === 0 ? (
            <p className="text-sm text-muted-foreground">{t.commonEmpty}</p>
          ) : (
            <ul className="divide-y rounded-md border">
              {items.map((p) => (
                <li key={p.id}>
                  <button type="button" onClick={() => setOpenId(p.id)} className="flex w-full items-center justify-between gap-3 p-3 text-left hover:bg-muted">
                    <div className="min-w-0">
                      <p className="truncate font-medium">#{p.id} · {p.customerName ?? "—"}</p>
                      <p className="text-xs text-muted-foreground">{fmtInt(p.lineCount)} · {new Date(p.createdAt).toLocaleString()}</p>
                    </div>
                    <div className="flex items-center gap-2">
                      <Badge variant="outline">{p.status}</Badge>
                      <span className="text-sm">{formatRupees(p.finalPayable ?? p.estimatedSubtotal)}</span>
                    </div>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

function fmtInt(n: number) {
  return `${n} ×`;
}

type Edit = { qty: string; status: string; rate: string };

function ReconcileView({ id, onBack }: { id: number; onBack: () => void }) {
  const { t } = useI18n();
  const unitLabel = useUnitLabel();
  const { session, logout } = useAuth();
  const token = session?.token ?? "";
  const [p, setP] = useState<ParchiDetail | null>(null);
  const [edits, setEdits] = useState<Record<number, Edit>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [udhaarDone, setUdhaarDone] = useState(false);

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
        status: (LINE_STATUSES as readonly string[]).includes(l.lineStatus) ? l.lineStatus : "FULFILLED",
        rate: "",
      };
    });
    setEdits(e);
  }, []);

  useEffect(() => {
    getParchi(token, id).then(load).catch((e: unknown) => {
      handle(e);
    });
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

  async function toUdhaar() {
    if (!p || p.finalPayable === null) return;
    setBusy(true);
    setError(null);
    try {
      await addUdhaar(token, { parchiOrderId: p.id, amount: p.finalPayable.toFixed(2), overrideLimit: true });
      setUdhaarDone(true);
    } catch (err) {
      handle(err);
    } finally {
      setBusy(false);
    }
  }

  if (!p) return <p className="text-sm text-muted-foreground">{error ?? t.commonLoading}</p>;
  const phone91 = p.customerPhone ? `91${p.customerPhone}` : null;
  const wa = safeWaMe(p.whatsappShareUrl, p.shareText, phone91);

  return (
    <div className="space-y-4">
      <Button variant="ghost" size="sm" onClick={onBack}><ArrowLeft aria-hidden />{t.commonBack}</Button>
      <Card>
        <CardHeader>
          <CardTitle>{t.weighTitle} · #{p.id}</CardTitle>
          <CardDescription>{p.customerName ?? "—"} · <Badge variant="outline">{p.status}</Badge></CardDescription>
        </CardHeader>
        <CardContent className="space-y-3">
          <ul className="divide-y rounded-md border">
            {p.lines.map((l) => {
              const e = edits[l.id];
              return (
                <li key={l.id} className="space-y-2 p-3 text-sm">
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <p className="truncate font-medium">{l.canonicalName ?? l.rawLineText ?? "—"}</p>
                      <p className="text-xs text-muted-foreground">
                        {t.weighRequested}: {l.requestedType === "AMOUNT_INR" ? formatRupees(l.requestedQty) : `${formatQty(l.requestedQty)} ${unitLabel(l.requestedUnit)}`}
                        {l.unitRateSnapshot !== null ? ` · ${formatRupees(l.unitRateSnapshot)}/${unitLabel(l.rateUnit ?? "")}` : ""}
                      </p>
                    </div>
                    <span className="shrink-0">{formatRupees(l.actualLineTotal ?? l.estimatedLineTotal)}</span>
                  </div>
                  {!final && e && (
                    <div className="flex flex-wrap items-center gap-2">
                      <Input aria-label={t.weighEnterWeight} className="w-24" inputMode="decimal" maxLength={10} value={e.qty}
                        placeholder={l.requestedType === "AMOUNT_INR" ? (l.rateUnit ? unitLabel(l.rateUnit) : "") : ""}
                        disabled={e.status === "OUT_OF_STOCK" || (l.requestedType === "AMOUNT_INR" && !l.rateUnit)}
                        onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, qty: ev.target.value } })} />
                      <span className="text-xs">{unitLabel(l.requestedType === "AMOUNT_INR" ? (l.rateUnit ?? "") : l.requestedUnit)}</span>
                      <select aria-label={t.weighMarkAs} value={e.status} onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, status: ev.target.value } })}
                        className="h-9 rounded-md border border-input bg-background px-2 text-sm">
                        <option value="FULFILLED">{t.statusFulfilled}</option>
                        <option value="PARTIAL">{t.statusPartial}</option>
                        <option value="OUT_OF_STOCK">{t.statusOutOfStock}</option>
                      </select>
                      {l.unitRateSnapshot === null && l.requestedType !== "AMOUNT_INR" && (
                        <Input aria-label={t.unmSetPrice} placeholder={`${t.unmSetPrice} ₹`} className="w-28" inputMode="decimal" maxLength={9}
                          value={e.rate} onChange={(ev) => setEdits({ ...edits, [l.id]: { ...e, rate: ev.target.value } })} />
                      )}
                    </div>
                  )}
                  {final && l.actualQty !== null && (
                    <p className="text-xs">{t.weighActual}: {formatQty(l.actualQty)} {unitLabel(l.actualUnit ?? "")}</p>
                  )}
                </li>
              );
            })}
          </ul>
          <div className="space-y-1 border-t pt-3 text-sm">
            <div className="flex justify-between"><span>{t.weighSubtotal}</span><span>{formatRupees(p.actualSubtotal ?? p.estimatedSubtotal)}</span></div>
            {p.roundOff !== null && <div className="flex justify-between"><span>{t.weighRoundOff}</span><span>{formatRupees(p.roundOff)}</span></div>}
            {final && <div className="flex justify-between text-base font-bold"><span>{t.weighFinalTotal}</span><span>{formatRupees(p.finalPayable)}</span></div>}
          </div>
          {p.warnings.map((w, i) => <p key={i} className="text-xs text-amber-700">{w}</p>)}
          {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
          {!final ? (
            <div className="flex flex-wrap gap-2">
              <Button variant="outline" disabled={busy} onClick={() => void save(false)}>{busy && <Loader2 className="animate-spin" aria-hidden />}{t.commonSave}</Button>
              <Button disabled={busy} onClick={() => void save(true)}>{t.weighFinalize}</Button>
            </div>
          ) : (
            <p className="flex items-center gap-1 text-sm text-primary"><Check className="size-4" aria-hidden />{t.weighFinalized}</p>
          )}
          <div className="flex flex-wrap gap-2 border-t pt-3">
            <Button asChild variant="outline">
              <a href={wa} target="_blank" rel="noopener noreferrer"><MessageCircle aria-hidden />{final ? t.shareFinal : t.shareEstimate}</a>
            </Button>
            <Button variant="outline" onClick={() => { void navigator.clipboard?.writeText(p.shareText).then(() => setCopied(true)).catch(() => undefined); }}>
              {copied ? <Check aria-hidden /> : <Copy aria-hidden />}{copied ? t.commonCopied : t.commonCopy}
            </Button>
            {final && p.paymentStatus !== "PAID" && (
              <Button variant="outline" disabled={busy || udhaarDone || p.udhaarRecorded} onClick={() => void toUdhaar()}>
                <Wallet aria-hidden />{udhaarDone || p.udhaarRecorded ? t.udhaarSaved : t.udhaarAdd}
              </Button>
            )}
          </div>
          <p className="text-xs text-muted-foreground">{t.shareLongNote}</p>
          <Field label={t.shareWhatsapp} name="sharePreview" readOnly value={p.shareText.split("\n")[0]} />
        </CardContent>
      </Card>
    </div>
  );
}

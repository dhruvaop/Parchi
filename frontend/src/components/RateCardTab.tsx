import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Loader2, Pencil, Plus, Trash2 } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { useUnitLabel } from "@/components/UnitText";
import { GroceryThumb, ImageCredit } from "@/components/GroceryThumb";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { useI18n } from "@/i18n";
import {
  ApiError, createRateItem, deleteRateItem, listRateCard, updateRateItem,
  type BaseUnit, type RateItem, type RateItemInput,
} from "@/lib/api";
import { alertClass, focusRing, selectClass } from "@/lib/controls";
import { errorText } from "@/lib/errors";
import { formatRupees } from "@/lib/money";

const UNITS: BaseUnit[] = ["KG", "G", "L", "ML", "PCS", "PKT"];

function toInput(i: RateItem, patch: Partial<RateItemInput> = {}): RateItemInput {
  return {
    canonicalName: i.canonicalName, aliases: i.aliases, baseUnit: i.baseUnit, ratePerBaseUnit: i.ratePerBaseUnit,
    isLoose: i.isLoose, inStock: i.inStock, active: i.active, ...patch,
  };
}

export function RateCardTab() {
  const { t } = useI18n();
  const unitLabel = useUnitLabel();
  const { session, logout } = useAuth();
  const token = session?.token ?? "";

  const [items, setItems] = useState<RateItem[] | null>(null);
  const [showHidden, setShowHidden] = useState(false);
  const [search, setSearch] = useState("");
  const [editing, setEditing] = useState<RateItem | "new" | null>(null);
  const [confirmId, setConfirmId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handle = useCallback((e: unknown) => {
    if (e instanceof ApiError && e.status === 401) { logout(); return; }
    setError(errorText(e, t));
  }, [logout, t]);

  const reload = useCallback(async () => {
    try {
      setItems(await listRateCard(token, showHidden ? "all" : "true"));
    } catch (e) { handle(e); }
  }, [token, showHidden, handle]);

  useEffect(() => { void reload(); }, [reload]);

  async function run(fn: () => Promise<unknown>) {
    setBusy(true); setError(null);
    try { await fn(); await reload(); } catch (e) { handle(e); } finally { setBusy(false); }
  }

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const get = (k: string) => String(f.get(k) ?? "").trim();
    const rate = Number(get("rate").replace(",", "."));
    const input: RateItemInput = {
      canonicalName: get("name"),
      aliases: get("aliases").split(",").map((a) => a.trim()).filter(Boolean),
      baseUnit: get("unit") as BaseUnit,
      ratePerBaseUnit: rate,
      isLoose: f.get("loose") === "on",
      inStock: f.get("inStock") === "on",
    };
    if (editing && editing !== "new") input.active = editing.active;
    await run(async () => {
      if (editing === "new") await createRateItem(token, input);
      else if (editing) await updateRateItem(token, editing.id, input);
      setEditing(null);
    });
  }

  const needle = search.trim().toLowerCase();
  const visible = (items ?? []).filter((i) =>
    !needle || i.canonicalName.toLowerCase().includes(needle) || i.aliases.some((a) => a.toLowerCase().includes(needle)));

  return (
    <div className="space-y-4">
      <section className="panel p-5 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-lg font-extrabold tracking-[-0.03em]">{t.rateTitle}</h2>
          <Button size="sm" onClick={() => { setEditing("new"); setError(null); }}>
            <Plus aria-hidden />{t.rateAddItem}
          </Button>
        </div>
        <div className="mt-4 flex flex-wrap items-center gap-3">
          <input
            type="search" value={search} onChange={(e) => setSearch(e.target.value)} placeholder={t.rateSearch}
            aria-label={t.rateSearch} maxLength={80}
            className={`h-12 min-w-40 flex-1 rounded-xl border border-input bg-white px-3 text-base placeholder:text-placeholder ${focusRing}`}
          />
          <label className="inline-flex min-h-11 items-center gap-2 text-sm font-medium">
            <input type="checkbox" checked={showHidden} onChange={(e) => setShowHidden(e.target.checked)} />
            {t.rateShowHidden}
          </label>
        </div>

        {error && <p role="alert" className={`mt-3 ${alertClass}`}>{error}</p>}

        <div className="mt-4">
          {items === null ? (
            <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="size-4 animate-spin" aria-hidden />{t.commonLoading}</p>
          ) : visible.length === 0 ? (
            <p className="text-sm text-muted-foreground">{t.rateEmpty}</p>
          ) : (
            <ul className="space-y-2">
              {visible.map((i) => (
                <li key={i.id} className={`rounded-2xl border bg-white p-4 ${i.active ? "" : "opacity-70"}`}>
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="flex min-w-0 gap-3">
                      <GroceryThumb name={i.canonicalName} aliases={i.aliases} />
                      <div className="min-w-0">
                      <p className={`truncate font-semibold ${i.active ? "" : "text-mute-fg line-through"}`}>{i.canonicalName}</p>
                      <p className="text-sm text-muted-foreground">
                        <span className="font-semibold tabular-nums text-foreground">{formatRupees(i.ratePerBaseUnit)}</span>
                        {" / "}{unitLabel(i.baseUnit)} · {i.isLoose ? t.rateLoose : t.ratePacked}
                      </p>
                      {i.aliases.length > 0 && <p className="truncate text-xs text-muted-foreground">{i.aliases.join(", ")}</p>}
                      </div>
                    </div>
                    <Badge variant={i.inStock ? "ok" : "stop"}>{i.inStock ? t.rateInStock : t.statusOutOfStock}</Badge>
                  </div>
                  <div className="mt-3 flex flex-wrap items-center gap-2">
                    <label className="inline-flex min-h-11 items-center gap-1.5 text-xs font-medium">
                      <input type="checkbox" checked={i.inStock} disabled={busy}
                        onChange={(e) => void run(() => updateRateItem(token, i.id, toInput(i, { inStock: e.target.checked })))} />
                      {t.rateInStock}
                    </label>
                    <label className="inline-flex min-h-11 items-center gap-1.5 text-xs font-medium">
                      <input type="checkbox" checked={i.active} disabled={busy}
                        onChange={(e) => void run(() => updateRateItem(token, i.id, toInput(i, { active: e.target.checked })))} />
                      {t.rateActive}
                    </label>
                    <Button variant="outline" size="sm" onClick={() => { setEditing(i); setError(null); }}>
                      <Pencil aria-hidden />{t.commonEdit}
                    </Button>
                    {i.active && (
                      confirmId === i.id ? (
                        <Button variant="outline" size="sm" className="border-stop-fg text-stop-fg" disabled={busy}
                          onClick={() => { setConfirmId(null); void run(() => deleteRateItem(token, i.id)); }}>
                          <Trash2 aria-hidden />{t.commonConfirm}
                        </Button>
                      ) : (
                        <Button variant="ghost" size="sm" onClick={() => setConfirmId(i.id)}>
                          <Trash2 aria-hidden />{t.commonDelete}
                        </Button>
                      )
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
          {visible.length > 0 && <div className="mt-3"><ImageCredit items={visible.map((i) => ({ name: i.canonicalName, aliases: i.aliases }))} /></div>}
        </div>
      </section>

      {editing && (
        <section className="panel p-5 sm:p-6">
          <h2 className="text-lg font-extrabold tracking-[-0.03em]">{editing === "new" ? t.rateAddItem : t.rateEditItem}</h2>
          <form key={editing === "new" ? "new" : editing.id} onSubmit={onSubmit} className="mt-4 space-y-4" noValidate>
            <Field label={t.rateItemName} name="name" required maxLength={80} defaultValue={editing === "new" ? "" : editing.canonicalName} />
            <Field label={t.rateAltNames} name="aliases" maxLength={600} defaultValue={editing === "new" ? "" : editing.aliases.join(", ")} />
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <Field label={t.ratePrice} name="rate" inputMode="decimal" required maxLength={9}
                defaultValue={editing === "new" ? "" : editing.ratePerBaseUnit.toFixed(2)} />
              <div className="space-y-1.5">
                <label htmlFor="f-unit" className="text-sm font-semibold">{t.rateUnit}</label>
                <select id="f-unit" name="unit" defaultValue={editing === "new" ? "KG" : editing.baseUnit}
                  className={`${selectClass} w-full`}>
                  {UNITS.map((u) => <option key={u} value={u}>{unitLabel(u)}</option>)}
                </select>
              </div>
            </div>
            <div className="flex flex-wrap gap-4 text-sm font-medium">
              <label className="inline-flex min-h-11 items-center gap-2">
                <input type="checkbox" name="loose" defaultChecked={editing === "new" ? true : editing.isLoose} />{t.rateLoose}
              </label>
              <label className="inline-flex min-h-11 items-center gap-2">
                <input type="checkbox" name="inStock" defaultChecked={editing === "new" ? true : editing.inStock} />{t.rateInStock}
              </label>
            </div>
            <div className="flex flex-wrap gap-2">
              <Button type="submit" disabled={busy}>
                {busy && <Loader2 className="animate-spin" aria-hidden />}{t.commonSave}
              </Button>
              <Button type="button" variant="outline" onClick={() => setEditing(null)}>{t.commonCancel}</Button>
            </div>
          </form>
        </section>
      )}
    </div>
  );
}

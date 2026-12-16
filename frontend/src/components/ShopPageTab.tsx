import { useEffect, useState } from "react";
import { DndContext, KeyboardSensor, PointerSensor, closestCenter, useSensor, useSensors, type DragEndEvent } from "@dnd-kit/core";
import { SortableContext, arrayMove, sortableKeyboardCoordinates, useSortable, verticalListSortingStrategy } from "@dnd-kit/sortable";
import { CSS } from "@dnd-kit/utilities";
import { GripVertical, Loader2 } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { GroceryThumb } from "@/components/GroceryThumb";
import { Button } from "@/components/ui/button";
import { useI18n } from "@/i18n";
import { getShopPage, listRateCard, saveShopPage, type RateItem, type ShopSection } from "@/lib/api";
import { alertClass } from "@/lib/controls";
import { errorText } from "@/lib/errors";

const KEYS = ["TODAYS_RATES", "POPULAR"] as const;

export function ShopPageTab() {
  const { t } = useI18n();
  const { session } = useAuth();
  const [items, setItems] = useState<RateItem[]>([]);
  const [sections, setSections] = useState<ShopSection[]>(KEYS.map((key) => ({ key, enabled: true, itemIds: [] })));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
    useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }),
  );

  useEffect(() => {
    if (!session) return;
    Promise.all([listRateCard(session.token, "true"), getShopPage(session.token)])
      .then(([card, page]) => {
        setItems(card.filter((i) => i.active));
        if (page.sections.length > 0) setSections(page.sections);
      })
      .catch((e) => setError(errorText(e, t)));
  }, [session, t]);

  function onDragEnd(key: string, event: DragEndEvent) {
    const { active, over } = event;
    if (!over || active.id === over.id) return;
    setSections((prev) => prev.map((s) => {
      if (s.key !== key) return s;
      const oldIndex = s.itemIds.indexOf(Number(active.id));
      const newIndex = s.itemIds.indexOf(Number(over.id));
      return { ...s, itemIds: arrayMove(s.itemIds, oldIndex, newIndex) };
    }));
  }

  function add(key: string, id: number) {
    setSections((prev) => prev.map((s) => s.key === key && !s.itemIds.includes(id) && s.itemIds.length < 24
      ? { ...s, itemIds: [...s.itemIds, id] } : s));
  }

  async function save() {
    if (!session) return;
    setBusy(true);
    setError(null);
    setSaved(false);
    try {
      setSections((await saveShopPage(session.token, { sections })).sections);
      setSaved(true);
    } catch (e) {
      setError(errorText(e, t));
    } finally {
      setBusy(false);
    }
  }

  const label = (key: string) => key === "POPULAR" ? t.sectionPopular : t.sectionTodaysRates;
  const byId = new Map(items.map((i) => [i.id, i]));

  return (
    <section className="panel space-y-5 p-5 sm:p-6">
      <div>
        <h2 className="text-lg font-extrabold tracking-[-0.03em]">{t.shopPage}</h2>
        <p className="mt-1 text-sm text-muted-foreground">{t.shopPageHelp}</p>
        <p className="mt-2 font-mono text-xs text-muted-foreground">{window.location.origin}/s/{session?.shop?.shopSlug}</p>
      </div>
      {sections.map((section) => (
        <div key={section.key} className="rounded-2xl border p-3">
          <label className="flex min-h-11 items-center gap-2 text-sm font-semibold">
            <input type="checkbox" checked={section.enabled} onChange={(e) => setSections((prev) => prev.map((s) => s.key === section.key ? { ...s, enabled: e.target.checked } : s))} />
            {label(section.key)}
          </label>
          <DndContext sensors={sensors} collisionDetection={closestCenter} onDragEnd={(event) => onDragEnd(section.key, event)}>
            <SortableContext items={section.itemIds} strategy={verticalListSortingStrategy}>
              <ul className="mt-2 space-y-2">
                {section.itemIds.map((id) => {
                  const item = byId.get(id);
                  return <SortableRow key={id} id={id} name={item?.canonicalName ?? `#${id}`} aliases={item?.aliases} onRemove={() => setSections((prev) => prev.map((s) => s.key === section.key ? { ...s, itemIds: s.itemIds.filter((x) => x !== id) } : s))} label={t.dragHandle} />;
                })}
              </ul>
            </SortableContext>
          </DndContext>
          <label className="mt-3 block text-xs font-semibold text-muted-foreground">
            {t.rateAddItem}
            <select className="mt-1 h-11 w-full rounded-xl border border-input bg-white px-3 text-sm" value="" onChange={(e) => { if (e.target.value) add(section.key, Number(e.target.value)); }}>
              <option value="">{t.shopPageEmpty}</option>
              {items.filter((i) => !section.itemIds.includes(i.id)).map((i) => <option key={i.id} value={i.id}>{i.canonicalName}</option>)}
            </select>
          </label>
        </div>
      ))}
      {error && <p role="alert" className={alertClass}>{error}</p>}
      <div className="flex items-center gap-3">
        <Button type="button" disabled={busy} onClick={() => void save()}>{busy && <Loader2 className="animate-spin" aria-hidden />}{t.shopPageSave}</Button>
        {saved && <span role="status" className="text-sm font-semibold text-ok-fg">{t.shopPageSaved}</span>}
      </div>
    </section>
  );
}

function SortableRow({ id, name, aliases, onRemove, label }: { id: number; name: string; aliases?: string[]; onRemove: () => void; label: string }) {
  const { attributes, listeners, setNodeRef, transform, transition } = useSortable({ id });
  return (
    <li ref={setNodeRef} style={{ transform: CSS.Transform.toString(transform), transition }} className="flex items-center gap-2 rounded-xl bg-paper-strip px-2 py-2">
      <button type="button" className="inline-flex size-11 items-center justify-center rounded-lg" aria-label={label} {...attributes} {...listeners}>
        <GripVertical aria-hidden />
      </button>
      <GroceryThumb name={name} aliases={aliases} />
      <span className="min-w-0 flex-1 truncate text-sm font-semibold">{name}</span>
      <button type="button" className="min-h-11 px-2 text-xs font-semibold text-stop-fg" onClick={onRemove}>×</button>
    </li>
  );
}

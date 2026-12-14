import { useI18n, type MessageKey } from "@/i18n";

const KEYS: Record<string, MessageKey> = { KG: "unitKg", G: "unitG", L: "unitL", ML: "unitMl", PCS: "unitPcs", PKT: "unitPkt" };

/** Translated unit label (kg, g, L, ml, pcs, pkt). */
export function useUnitLabel(): (unit: string) => string {
  const { t } = useI18n();
  return (unit) => (KEYS[unit] ? t[KEYS[unit]] : unit);
}

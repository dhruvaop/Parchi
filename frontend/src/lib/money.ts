import type { BaseUnit } from "@/lib/api";

/** Integer-only (BigInt) estimate math, mirroring the server: thousandths for quantity, paise for money, HALF_UP. */

export const UNITS_FOR_BASE: Record<BaseUnit, BaseUnit[]> = {
  KG: ["KG", "G"],
  G: ["G", "KG"],
  L: ["L", "ML"],
  ML: ["ML", "L"],
  PCS: ["PCS"],
  PKT: ["PKT"],
};

export function typeForUnit(unit: string): "WEIGHT" | "VOLUME" | "COUNT" {
  if (unit === "KG" || unit === "G") return "WEIGHT";
  if (unit === "L" || unit === "ML") return "VOLUME";
  return "COUNT";
}

/** "0.5" -> 500n (thousandths). null if empty/invalid/zero/over 3 decimals/over 10000. Accepts "," as decimal mark. */
export function toMilli(input: string): bigint | null {
  const s = input.trim().replace(",", ".");
  const m = /^(\d{0,5})(?:\.(\d{1,3}))?$/.exec(s);
  if (!m || (m[1] === "" && m[2] === undefined)) return null;
  const whole = BigInt(m[1] === "" ? "0" : m[1]);
  const frac = BigInt((m[2] ?? "").padEnd(3, "0") || "0");
  const v = whole * 1000n + frac;
  return v > 0n && v <= 10_000_000n ? v : null;
}

export function toPaise(rupees: number): bigint {
  return BigInt(Math.round(rupees * 100));
}

function divHalfUp(n: bigint, d: bigint): bigint {
  return (2n * n + d) / (2n * d);
}

/** Line total in paise, or null if the unit family doesn't match the item's base unit. */
export function lineTotalPaise(qtyMilli: bigint, unit: BaseUnit, baseUnit: BaseUnit, ratePaise: bigint): bigint | null {
  let num = 1n;
  let den = 1n;
  if (unit === baseUnit) {
    /* same unit */
  } else if ((unit === "KG" && baseUnit === "G") || (unit === "L" && baseUnit === "ML")) {
    num = 1000n;
  } else if ((unit === "G" && baseUnit === "KG") || (unit === "ML" && baseUnit === "L")) {
    den = 1000n;
  } else {
    return null;
  }
  return divHalfUp(qtyMilli * ratePaise * num, 1000n * den);
}

export function formatPaise(p: bigint): string {
  const neg = p < 0n;
  const abs = neg ? -p : p;
  const rupees = abs / 100n;
  const paise = (abs % 100n).toString().padStart(2, "0");
  return `${neg ? "-" : ""}₹${rupees.toString()}.${paise}`;
}

export function formatRupees(n: number | null | undefined): string {
  return n === null || n === undefined ? "—" : formatPaise(toPaise(n));
}

/** "0.500" style display of a server quantity without trailing zeros. */
export function formatQty(n: number): string {
  return String(Number(n.toFixed(3)));
}

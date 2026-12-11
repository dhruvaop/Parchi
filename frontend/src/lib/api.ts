const BASE = (import.meta.env.VITE_API_BASE_URL ?? "").replace(/\/+$/, "");

export type Health = { status: string; app: string; stage: number };

export async function fetchHealth(signal?: AbortSignal): Promise<Health> {
  const res = await fetch(`${BASE}/api/public/health`, { signal, headers: { Accept: "application/json" } });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const data: unknown = await res.json();
  if (
    typeof data === "object" && data !== null &&
    typeof (data as Health).status === "string" &&
    typeof (data as Health).app === "string" &&
    typeof (data as Health).stage === "number"
  ) {
    return data as Health;
  }
  throw new Error("Unexpected health payload");
}

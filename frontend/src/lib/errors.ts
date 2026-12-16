import { ApiError } from "@/lib/api";
import type { Messages } from "@/i18n";

/**
 * Server detail as PLAIN TEXT: control/bidi-override characters removed, whitespace collapsed, truncated to 200 chars.
 * Always rendered as a text node by React (never as HTML).
 */
function serverDetail(e: ApiError): string {
  const raw = typeof e.message === "string" ? e.message : "";
  if (/^HTTP \d+$/.test(raw)) return ""; // placeholder used when the response had no JSON message
  return raw
    .replace(/[\u0000-\u001F\u007F-\u009F\u200B-\u200F\u202A-\u202E\u2066-\u2069]/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 200);
}

/**
 * Maps an error to a message. For 400/422 the server's plain-text detail is appended; 409/404 prefer the server's own
 * plain-text reason (e.g. "Parchi was modified concurrently", "Already settled", "Parchi not found") because those
 * statuses mean different things on different endpoints.
 */
/** Auth forms stay in the selected language. Server English is not shown. */
export function authError(e: unknown, t: Messages): string {
  if (!(e instanceof ApiError)) return t.errGeneric;
  if (e.status === 401) return t.errInvalidCreds;
  if (e.status === 409) return t.errExists;
  if (e.status === 429) return t.errTooMany;
  if (e.status === 400 || e.status === 422) return t.errValidation;
  return t.errGeneric;
}

export function errorText(e: unknown, t: Messages): string {
  if (!(e instanceof ApiError)) return t.errGeneric;
  switch (e.status) {
    case 401: return t.errInvalidCreds;
    case 409:
    case 404:
    case 422: {
      const d = serverDetail(e);
      return d ? `${t.commonError}: ${d}` : t.errGeneric;
    }
    case 429: return t.errTooMany;
    case 400: return `${t.errValidation} (${e.message})`;
    default: return t.errGeneric;
  }
}

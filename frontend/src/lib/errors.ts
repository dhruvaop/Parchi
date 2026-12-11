import { ApiError } from "@/lib/api";
import type { Messages } from "@/i18n";

/** Maps an error to a translated message; for 400s the server's (plain-text) detail is appended. */
export function errorText(e: unknown, t: Messages): string {
  if (!(e instanceof ApiError)) return t.errGeneric;
  switch (e.status) {
    case 401: return t.errInvalidCreds;
    case 409: return t.errExists;
    case 404: return t.pubShopNotFound;
    case 429: return t.errTooMany;
    case 400: return `${t.errValidation} (${e.message})`;
    default: return t.errGeneric;
  }
}

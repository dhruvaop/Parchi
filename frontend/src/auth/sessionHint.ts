/** A reload may refresh only when login already stored the CSRF hint. Anonymous visits must not call refresh. */
export function shouldRefreshSession(hint: string | null): boolean {
  return hint != null && hint.trim().length > 0;
}

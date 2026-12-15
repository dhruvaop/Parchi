/** Shared control classes. Inputs inherit the system font stack so Indic typing stays intact. */
export const focusRing =
  "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background";

export const selectClass =
  `h-12 rounded-xl border border-input bg-white px-3 text-sm text-foreground shadow-xs ${focusRing}`;

export const alertClass =
  "rounded-xl border border-stop-fg/25 bg-stop-bg px-3 py-2 text-sm text-stop-fg";

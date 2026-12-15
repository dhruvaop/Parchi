import { useCallback, useEffect, useState } from "react";
import { CheckCircle2, Loader2, RefreshCw, XCircle } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { useI18n } from "@/i18n";
import { fetchHealth, type Health } from "@/lib/api";

type State = { kind: "loading" } | { kind: "up"; data: Health } | { kind: "down" };

export function HealthCheck() {
  const { t } = useI18n();
  const [state, setState] = useState<State>({ kind: "loading" });

  const check = useCallback((signal?: AbortSignal) => {
    setState({ kind: "loading" });
    fetchHealth(signal)
      .then((data) => setState(data.status === "UP" ? { kind: "up", data } : { kind: "down" }))
      .catch((e: unknown) => {
        if (!(e instanceof DOMException && e.name === "AbortError")) setState({ kind: "down" });
      });
  }, []);

  useEffect(() => {
    const ac = new AbortController();
    check(ac.signal);
    return () => ac.abort();
  }, [check]);

  return (
    <div className="panel flex flex-wrap items-center justify-between gap-3 px-5 py-4">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-sm font-semibold">{t.shellTitle}</span>
        <span className="sr-only">{t.backend}</span>
        {state.kind === "loading" && (
          <Badge variant="secondary"><Loader2 className="size-3 animate-spin" aria-hidden />{t.checking}</Badge>
        )}
        {state.kind === "up" && (
          <Badge variant="ok"><CheckCircle2 className="size-3" aria-hidden />{t.up}</Badge>
        )}
        {state.kind === "down" && (
          <Badge variant="stop"><XCircle className="size-3" aria-hidden />{t.down}</Badge>
        )}
        {state.kind === "up" && (
          <Badge variant="outline">{t.stage} {state.data.stage}</Badge>
        )}
      </div>
      <Button variant="outline" size="sm" onClick={() => check()} disabled={state.kind === "loading"}>
        <RefreshCw aria-hidden />
        {t.recheck}
      </Button>
    </div>
  );
}

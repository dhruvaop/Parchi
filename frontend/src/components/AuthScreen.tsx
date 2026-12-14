import { useState, type FormEvent } from "react";
import { Loader2 } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useI18n } from "@/i18n";
import { errorText } from "@/lib/errors";

type Mode = "login" | "register";

export function AuthScreen() {
  const { t } = useI18n();
  const { login, register } = useAuth();
  const [mode, setMode] = useState<Mode>("login");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const get = (k: string) => String(f.get(k) ?? "").trim();
    setBusy(true);
    setError(null);
    try {
      if (mode === "login") {
        await login(get("identifier"), String(f.get("password") ?? ""));
      } else {
        await register({
          ownerName: get("ownerName"),
          shopName: get("shopName"),
          phone: get("phone") || undefined,
          email: get("email") || undefined,
          password: String(f.get("password") ?? ""),
          shopSlug: get("shopSlug") || undefined,
          whatsappPhone: get("whatsappPhone") || undefined,
        });
      }
    } catch (err) {
      setError(errorText(err, t));
    } finally {
      setBusy(false);
    }
  }

  function switchMode(m: Mode) {
    setMode(m);
    setError(null);
  }

  return (
    <Card className="mx-auto w-full max-w-md">
      <CardHeader>
        <div className="grid grid-cols-2 gap-1 rounded-lg bg-muted p-1" role="tablist">
          {(["login", "register"] as const).map((m) => (
            <Button
              key={m}
              type="button"
              role="tab"
              aria-selected={mode === m}
              variant={mode === m ? "default" : "ghost"}
              size="sm"
              onClick={() => switchMode(m)}
            >
              {m === "login" ? t.signIn : t.register}
            </Button>
          ))}
        </div>
        <CardTitle className="pt-3">{mode === "login" ? t.signIn : t.register}</CardTitle>
      </CardHeader>
      <CardContent>
        {/* key resets the uncontrolled inputs when switching tabs */}
        <form key={mode} onSubmit={onSubmit} className="space-y-4" noValidate>
          {mode === "login" ? (
            <Field label={t.identifier} name="identifier" autoComplete="username" required maxLength={160} />
          ) : (
            <>
              <Field label={t.ownerName} name="ownerName" autoComplete="name" required maxLength={120} />
              <Field label={t.shopName} name="shopName" required maxLength={120} />
              <Field label={t.phone} name="phone" type="tel" inputMode="numeric" autoComplete="tel-national" maxLength={20} />
              <Field label={t.email} name="email" type="email" autoComplete="email" maxLength={160} />
            </>
          )}
          <Field
            label={t.password}
            name="password"
            type="password"
            autoComplete={mode === "login" ? "current-password" : "new-password"}
            required
            minLength={mode === "register" ? 8 : undefined}
            maxLength={72}
            hint={mode === "register" ? t.passwordHint : undefined}
          />
          {mode === "register" && (
            <>
              <Field label={t.shopSlug} name="shopSlug" optional maxLength={60} hint={t.shopSlugHint} autoCapitalize="none" />
              <Field label={t.whatsappPhone} name="whatsappPhone" type="tel" inputMode="numeric" optional maxLength={20} />
            </>
          )}
          {error && (
            <p role="alert" className="rounded-md border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive">
              {error}
            </p>
          )}
          <Button type="submit" className="w-full" disabled={busy}>
            {busy && <Loader2 className="animate-spin" aria-hidden />}
            {mode === "login" ? t.signIn : t.register}
          </Button>
        </form>
      </CardContent>
    </Card>
  );
}

import { useState, type FormEvent } from "react";
import { Loader2 } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { Field } from "@/components/Field";
import { Button } from "@/components/ui/button";
import { useI18n } from "@/i18n";
import { alertClass, focusRing } from "@/lib/controls";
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
    <div className="panel p-5 sm:p-6">
      <div className="grid grid-cols-2 gap-1 rounded-full bg-muted p-1" role="tablist">
        {(["login", "register"] as const).map((m) => (
          <Button
            key={m}
            type="button"
            role="tab"
            aria-selected={mode === m}
            variant={mode === m ? "default" : "ghost"}
            size="sm"
            className="h-10 rounded-full"
            onClick={() => switchMode(m)}
          >
            {m === "login" ? t.signIn : t.register}
          </Button>
        ))}
      </div>
      <h2 className="mt-5 text-xl font-extrabold tracking-[-0.03em]">{mode === "login" ? t.signIn : t.shopTitle}</h2>
      {mode === "login" && <p className="mt-1 text-sm text-muted-foreground">{t.loginSubtitle}</p>}
      {/* key resets the uncontrolled inputs when switching tabs */}
      <form key={mode} onSubmit={onSubmit} className="mt-5 space-y-4" noValidate>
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
        {error && <p role="alert" className={alertClass}>{error}</p>}
        <Button type="submit" className="w-full" disabled={busy}>
          {busy && <Loader2 className="animate-spin" aria-hidden />}
          {mode === "login" ? t.signIn : t.register}
        </Button>
        <p className="text-center text-sm text-muted-foreground">
          <button type="button" className={`inline-flex min-h-11 items-center justify-center px-3 font-semibold text-primary underline-offset-4 hover:underline ${focusRing}`} onClick={() => switchMode(mode === "login" ? "register" : "login")}>
            {mode === "login" ? t.loginNoAccount : t.registerHaveAccount}
          </button>
        </p>
      </form>
    </div>
  );
}

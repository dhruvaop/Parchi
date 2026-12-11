import { Receipt } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { CustomerParchi } from "@/components/CustomerParchi";
import { AuthScreen } from "@/components/AuthScreen";
import { ShopDashboard } from "@/components/ShopDashboard";
import { CreatorCard } from "@/components/CreatorCard";
import { HealthCheck } from "@/components/HealthCheck";
import { LanguageSwitcher } from "@/components/LanguageSwitcher";
import { useI18n } from "@/i18n";

/** Tiny client-side routing: /p/<shopSlug> is the zero-login customer page; everything else is the shopkeeper app. */
function customerSlug(): string | null {
  const m = /^\/p\/([a-z0-9][a-z0-9-]{0,58}[a-z0-9])\/?$/i.exec(window.location.pathname);
  return m ? m[1].toLowerCase() : null;
}

export default function App() {
  const slug = customerSlug();
  return slug ? <CustomerParchi slug={slug} /> : <ShopkeeperApp />;
}

function ShopkeeperApp() {
  const { t } = useI18n();
  const { session } = useAuth();
  return (
    <div className="flex min-h-svh flex-col">
      <header className="border-b bg-card">
        <div className="mx-auto flex max-w-3xl items-center justify-between gap-4 px-4 py-3">
          <div className="flex items-center gap-2">
            <Receipt className="size-6 text-primary" aria-hidden />
            <span className="text-lg font-bold tracking-tight">ParchiFlow</span>
          </div>
          <LanguageSwitcher />
        </div>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 space-y-6 px-4 py-10">
        {session ? (
          <ShopDashboard />
        ) : (
          <>
            <section>
              <h1 className="text-3xl font-bold tracking-tight">ParchiFlow</h1>
              <p className="mt-2 text-muted-foreground">{t.tagline}</p>
            </section>
            <AuthScreen />
            <HealthCheck />
          </>
        )}
      </main>

      <footer className="border-t bg-card">
        <div className="mx-auto max-w-3xl px-4 py-4">
          <CreatorCard />
        </div>
      </footer>
    </div>
  );
}

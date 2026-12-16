import { Component, lazy, Suspense, useState, type ReactNode } from "react";
import { useAuth } from "@/auth/AuthContext";
import { AuthScreen } from "@/components/AuthScreen";
import { CustomerHome } from "@/components/CustomerHome";
import { PublicShopPage } from "@/components/PublicShopPage";
import { SiteFooter, SiteHeader, Wordmark } from "@/components/chrome";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { useI18n } from "@/i18n";
import { formatRupees } from "@/lib/money";

const ShopDashboard = lazy(() => import("@/components/ShopDashboard").then((m) => ({ default: m.ShopDashboard })));
const CustomerParchi = lazy(() => import("@/components/CustomerParchi").then((m) => ({ default: m.CustomerParchi })));

/** Tiny client-side routing: /p/<shopSlug> is the zero-login customer page; everything else is the shopkeeper app. */
function customerSlug(): string | null {
  const m = /^\/p\/([a-z0-9][a-z0-9-]{0,58}[a-z0-9])\/?$/i.exec(window.location.pathname);
  return m ? m[1].toLowerCase() : null;
}

function arrangedSlug(): string | null {
  const m = /^\/s\/([a-z0-9][a-z0-9-]{0,58}[a-z0-9])\/?$/i.exec(window.location.pathname);
  return m ? m[1].toLowerCase() : null;
}

function Boot() {
  const { t } = useI18n();
  return <p className="px-4 py-20 text-center text-sm text-muted-foreground">{t.commonLoading}</p>;
}

function ChunkError() {
  const { t } = useI18n();
  return (
    <div className="mx-auto flex min-h-svh max-w-md flex-col items-center justify-center gap-4 px-4 text-center">
      <p role="alert">{t.chunkError}</p>
      <Button type="button" onClick={() => window.location.reload()}>{t.chunkReload}</Button>
    </div>
  );
}

class RouteBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError(): { failed: boolean } {
    return { failed: true };
  }
  render() {
    return this.state.failed ? <ChunkError /> : this.props.children;
  }
}

export default function App() {
  if (window.location.pathname.replace(/\/$/, "") === "/my") return <CustomerHome />;
  const arranged = arrangedSlug();
  if (arranged) return <PublicShopPage slug={arranged} />;
  const slug = customerSlug();
  return (
    <RouteBoundary>
      <Suspense fallback={<Boot />}>
        {slug ? <CustomerParchi slug={slug} /> : <ShopkeeperApp />}
      </Suspense>
    </RouteBoundary>
  );
}

function ShopkeeperApp() {
  const { ready, session } = useAuth();
  const { t } = useI18n();
  const shopkeeper = session?.user.role === "SHOPKEEPER" && session.shop ? session : null;
  return (
    <div className="flex min-h-svh flex-col">
      <SiteHeader />
      <main id="content" tabIndex={-1} className="flex-1">
        {!ready ? (
          <p className="px-4 py-20 text-center text-sm text-muted-foreground">{t.authRestoring}</p>
        ) : shopkeeper ? (
          <div className="mx-auto w-full max-w-6xl px-4 py-8 sm:px-6 sm:py-10">
            <ShopDashboard />
          </div>
        ) : (
          <Landing />
        )}
      </main>
      <SiteFooter />
    </div>
  );
}

function Landing() {
  const { t } = useI18n();
  const { session } = useAuth();
  const [mode, setMode] = useState<"login" | "register">("login");
  const steps = [
    { n: "01", title: t.stepRatesTitle, body: t.stepRatesBody },
    { n: "02", title: t.stepListTitle, body: t.stepListBody },
    { n: "03", title: t.stepCloseTitle, body: t.stepCloseBody },
  ];
  return (
    <>
      <section className="hero-wash">
        <div className="mx-auto grid max-w-6xl items-start gap-10 px-4 py-12 sm:px-6 lg:grid-cols-[minmax(0,1.15fr)_minmax(320px,420px)] lg:items-center lg:gap-16 lg:py-20">
          <div className="rise">
            <p className="kicker">{t.heroKicker}</p>
            <h1 className="mt-4">
              <span className="wordmark-latin">Parchi</span>
              <Wordmark />
              <span className="hero-promise mt-6 block max-w-xl text-[clamp(1.7rem,3.6vw,2.85rem)] font-extrabold leading-[1.12] tracking-[-0.035em]">
                {t.heroPromise}
              </span>
            </h1>
            <p className="mt-4 max-w-md text-lg leading-relaxed text-muted-foreground">{t.tagline}</p>
            <div className="mt-6 flex flex-wrap gap-3">
              <Button type="button" onClick={() => { setMode("login"); document.getElementById("shop-auth")?.scrollIntoView({ behavior: "smooth", block: "center" }); }}>{t.signIn}</Button>
              <Button type="button" variant="outline" onClick={() => { setMode("register"); document.getElementById("shop-auth")?.scrollIntoView({ behavior: "smooth", block: "center" }); }}>{t.createShop}</Button>
              {session?.user.role === "CUSTOMER" && <Button variant="ghost" asChild><a href="/my">{t.custMyParchis}</a></Button>}
            </div>
          </div>
          <div id="shop-auth" className="rise rise-2">
            <AuthScreen mode={mode} onMode={setMode} />
          </div>
        </div>
      </section>

      <section className="mx-auto max-w-6xl px-4 py-14 sm:px-6 sm:py-16">
        <h2 className="max-w-xl text-3xl font-extrabold tracking-[-0.035em] sm:text-4xl">{t.howTitle}</h2>
        <ol className="mt-8 grid gap-4 md:grid-cols-3">
          {steps.map((s) => (
            <li key={s.n} className="panel p-6">
              <span className="text-4xl font-extrabold tracking-[-0.04em] text-primary">{s.n}</span>
              <h3 className="mt-3 text-lg font-extrabold tracking-[-0.03em]">{s.title}</h3>
              <p className="mt-2 text-sm leading-relaxed text-muted-foreground">{s.body}</p>
            </li>
          ))}
        </ol>
      </section>

      <section className="mx-auto max-w-6xl px-4 pb-14 sm:px-6 sm:pb-16">
        <div className="ink-panel grid items-center gap-8 p-6 sm:p-10 lg:grid-cols-[1fr_minmax(280px,380px)]">
          <div>
            <p className="kicker text-[#d5daf5]">{t.receiptEyebrow}</p>
            <h2 className="mt-3 max-w-md text-3xl font-extrabold tracking-[-0.035em] text-white sm:text-4xl">{t.receiptTitle}</h2>
            <ul className="mt-6 flex flex-wrap gap-2">
              <li><Badge variant="ok">{t.statusFulfilled}</Badge></li>
              <li><Badge variant="check">{t.unmQuoteLater}</Badge></li>
              <li><Badge variant="stop">{t.statusOutOfStock}</Badge></li>
              <li><Badge variant="mute">{t.statusSetAside}</Badge></li>
            </ul>
          </div>
          <SampleReceipt />
        </div>
      </section>
    </>
  );
}

function SampleReceipt() {
  const { t } = useI18n();
  const rows: { name: string; qty: string; tone: "ok" | "check" | "stop" | "mute"; label: string; amount: string; strike?: boolean }[] = [
    { name: t.sampleAtta, qty: `2 ${t.unitKg}`, tone: "ok", label: t.statusFulfilled, amount: formatRupees(84) },
    { name: t.sampleDal, qty: `0.5 ${t.unitKg}`, tone: "check", label: t.unmQuoteLater, amount: "—" },
    { name: t.sampleOil, qty: `1 ${t.unitL}`, tone: "stop", label: t.statusOutOfStock, amount: "—", strike: true },
    { name: t.sampleNote, qty: t.sampleLoose, tone: "mute", label: t.statusSetAside, amount: "—" },
  ];
  return (
    <div className="receipt p-5 sm:p-6" aria-hidden="true">
      <p className="text-xs font-bold uppercase tracking-[0.16em] text-primary">{t.receiptTitle}</p>
      <ul className="mt-4 space-y-3">
        {rows.map((r) => (
          <li key={r.name} className="flex items-start justify-between gap-3 text-sm">
            <div className="min-w-0">
              <p className={`font-semibold ${r.strike ? "text-mute-fg line-through" : ""}`}>{r.name}</p>
              <p className="text-muted-foreground">{r.qty}</p>
            </div>
            <div className="flex shrink-0 flex-col items-end gap-1">
              <Badge variant={r.tone}>{r.label}</Badge>
              <span className="tabular-nums font-bold">{r.amount}</span>
            </div>
          </li>
        ))}
      </ul>
      <div className="receipt-rule mt-4 flex items-center justify-between pt-3">
        <span className="font-extrabold">{t.estTotal}</span>
        <span className="text-lg font-extrabold tabular-nums">{formatRupees(84)}</span>
      </div>
    </div>
  );
}

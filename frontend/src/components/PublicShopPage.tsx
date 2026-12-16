import { useEffect, useState } from "react";
import { SiteFooter, SiteHeader } from "@/components/chrome";
import { GroceryThumb, ImageCredit } from "@/components/GroceryThumb";
import { Button } from "@/components/ui/button";
import { useI18n } from "@/i18n";
import { getPublicShop, getPublicShopPage, type PublicItem, type PublicShop, type ShopSection } from "@/lib/api";
import { alertClass } from "@/lib/controls";
import { formatRupees } from "@/lib/money";

/** Uniform public shop. Customers start a parchi from the arranged grid. */
export function PublicShopPage({ slug }: { slug: string }) {
  const { t } = useI18n();
  const [shop, setShop] = useState<PublicShop | null>(null);
  const [sections, setSections] = useState<ShopSection[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.all([getPublicShop(slug), getPublicShopPage(slug)])
      .then(([s, page]) => { setShop(s); setSections(page); })
      .catch(() => setError(t.pubShopNotFound));
  }, [slug, t]);

  const byId = new Map((shop?.items ?? []).map((i) => [i.id, i]));
  const shown: PublicItem[] = sections
    .filter((s) => s.enabled)
    .flatMap((s) => s.itemIds.map((id) => byId.get(id)).filter((i): i is PublicItem => !!i));

  return (
    <div className="flex min-h-svh flex-col">
      <SiteHeader detail={shop?.shopName ?? slug} />
      <main id="content" tabIndex={-1} className="mx-auto w-full max-w-3xl flex-1 space-y-6 px-4 py-8 sm:px-6">
        {error && <p role="alert" className={alertClass}>{error}</p>}
        {shop && (
          <>
            <header>
              <p className="kicker">{t.shopPage}</p>
              <h1 className="mt-2 text-4xl font-extrabold tracking-[-0.04em]">{shop.shopName}</h1>
              {shop.upiId && <p className="mt-2 text-sm">{t.shopUpi}: <span className="font-semibold">{shop.upiId}</span></p>}
              <Button asChild className="mt-4"><a href={`/p/${slug}`}>{t.startParchi}</a></Button>
            </header>
            {sections.filter((s) => s.enabled).map((section) => (
              <section key={section.key}>
                <h2 className="text-xl font-extrabold tracking-[-0.03em]">{section.key === "POPULAR" ? t.sectionPopular : t.sectionTodaysRates}</h2>
                <ul className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-3">
                  {section.itemIds.map((id) => {
                    const item = byId.get(id);
                    if (!item) return null;
                    return (
                      <li key={id} className="panel p-3">
                        <GroceryThumb name={item.canonicalName} aliases={item.aliases} />
                        <p className="mt-2 truncate text-sm font-semibold">{item.canonicalName}</p>
                        <p className="text-xs text-muted-foreground">{formatRupees(item.ratePerBaseUnit)}</p>
                      </li>
                    );
                  })}
                </ul>
              </section>
            ))}
            <ImageCredit items={shown.map((i) => ({ name: i.canonicalName, aliases: i.aliases }))} />
          </>
        )}
      </main>
      <SiteFooter />
    </div>
  );
}

import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { apiGet } from '../api/client'
import { ApiError } from '../api/errorHandling'
import type { ProductDetail } from '../api/types'
import { ErrorMessage } from '../components/ErrorMessage'
import {
  formatDate,
  formatGrams,
  formatKcal,
  formatPackage,
  formatPrice,
  formatPricePerUnit,
  per100,
} from '../format'
import { MAX_ITEMS, MAX_QUANTITY } from '../limits'
import { canAddToList, changeList, useShoppingList } from '../list/store'

// Dieselbe Seite für den Klick aus der Suche, aus der Liste und für einen direkten Link.
export function ProductPage() {
  // Aus Adresse /product/42 wird id = 42. Nur Ziffern ohne führende Null und nur so groß,
  // dass JavaScript die Zahl exakt kennt. Sonst würde z. B. 1e3 zu 1000 oder eine riesige ID gerundet.
  const param = useParams().id ?? ''
  const id = Number(param)
  const valid = /^[1-9]\d*$/.test(param) && Number.isSafeInteger(id)

  const product = useQuery({
    queryKey: ['product', id],
    queryFn: () => apiGet('/api/v1/products/{id}', { path: { id } }),
    enabled: valid,
  })

  // Eine kaputte Produktadresse sieht genauso aus wie ein Produkt, das es nicht gibt.
  if (!valid || (product.error instanceof ApiError && product.error.status === 404)) {
    return <ProductNotFound />
  }
  if (product.error) {
    return <ErrorMessage error={product.error} />
  }
  if (!product.data) {
    return <p className="text-ink-muted">Lädt …</p>
  }
  return <Detail product={product.data} />
}

function Detail({ product }: { product: ProductDetail }) {
  const subtitle = [product.brand, product.category].filter(Boolean).join(' · ')
  return (
    <>
      <div className="flex flex-col gap-6 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <h1 className="text-2xl font-semibold">{product.name}</h1>
          {subtitle && <p className="mt-1 text-ink-muted">{subtitle}</p>}
          <p className="mt-4 text-2xl font-semibold tabular-nums">
            {product.priceCents === null ? 'Kein aktueller Preis' : formatPrice(product.priceCents)}
          </p>
          <p className="text-ink-muted tabular-nums">
            {formatPackage(product.packageGrams, product.unit)}
            {product.pricePerKgCents !== null &&
              ` · ${formatPricePerUnit(product.pricePerKgCents, product.unit)}`}
          </p>
        </div>
        <AddToList product={product} />
      </div>

      <div className="mt-8 grid gap-8 md:grid-cols-2 md:items-start">
        <Nutrients product={product} />
        <PriceHistory product={product} />
      </div>

      <Sources product={product} />
    </>
  )
}

// Oben neben dem Preis, damit man dafür nicht scrollen muss (web/DESIGN.md).
function AddToList({ product }: { product: ProductDetail }) {
  const listState = useShoppingList()
  const priceCents = product.priceCents
  const onList =
    listState.list.items.find((item) => item.productKey === product.productKey)?.quantity ?? 0
  // Ohne aktuellen Preis lässt sich nichts hinzufügen, die Liste speichert den Preis mit.
  const canAdd = priceCents !== null && canAddToList(listState, product.productKey)
  // Warum der Button grau ist. Ohne Preis steht der Grund schon beim Preis.
  const showReason = priceCents !== null && !canAdd

  function add() {
    if (priceCents !== null) {
      const { productKey, name } = product
      changeList({
        type: 'add',
        product: { productKey, name, priceCents },
        now: new Date().toISOString(),
      })
    }
  }

  return (
    <div className="flex flex-col items-start gap-2 sm:items-end">
      <button
        type="button"
        onClick={add}
        disabled={!canAdd}
        className="rounded-md bg-accent px-4 py-2 text-white hover:bg-accent/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40"
      >
        Zur Liste hinzufügen
      </button>
      {onList > 0 && (
        <Link to="/list" className="text-sm text-accent underline tabular-nums">
          {onList} auf der Liste
        </Link>
      )}
      {showReason && (
        <p className="max-w-xs text-sm text-ink-muted sm:text-right">
          {listState.rejected ? (
            <>
              Die gespeicherte Einkaufsliste konnte nicht geladen werden, mehr dazu auf der{' '}
              <Link to="/list" className="text-accent underline">
                Einkaufsliste
              </Link>
              .
            </>
          ) : onList > 0 ? (
            `Höchstens ${MAX_QUANTITY} Packungen.`
          ) : (
            `Die Liste ist voll (${MAX_ITEMS} Produkte).`
          )}
        </p>
      )}
    </div>
  )
}

function Nutrients({ product }: { product: ProductDetail }) {
  const { kcal100g, fat100g, carbs100g, protein100g } = product
  // Ohne einen einzigen Wert ein Satz statt einer Tabelle voller Striche, wie auf Karte und Liste.
  if ([kcal100g, fat100g, carbs100g, protein100g].every((value) => value === null)) {
    return (
      <section aria-labelledby="nutrients" className="text-sm">
        <h2 id="nutrients" className="mb-2 font-semibold">
          Nährwerte {per100(product.unit)}
        </h2>
        <p className="text-ink-muted">Keine Nährwerte.</p>
      </section>
    )
  }
  const rows: [string, string][] = [
    ['Energie', formatKcal(product.kcal100g)],
    ['Fett', formatGrams(product.fat100g)],
    ['Kohlenhydrate', formatGrams(product.carbs100g)],
    ['Eiweiß', formatGrams(product.protein100g)],
  ]
  return (
    <table className="w-full text-sm">
      <caption className="mb-2 text-left font-semibold">Nährwerte {per100(product.unit)}</caption>
      <tbody>
        {rows.map(([label, value]) => (
          <tr key={label} className="border-b border-line">
            <th scope="row" className="py-2 text-left font-normal">
              {label}
            </th>
            <td className="py-2 text-right tabular-nums">{value}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

// Als Tabelle, ein Diagramm ist bewusst nicht vorgesehen (Spezifikation 2.3).
function PriceHistory({ product }: { product: ProductDetail }) {
  return (
    <section aria-labelledby="price-history" className="text-sm">
      <h2 id="price-history" className="mb-2 font-semibold">
        Preisverlauf
      </h2>
      {product.priceHistory.length === 0 ? (
        <p className="text-ink-muted">Bisher keine Preisänderung.</p>
      ) : (
        <table className="w-full">
          <thead>
            <tr className="border-b border-line-strong text-left text-ink-muted">
              <th scope="col" className="py-2 font-normal">
                Datum
              </th>
              <th scope="col" className="py-2 text-right font-normal">
                Preis
              </th>
            </tr>
          </thead>
          <tbody>
            {product.priceHistory.map((entry) => (
              <tr key={entry.scrapedAt} className="border-b border-line">
                <td className="py-2 tabular-nums">
                  {formatDate(entry.scrapedAt)}
                  {entry.isCurrent && (
                    <>
                      {' '}
                      <span className="ml-1 text-accent">aktuell</span>
                    </>
                  )}
                </td>
                <td className="py-2 text-right tabular-nums">{formatPrice(entry.priceCents)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}

// EAN, Abteilung und Quellen, jeweils nur, wenn es sie gibt. Eine EAN liefert nur Open Food Facts.
function Sources({ product }: { product: ProductDetail }) {
  const facts: [string, string][] = []
  if (product.offCode) facts.push(['EAN', product.offCode])
  if (product.aldiDepartment) facts.push(['Abteilung bei Aldi', product.aldiDepartment])

  const hasLinks = Boolean(product.aldiUrl || product.offUrl)
  if (facts.length === 0 && !hasLinks) {
    return null
  }
  return (
    <div className="mt-8 border-t border-line pt-4 text-sm">
      {facts.length > 0 && (
        <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-1">
          {facts.map(([label, value]) => (
            <div key={label} className="contents">
              <dt className="text-ink-muted">{label}</dt>
              <dd className="tabular-nums">{value}</dd>
            </div>
          ))}
        </dl>
      )}
      {hasLinks && (
        <p className="mt-3 flex gap-6">
          {product.aldiUrl && <ExternalLink href={product.aldiUrl}>Bei Aldi ansehen</ExternalLink>}
          {product.offUrl && (
            <ExternalLink href={product.offUrl}>Bei Open Food Facts ansehen</ExternalLink>
          )}
        </p>
      )}
    </div>
  )
}

function ExternalLink({ href, children }: { href: string; children: string }) {
  return (
    <a href={href} target="_blank" rel="noreferrer" className="text-accent underline">
      {children}
    </a>
  )
}

function ProductNotFound() {
  return (
    <>
      <h1 className="text-2xl font-semibold">Produkt nicht gefunden</h1>
      <p className="mt-2 text-ink-muted">
        Dieses Produkt gibt es im Katalog nicht, vielleicht ist der Link veraltet.
      </p>
      <Link
        to="/"
        className="mt-6 inline-block rounded-md bg-accent px-4 py-2 text-white hover:bg-accent/90"
      >
        Zur Suche
      </Link>
    </>
  )
}

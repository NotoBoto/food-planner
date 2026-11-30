import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { apiPost } from '../api/client'
import type { Summary, SummaryLine, SummaryRequest } from '../api/types'
import { ErrorMessage } from '../components/ErrorMessage'
import { GoalsPanel } from '../components/GoalsPanel'
import { ListToolbar } from '../components/ListToolbar'
import { formatGrams, formatKcal, formatPrice, formatPriceChange, per100 } from '../format'
import { useDebouncedValue } from '../hooks/useDebouncedValue'
import { MAX_QUANTITY, MIN_QUANTITY } from '../limits'
import type { ListItem, ShoppingList } from '../list/storage'
import { changeList, discardStoredList, useShoppingList } from '../list/store'

/** Wartezeit nach der letzten Änderung, bevor neu gerechnet wird (Spezifikation 7.4) */
export const SUMMARY_DEBOUNCE_MS = 200

export function ListPage() {
  const { list, rejected, revision } = useShoppingList()

  // Erst rechnen, wenn 200 ms nichts geändert wurde. So schickt schnelles Klicken auf „+“ nur eine Anfrage.
  const settled = useDebouncedValue(list, SUMMARY_DEBOUNCE_MS)
  const request = toRequest(settled)
  const summary = useQuery({
    queryKey: ['shopping-list-summary', request],
    queryFn: () => apiPost('/api/v1/shopping-list/summary', request),
    enabled: settled.items.length > 0,
  })

  // Während neu gerechnet wird und auch wenn das schiefgeht, bleibt die letzte gelungene Rechnung
  // stehen (Spezifikation 7.4). keepPreviousData allein reicht dafür nicht, es gilt nur fürs Laden.
  const [lastSummary, setLastSummary] = useState<Summary>()
  if (summary.data && summary.data !== lastSummary) {
    setLastSummary(summary.data)
  }
  const shown = summary.data ?? lastSummary

  // Die Zeile kennt nur den productKey. Die ID für den Link zur Detailseite kommt aus /products/batch.
  const keys = list.items.map((item) => item.productKey).sort()
  const products = useQuery({
    queryKey: ['products-batch', keys],
    queryFn: () => apiPost('/api/v1/products/batch', { keys }),
    enabled: keys.length > 0,
    placeholderData: keepPreviousData,
  })
  const idByKey = new Map(products.data?.map((product) => [product.productKey, product.id]))

  if (rejected) {
    return <RejectedList reason={rejected} />
  }

  const linesByKey = new Map(shown?.lines.map((line) => [line.productKey, line]))
  const missing = new Set(shown?.missingProductKeys)
  const inCatalog = list.items.filter((item) => !missing.has(item.productKey))
  const gone = list.items.filter((item) => missing.has(item.productKey))

  function clear() {
    if (window.confirm('Die ganze Liste leeren?')) {
      changeList({ type: 'clear' })
    }
  }

  return (
    <>
      <h1 className="text-2xl font-semibold">Einkaufsliste</h1>

      <div className="mt-6">
        <ListToolbar list={list} />
      </div>

      {/* Über der Liste, damit Entfernen und Leeren auch bei einem Fehler bedienbar bleiben */}
      {summary.error && (
        <div className="mt-6 print:hidden">
          <ErrorMessage error={summary.error} />
        </div>
      )}

      {/* Gedruckt wird dieselbe Ansicht, nur ohne Bedienelemente und Ziele (Spezifikation 7.3). */}
      <div className="mt-6 grid gap-8 md:grid-cols-[1fr_16rem] md:items-start print:block">
        <div>
          {list.items.length === 0 ? (
            <p className="text-ink-muted">
              Die Liste ist leer.{' '}
              <Link to="/" className="text-accent underline">
                Produkte suchen
              </Link>
            </p>
          ) : (
            <section
              aria-label="Kassenbon"
              className="rounded-md border border-line bg-panel p-4 font-mono text-sm print:border-0 print:p-0"
            >
              <ul>
                {inCatalog.map((item) => (
                  <Row
                    key={item.productKey}
                    item={item}
                    line={linesByKey.get(item.productKey)}
                    productId={idByKey.get(item.productKey)}
                  />
                ))}
              </ul>
              <Totals summary={shown} />
              <button
                type="button"
                onClick={clear}
                className="mt-4 text-danger underline print:hidden"
              >
                Liste leeren
              </button>
            </section>
          )}

          {gone.length > 0 && <GoneItems items={gone} />}
        </div>

        <div className="print:hidden">
          {/* Neu aufbauen, wenn die Liste von außen kommt, damit die Felder die neuen Ziele zeigen */}
          <GoalsPanel
            key={revision}
            goals={list.goals}
            progress={shown?.goalProgress}
            onChange={(goals) => changeList({ type: 'setGoals', goals })}
          />
        </div>
      </div>
    </>
  )
}

type RowProps = {
  item: ListItem
  line: SummaryLine | undefined
  productId: number | undefined
}

// Eine Zeile des Bons. Menge und Name kommen aus der Liste, alle Zahlen vom Server.
function Row({ item, line, productId }: RowProps) {
  const change = line ? formatPriceChange(line.priceChangeCents) : ''
  return (
    // break-inside-avoid: Eine Zeile wird beim Drucken nie auf zwei Seiten verteilt.
    <li className="break-inside-avoid border-b border-dashed border-line-strong py-3 first:pt-0 last:border-b-0">
      <div className="flex justify-between gap-4">
        <span>
          {/* Im Druck fehlt der Mengenschalter, dann steht die Menge vor dem Namen. */}
          <span className="hidden print:inline">{item.quantity} × </span>
          {productId === undefined ? (
            <span className="font-medium">{item.name}</span>
          ) : (
            <Link to={`/product/${productId}`} className="font-medium hover:underline">
              {item.name}
            </Link>
          )}
        </span>
        <span className="tabular-nums">{line ? formatPrice(line.lineTotalCents) : '…'}</span>
      </div>

      {line && (
        <p className="mt-1 text-ink-muted">
          je {formatPrice(line.unitPriceCents)} ·{' '}
          {line.kcal100g === null && line.protein100g === null
            ? 'Keine Nährwerte'
            : `${per100(line.unit)}: ${formatKcal(line.kcal100g)}, Eiweiß ${formatGrams(line.protein100g)}`}
        </p>
      )}
      {change && <p className="mt-1">Seit dem Hinzufügen {change}</p>}

      <div className="mt-2 flex items-center gap-4 print:hidden">
        <QuantityStepper item={item} />
        <button
          type="button"
          onClick={() => changeList({ type: 'remove', productKey: item.productKey })}
          aria-label={`${item.name} entfernen`}
          className="text-ink-muted underline hover:text-ink"
        >
          Entfernen
        </button>
      </div>
    </li>
  )
}

// Menge in ganzen Packungen, 1 … 1000. Weg kommt eine Zeile nur über „Entfernen“.
function QuantityStepper({ item }: { item: ListItem }) {
  function setQuantity(quantity: number) {
    changeList({ type: 'setQuantity', productKey: item.productKey, quantity })
  }
  return (
    <div className="flex items-center gap-2">
      <button
        type="button"
        onClick={() => setQuantity(item.quantity - 1)}
        disabled={item.quantity <= MIN_QUANTITY}
        aria-label={`${item.name}: eine Packung weniger`}
        className={stepperClass}
      >
        −
      </button>
      <output className="w-10 text-center tabular-nums" aria-label={`Menge ${item.name}`}>
        {item.quantity}
      </output>
      <button
        type="button"
        onClick={() => setQuantity(item.quantity + 1)}
        disabled={item.quantity >= MAX_QUANTITY}
        aria-label={`${item.name}: eine Packung mehr`}
        className={stepperClass}
      >
        +
      </button>
    </div>
  )
}

function Totals({ summary }: { summary: Summary | undefined }) {
  if (!summary) {
    return <p className="mt-4 text-ink-muted">Wird berechnet …</p>
  }
  const { totals } = summary
  const change = formatPriceChange(totals.priceDifferenceCents)
  return (
    <div className="mt-4 border-t-2 border-dashed border-line-strong pt-3">
      <p className="flex justify-between text-base font-semibold">
        <span>Summe</span>
        <span className="tabular-nums">{formatPrice(totals.priceCents)}</span>
      </p>
      {change && <p className="mt-1">Seit dem Hinzufügen insgesamt {change}</p>}
      <p className="mt-2 text-ink-muted">
        Eiweiß {formatGrams(totals.protein)} · Fett {formatGrams(totals.fat)} · Kohlenhydrate{' '}
        {formatGrams(totals.carbs)} · {formatKcal(totals.kcal)}
      </p>
    </div>
  )
}

// Produkte, die den Katalog verlassen haben: mit gespeichertem Namen und eigenem „Entfernen“.
function GoneItems({ items }: { items: ListItem[] }) {
  return (
    <section aria-labelledby="gone-heading" className="mt-6 text-sm">
      <h2 id="gone-heading" className="font-semibold">
        Nicht mehr im Katalog
      </h2>
      <ul className="mt-2">
        {items.map((item) => (
          <li key={item.productKey} className="flex justify-between gap-4 py-1 text-ink-muted">
            <span>{item.name}</span>
            <button
              type="button"
              onClick={() => changeList({ type: 'remove', productKey: item.productKey })}
              aria-label={`${item.name} entfernen`}
              className="underline hover:text-ink print:hidden"
            >
              Entfernen
            </button>
          </li>
        ))}
      </ul>
    </section>
  )
}

// Die gespeicherte Liste passt nicht zum erwarteten Format. Sie bleibt unverändert, bis man sie verwirft.
function RejectedList({ reason }: { reason: 'version' | 'invalid' }) {
  return (
    <>
      <h1 className="text-2xl font-semibold">Einkaufsliste</h1>
      <div role="alert" className="mt-6 border-l-4 border-danger bg-danger-soft px-4 py-3 text-sm">
        <p className="font-medium text-danger">
          {reason === 'version'
            ? 'Die gespeicherte Liste stammt aus einer anderen Version der App.'
            : 'Die gespeicherte Liste ist beschädigt.'}
        </p>
        <p className="mt-1 text-ink-muted">
          Sie wurde nicht geladen und bleibt so gespeichert, bis du sie verwirfst.
        </p>
        <button
          type="button"
          onClick={() => {
            if (window.confirm('Die gespeicherte Liste verwerfen und neu anfangen?')) {
              discardStoredList()
            }
          }}
          className="mt-2 text-danger underline"
        >
          Verwerfen und neu anfangen
        </button>
      </div>
    </>
  )
}

/** Was der Server zum Rechnen braucht: die Liste ohne die gespeicherten Namen */
function toRequest(list: ShoppingList): SummaryRequest {
  return {
    items: list.items.map(({ productKey, quantity, priceAtAddCents, addedAt }) => ({
      productKey,
      quantity,
      priceAtAddCents,
      addedAt,
    })),
    goals: list.goals,
  }
}

const stepperClass =
  'h-8 w-8 rounded-md border border-line-strong leading-none hover:bg-accent-soft focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40'

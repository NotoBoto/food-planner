import { http, HttpResponse } from 'msw'
import type {
  CatalogInfo,
  PagedProductSummaries,
  ProductDetail,
  ProductSummary,
  Summary,
  SummaryLine,
  SummaryRequest,
} from '../api/types'

// Standardantworten der nachgebauten API. Einzelne Tests überschreiben sie mit server.use(...).

export function product(overrides: Partial<ProductSummary> = {}): ProductSummary {
  return {
    id: 1,
    productKey: 'aldi:1001',
    name: 'Haferflocken zart',
    brand: 'Golden Bridge',
    category: 'Frühstück',
    packageGrams: 500,
    unit: 'G',
    priceCents: 89,
    pricePerKgCents: 178,
    protein100g: 13.5,
    fat100g: 7,
    carbs100g: 58.7,
    kcal100g: 372,
    ...overrides,
  }
}

export function page(
  items: ProductSummary[],
  overrides: Partial<PagedProductSummaries> = {},
): PagedProductSummaries {
  return {
    items,
    page: 1,
    pageSize: 20,
    totalCount: items.length,
    totalPages: items.length === 0 ? 0 : 1,
    ...overrides,
  }
}

/** Eine Zeile der Summary-Antwort, wie der Server sie für Haferflocken liefern würde */
export function line(overrides: Partial<SummaryLine> = {}): SummaryLine {
  const quantity = overrides.quantity ?? 1
  const unitPriceCents = overrides.unitPriceCents ?? 89
  return {
    productKey: 'aldi:1001',
    name: 'Haferflocken zart',
    unit: 'G',
    quantity,
    unitPriceCents,
    lineTotalCents: unitPriceCents * quantity,
    priceAtAddCents: 89,
    priceChangeCents: unitPriceCents - (overrides.priceAtAddCents ?? 89),
    addedAt: '2026-11-20T10:00:00Z',
    protein100g: 13.5,
    fat100g: 7,
    carbs100g: 58.7,
    kcal100g: 372,
    protein: 67.5 * quantity,
    fat: 35 * quantity,
    carbs: 293.5 * quantity,
    kcal: 1860 * quantity,
    ...overrides,
  }
}

/** Eine einfache Summary: jede Zeile zum Preis beim Hinzufügen, keine Ziele erreicht */
export function summaryFor(request: SummaryRequest): Summary {
  const lines = (request.items ?? []).flatMap((item) =>
    item === null
      ? []
      : [
          line({
            productKey: item.productKey ?? '',
            name: `Produkt ${item.productKey}`,
            quantity: item.quantity ?? 1,
            unitPriceCents: item.priceAtAddCents ?? 0,
            priceAtAddCents: item.priceAtAddCents ?? 0,
          }),
        ],
  )
  const sum = (pick: (l: SummaryLine) => number | null) =>
    lines.reduce((total, l) => total + (pick(l) ?? 0), 0)
  return {
    lines,
    missingProductKeys: [],
    totals: {
      priceCents: sum((l) => l.lineTotalCents),
      priceDifferenceCents: 0,
      protein: sum((l) => l.protein),
      fat: sum((l) => l.fat),
      carbs: sum((l) => l.carbs),
      kcal: sum((l) => l.kcal),
    },
    goalProgress:
      request.goals === null
        ? null
        : { proteinPct: null, fatPct: null, carbsPct: null, kcalPct: null, budgetPct: null },
  }
}

/** Produktdetail zu einem Schlüssel, die ID ist die Zahl hinter „aldi:“ */
export function productDetail(productKey: string): ProductDetail {
  return {
    ...product({ productKey, id: Number(productKey.split(':')[1]) || 1 }),
    aldiDepartment: null,
    aldiUrl: null,
    offCode: null,
    offUrl: null,
    priceHistory: [],
  }
}

export const catalogInfo: CatalogInfo = { productCount: 312, lastScrapedAt: '2026-11-17T10:00:00Z' }

export const defaultHandlers = [
  http.get('*/api/v1/catalog/info', () => HttpResponse.json(catalogInfo)),
  http.get('*/api/v1/categories', () => HttpResponse.json(['Frühstück', 'Milchprodukte'])),
  http.get('*/api/v1/products/search', () => HttpResponse.json(page([product()]))),
  // Steht nach der Suche, sonst würde „search“ als ID gelesen.
  http.get('*/api/v1/products/:id', ({ params }) =>
    HttpResponse.json({ ...productDetail(`aldi:${params.id}`), id: Number(params.id) }),
  ),
  http.post('*/api/v1/shopping-list/summary', async ({ request }) =>
    HttpResponse.json(summaryFor((await request.json()) as SummaryRequest)),
  ),
  http.post('*/api/v1/products/batch', async ({ request }) => {
    const { keys } = (await request.json()) as { keys: string[] }
    return HttpResponse.json(keys.map(productDetail))
  }),
]

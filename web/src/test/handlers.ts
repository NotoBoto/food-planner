import { http, HttpResponse } from 'msw'
import type {
  BulkChooseResult,
  CategoryCount,
  PagedReviewBlocks,
  ReviewBlock,
  ReviewCandidate,
  ReviewPair,
  UnmatchedRow,
} from '../api/adminTypes'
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

/** Ein Kandidat aus Open Food Facts zur Zeile aus reviewBlock() */
export function candidate(overrides: Partial<ReviewCandidate> = {}): ReviewCandidate {
  return {
    id: 88,
    offCode: '4061458003485',
    name: 'Milsani Vollmilch',
    brand: 'Milsani',
    packageGrams: 1000,
    packageGramsFromScrapedName: false,
    confidence: 0.95,
    offUrl: 'https://world.openfoodfacts.org/product/4061458003485',
    protein100g: 3.4,
    fat100g: 3.5,
    carbs100g: 4.8,
    kcal100g: 64,
    imageUrl: 'https://images.openfoodfacts.org/milch.jpg',
    ...overrides,
  }
}

export function reviewBlock(overrides: Partial<ReviewBlock> = {}): ReviewBlock {
  return {
    scrapedItemId: 12,
    rawName: 'MILSANI Vollmilch 3,5 % 1 l',
    priceCents: 109,
    sourceUrl: 'https://www.aldi-sued.de/de/p.1001.html',
    imageUrl: 'https://www.aldi-sued.de/milch.jpg',
    unit: 'G',
    candidates: [candidate()],
    ...overrides,
  }
}

export function unmatchedRow(overrides: Partial<UnmatchedRow> = {}): UnmatchedRow {
  return {
    scrapedItemId: 70,
    rawName: 'Pils 0,5 l',
    priceCents: 59,
    sourceUrl: 'https://www.aldi-sued.de/de/p.7000.html',
    ...overrides,
  }
}

/** Ein Fehler, wie ihn das Backend als ProblemDetail schickt */
export function problem(status: number, body: { title: string; detail?: string; reason?: string }) {
  return HttpResponse.json(
    { status, ...body },
    { status, headers: { 'Content-Type': 'application/problem+json' } },
  )
}

export const ADMIN_KEY = 'test-schluessel'

type AdminData = {
  /** Der Schlüssel, der auf dem Server eingerichtet ist, null = keiner */
  key?: string | null
  blocks?: ReviewBlock[]
  categories?: CategoryCount[]
  unmatched?: UnmatchedRow[]
  pageSize?: number
}

/**
 * Nachgebaute Admin-Endpunkte (Spezifikation 5.3). Entschiedene Zeilen verschwinden wie beim echten Server,
 * und jede Anfrage braucht den Schlüssel: keiner eingerichtet → 503, falscher oder fehlender → 401.
 */
export function adminHandlers({
  key = ADMIN_KEY,
  blocks = [reviewBlock()],
  categories = [{ category: 'Milchprodukte', count: 1 }],
  unmatched = [unmatchedRow()],
  pageSize = 20,
}: AdminData = {}) {
  let openBlocks = blocks
  let openRows = unmatched
  const decide = (id: number) => {
    openBlocks = openBlocks.filter((block) => block.scrapedItemId !== id)
  }
  const noContent = () => new HttpResponse(null, { status: 204 })

  // Seitenform aus der API, hier für beide Listen
  type Paged<T> = Omit<PagedReviewBlocks, 'items'> & { items: T[] }
  function paged<T>(all: T[], request: Request): Paged<T> {
    const page = Number(new URL(request.url).searchParams.get('page'))
    return {
      items: all.slice((page - 1) * pageSize, page * pageSize),
      page,
      pageSize,
      totalCount: all.length,
      totalPages: Math.ceil(all.length / pageSize),
    }
  }

  return [
    // Ohne Rückgabe geht die Anfrage an den nächsten passenden Handler weiter.
    http.all('*/api/v1/admin/*', ({ request }) => {
      if (key === null) {
        return problem(503, { title: 'Admin-Zugang nicht eingerichtet' })
      }
      if (request.headers.get('X-Admin-Key') !== key) {
        return problem(401, { title: 'Nicht angemeldet' })
      }
    }),
    http.get('*/api/v1/admin/review', ({ request }) =>
      HttpResponse.json(paged(openBlocks, request)),
    ),
    http.get('*/api/v1/admin/review/categories', () => HttpResponse.json(categories)),
    http.post('*/api/v1/admin/review/bulk-choose', async ({ request }) => {
      const { pairs } = (await request.json()) as { pairs: ReviewPair[] }
      pairs.forEach((pair) => decide(pair.scrapedItemId))
      return HttpResponse.json<BulkChooseResult>({
        approvedCount: pairs.length,
        refusedCount: 0,
        outcomes: pairs.map((pair) => ({ ...pair, result: 'APPROVED' })),
      })
    }),
    http.post('*/api/v1/admin/review/:itemId/choose', ({ params }) => {
      decide(Number(params.itemId))
      return noContent()
    }),
    http.post('*/api/v1/admin/review/:itemId/none', ({ params }) => {
      decide(Number(params.itemId))
      return noContent()
    }),
    http.get('*/api/v1/admin/unmatched', ({ request }) =>
      HttpResponse.json(paged(openRows, request)),
    ),
    http.post('*/api/v1/admin/unmatched/:itemId/link', ({ params }) => {
      openRows = openRows.filter((row) => row.scrapedItemId !== Number(params.itemId))
      return noContent()
    }),
  ]
}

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

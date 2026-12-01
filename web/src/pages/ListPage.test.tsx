import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { Summary, SummaryRequest } from '../api/types'
import { reloadList } from '../list/store'
import { STORAGE_KEY, writeList, type Goals, type ListItem } from '../list/storage'
import { line, summaryFor } from '../test/handlers'
import { renderRoute } from '../test/render'
import { server } from '../test/server'

const milk: ListItem = {
  productKey: 'aldi:1001',
  quantity: 1,
  name: 'Vollmilch 3,5 %',
  priceAtAddCents: 109,
  addedAt: '2026-11-20T10:00:00Z',
}
const quark: ListItem = { ...milk, productKey: 'aldi:1002', name: 'Magerquark' }

function seed(items: ListItem[], goals: Goals | null = null) {
  writeList({ version: 1, items, goals })
  reloadList()
}

// Merkt sich jede Summary-Anfrage. answer() kann die Antwort abwandeln.
let requests: SummaryRequest[] = []
function answerSummary(answer: (request: SummaryRequest) => Response | Summary = summaryFor) {
  server.use(
    http.post('*/api/v1/shopping-list/summary', async ({ request }) => {
      const body = (await request.json()) as SummaryRequest
      requests.push(body)
      const result = answer(body)
      return result instanceof Response ? result : HttpResponse.json(result)
    }),
  )
}

const stored = () => JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null')
const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

beforeEach(() => {
  requests = []
  answerSummary()
})

describe('ListPage', () => {
  it('zeigt eine leere Liste mit Link zur Suche und fragt nichts an', async () => {
    renderRoute('/list')
    expect(await screen.findByText('Die Liste ist leer.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Produkte suchen' })).toHaveAttribute('href', '/')
    await wait(300)
    expect(requests).toHaveLength(0)
  })

  it('zeigt Zeilen, Preisänderungen und Summen aus der API', async () => {
    seed([milk])
    answerSummary(() => ({
      ...summaryFor({ items: [milk], goals: null }),
      lines: [
        line({ productKey: 'aldi:1001', quantity: 1, unitPriceCents: 129, priceAtAddCents: 109 }),
      ],
      totals: {
        priceCents: 129,
        priceDifferenceCents: 20,
        protein: 3.4,
        fat: 3.5,
        carbs: 4.8,
        kcal: 64,
      },
    }))
    renderRoute('/list')

    const bon = await screen.findByRole('region', { name: 'Kassenbon' })
    expect(await within(bon).findByText('Seit dem Hinzufügen 0,20 € teurer')).toBeInTheDocument()
    expect(within(bon).getByText('Seit dem Hinzufügen insgesamt 0,20 € teurer')).toBeInTheDocument()
    expect(within(bon).getAllByText('1,29 €')).toHaveLength(2)
    expect(
      within(bon).getByText(/Eiweiß 3,4 g · Fett 3,5 g · Kohlenhydrate 4,8 g · 64 kcal/),
    ).toBeInTheDocument()
    // Die Summen kommen 1:1 vom Server, das Frontend rechnet nichts nach.
    expect(requests[0]).toEqual({
      items: [
        { productKey: 'aldi:1001', quantity: 1, priceAtAddCents: 109, addedAt: milk.addedAt },
      ],
      goals: null,
    })
  })

  it('schickt nach schnellem Klicken nur eine neue Anfrage, 200 ms nach dem letzten Klick', async () => {
    seed([milk])
    renderRoute('/list')
    await screen.findByText('Summe')
    expect(requests).toHaveLength(1)

    const more = screen.getByRole('button', { name: 'Vollmilch 3,5 %: eine Packung mehr' })
    await userEvent.click(more)
    await userEvent.click(more)
    await userEvent.click(more)
    expect(screen.getByRole('status', { name: 'Menge Vollmilch 3,5 %' })).toHaveTextContent('4')
    expect(requests).toHaveLength(1)

    await waitFor(() => expect(requests).toHaveLength(2))
    await wait(300)
    expect(requests).toHaveLength(2)
    expect(requests[1].items?.[0]?.quantity).toBe(4)
    expect(stored().items[0]).toMatchObject({ quantity: 4, priceAtAddCents: 109 })
  })

  it('graut „−“ bei Menge 1 aus', async () => {
    seed([milk])
    renderRoute('/list')
    expect(
      await screen.findByRole('button', { name: 'Vollmilch 3,5 %: eine Packung weniger' }),
    ).toBeDisabled()
  })

  it('verlinkt jede Zeile mit der ID aus /products/batch', async () => {
    seed([milk])
    renderRoute('/list')
    expect(await screen.findByRole('link', { name: 'Vollmilch 3,5 %' })).toHaveAttribute(
      'href',
      '/product/1001',
    )
  })

  it('zeigt Fortschrittsbalken nur für gesetzte Ziele, das Budget über 100 % rot', async () => {
    const goals = { protein: 120, fat: null, carbs: null, kcal: null, budgetCents: 100 }
    seed([milk], goals)
    answerSummary((request) => ({
      ...summaryFor(request),
      goalProgress: { proteinPct: 85, fatPct: null, carbsPct: null, kcalPct: null, budgetPct: 109 },
    }))
    renderRoute('/list')

    const protein = await screen.findByRole('progressbar', { name: 'Fortschritt Eiweiß (g)' })
    expect(protein).toHaveAttribute('aria-valuetext', '85 %')
    const budget = screen.getByRole('progressbar', { name: 'Fortschritt Budget (€)' })
    expect(budget).toHaveAttribute('aria-valuenow', '100')
    expect(screen.getByText('109 %')).toHaveClass('text-danger')
    expect(screen.getAllByRole('progressbar')).toHaveLength(2)
  })

  it('zeigt ohne Ziele keine Balken', async () => {
    seed([milk])
    renderRoute('/list')
    await screen.findByText('Summe')
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
  })

  it('speichert Ziele einzeln, leer heißt kein Ziel, 0 wird nicht übernommen', async () => {
    renderRoute('/list')
    const protein = await screen.findByLabelText('Eiweiß (g)')

    await userEvent.type(protein, '120')
    await userEvent.type(screen.getByLabelText('Budget (€)'), '40,5')
    expect(stored().goals).toEqual({
      protein: 120,
      fat: null,
      carbs: null,
      kcal: null,
      budgetCents: 4050,
    })

    await userEvent.type(screen.getByLabelText('Fett (g)'), '0')
    expect(screen.getByLabelText('Fett (g)')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText(/Bitte eine ganze Zahl zwischen 1 und/)).toBeInTheDocument()
    expect(stored().goals.fat).toBeNull()

    await userEvent.clear(protein)
    await userEvent.clear(screen.getByLabelText('Budget (€)'))
    expect(stored().goals).toBeNull()
  })

  it('zieht die Zielfelder nach, wenn ein anderer Tab die Ziele ändert', async () => {
    const goals = { protein: 120, fat: null, carbs: null, kcal: null, budgetCents: null }
    seed([milk], goals)
    renderRoute('/list')
    expect(await screen.findByLabelText('Eiweiß (g)')).toHaveValue('120')

    // Der andere Tab schreibt in den localStorage, dieser Tab bekommt ein storage-Ereignis.
    writeList({ version: 1, items: [milk], goals: { ...goals, protein: 80 } })
    act(() => {
      window.dispatchEvent(new StorageEvent('storage', { key: STORAGE_KEY }))
    })

    expect(await screen.findByDisplayValue('80')).toBe(screen.getByLabelText('Eiweiß (g)'))
  })

  it('zeigt Produkte, die den Katalog verlassen haben, mit Namen und eigenem Entfernen', async () => {
    seed([milk, quark])
    answerSummary((request) => {
      const summary = summaryFor({ ...request, items: [request.items![0]] })
      return { ...summary, missingProductKeys: ['aldi:1002'] }
    })
    renderRoute('/list')

    const gone = await screen.findByRole('region', { name: 'Nicht mehr im Katalog' })
    expect(within(gone).getByText('Magerquark')).toBeInTheDocument()
    await userEvent.click(within(gone).getByRole('button', { name: 'Magerquark entfernen' }))
    expect(stored().items.map((item: ListItem) => item.productKey)).toEqual(['aldi:1001'])
  })

  it('zeigt einen Fehler über der Liste, behält die alten Zahlen und lässt Entfernen zu', async () => {
    seed([milk, quark])
    answerSummary((request) =>
      requests.length === 1
        ? summaryFor(request)
        : HttpResponse.json(
            { title: 'Ungültige Anfrage', status: 400, detail: 'Die Liste ist zu lang.' },
            { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
          ),
    )
    renderRoute('/list')
    await screen.findByText('Summe')

    await userEvent.click(screen.getByRole('button', { name: 'Magerquark: eine Packung mehr' }))
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Ungültige Anfrage')
    expect(alert).toHaveTextContent('Die Liste ist zu lang.')
    expect(screen.getByText('Summe')).toBeInTheDocument()
    // Der Fehler steht vor dem Bon, nicht an seiner Stelle.
    const bon = screen.getByRole('region', { name: 'Kassenbon' })
    expect(alert.compareDocumentPosition(bon) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()

    await userEvent.click(screen.getByRole('button', { name: 'Magerquark entfernen' }))
    expect(stored().items).toHaveLength(1)
  })

  it('leert die Liste erst nach Rückfrage', async () => {
    seed([milk])
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    renderRoute('/list')

    const clear = await screen.findByRole('button', { name: 'Liste leeren' })
    await userEvent.click(clear)
    expect(stored().items).toHaveLength(1)
    await userEvent.click(clear)
    expect(stored().items).toHaveLength(0)
    expect(screen.getByText('Die Liste ist leer.')).toBeInTheDocument()
    confirm.mockRestore()
  })

  it('lädt eine Liste mit fremder Version nicht, sagt Bescheid und überschreibt sie nicht', async () => {
    const foreign = JSON.stringify({ version: 2, items: [] })
    localStorage.setItem(STORAGE_KEY, foreign)
    reloadList()
    renderRoute('/list')

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Die gespeicherte Liste stammt aus einer anderen Version der App.',
    )
    expect(localStorage.getItem(STORAGE_KEY)).toBe(foreign)

    vi.spyOn(window, 'confirm').mockReturnValueOnce(true)
    await userEvent.click(screen.getByRole('button', { name: 'Verwerfen und neu anfangen' }))
    expect(await screen.findByText('Die Liste ist leer.')).toBeInTheDocument()
    expect(stored()).toEqual({ version: 1, items: [], goals: null })
  })
})

describe('Hinzufügen aus der Suche', () => {
  it('legt das Produkt auf die Liste und zeigt die Anzahl in der Kopfzeile', async () => {
    renderRoute('/')
    await screen.findByText('Haferflocken zart')

    const plus = screen.getByRole('button', { name: 'Haferflocken zart zur Liste hinzufügen' })
    await userEvent.click(plus)
    await userEvent.click(plus)

    expect(screen.getByRole('link', { name: 'Einkaufsliste (1)' })).toBeInTheDocument()
    expect(screen.getByText('2 auf der Liste')).toBeInTheDocument()
    expect(stored().items).toEqual([
      expect.objectContaining({ productKey: 'aldi:1001', quantity: 2, priceAtAddCents: 89 }),
    ])
  })
})

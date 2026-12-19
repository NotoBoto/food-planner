import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { ADMIN_KEY_STORAGE, reloadAdminKey } from '../api/adminKey'
import type { BulkChooseResult, ReviewBlock } from '../api/adminTypes'
import {
  ADMIN_KEY,
  adminHandlers,
  candidate,
  problem,
  reviewBlock,
  unmatchedRow,
} from '../test/handlers'
import { renderRoute } from '../test/render'
import { server } from '../test/server'

// Merkt sich jede Admin-Anfrage, z. B. als „POST review/12/choose“ mit Parametern, Body und Schlüssel.
type Recorded = { call: string; params: Record<string, string>; body: unknown; key: string | null }
let requests: Recorded[] = []

function mockAdmin(data: Parameters<typeof adminHandlers>[0] = {}) {
  server.use(
    http.all('*/api/v1/admin/*', async ({ request }) => {
      const url = new URL(request.url)
      const params: Record<string, string> = {}
      url.searchParams.forEach((value, name) => (params[name] = value))
      const text = await request.clone().text()
      requests.push({
        call: `${request.method} ${url.pathname.replace('/api/v1/admin/', '')}`,
        params,
        body: text === '' ? undefined : JSON.parse(text),
        key: request.headers.get('X-Admin-Key'),
      })
    }),
    ...adminHandlers(data),
  )
}

const callsTo = (call: string) => requests.filter((request) => request.call === call)
const lastReview = () => callsTo('GET review').at(-1)!.params

function signIn() {
  sessionStorage.setItem(ADMIN_KEY_STORAGE, ADMIN_KEY)
  reloadAdminKey()
}

async function enterKey(key: string) {
  await userEvent.type(screen.getByLabelText('Admin-Schlüssel'), key)
  await userEvent.click(screen.getByRole('button', { name: 'Anmelden' }))
}

const milk = reviewBlock()
const oats = reviewBlock({
  scrapedItemId: 13,
  rawName: 'Haferflocken 500 g',
  candidates: [
    candidate({ id: 90, name: 'Haferflocken zart', confidence: 0.91 }),
    candidate({ id: 91, name: 'Haferflocken kernig', confidence: 0.93 }),
  ],
})
const pils = reviewBlock({
  scrapedItemId: 14,
  rawName: 'Pils',
  candidates: [candidate({ id: 95, name: 'Pilsener', confidence: 0.9 })],
})

const findBlock = (block: ReviewBlock) => screen.findByRole('article', { name: block.rawName })
const queryBlock = (block: ReviewBlock) => screen.queryByRole('article', { name: block.rawName })
const button = (name: string) => screen.getByRole('button', { name })

beforeEach(() => {
  requests = []
})

describe('Admin-Schlüssel', () => {
  it('fragt ohne Schlüssel nichts an und zeigt keine Tabs', async () => {
    mockAdmin()
    renderRoute('/admin')
    expect(await screen.findByLabelText('Admin-Schlüssel')).toBeInTheDocument()
    expect(screen.queryByRole('tab')).not.toBeInTheDocument()
    expect(requests).toHaveLength(0)
  })

  it('liegt nur im sessionStorage und geht bei jeder Anfrage mit', async () => {
    mockAdmin()
    renderRoute('/admin')
    await enterKey(ADMIN_KEY)
    await findBlock(milk)
    await userEvent.click(button('Milsani Vollmilch übernehmen'))
    await screen.findByText('Es gibt nichts zu prüfen.')

    expect(sessionStorage.getItem(ADMIN_KEY_STORAGE)).toBe(ADMIN_KEY)
    expect(JSON.stringify({ ...localStorage })).not.toContain(ADMIN_KEY)
    expect(new Set(requests.map((request) => request.key))).toEqual(new Set([ADMIN_KEY]))
  })

  it.each(['falsch', 'mit-€-zeichen'])(
    'sagt beim Schlüssel „%s“, dass er nicht stimmt, und nimmt danach den richtigen',
    async (wrong) => {
      mockAdmin()
      renderRoute('/admin')
      await enterKey(wrong)

      expect(await screen.findByText('Der Schlüssel stimmt nicht.')).toBeInTheDocument()
      expect(screen.queryByRole('tab')).not.toBeInTheDocument()
      expect(sessionStorage.getItem(ADMIN_KEY_STORAGE)).toBeNull()

      await enterKey(ADMIN_KEY)
      expect(await findBlock(milk)).toBeInTheDocument()
      expect(screen.queryByText('Der Schlüssel stimmt nicht.')).not.toBeInTheDocument()
    },
  )

  it('meldet bei 503 den fehlenden Zugang, das Feld bleibt bedienbar', async () => {
    mockAdmin({ key: null })
    renderRoute('/admin')
    await enterKey(ADMIN_KEY)

    expect(
      await screen.findByText(
        'Der Admin-Zugang ist auf dem Server nicht eingerichtet (ADMIN_KEY fehlt).',
      ),
    ).toBeInTheDocument()
    expect(screen.queryByRole('tab')).not.toBeInTheDocument()

    // Die API wurde mit ADMIN_KEY neu gestartet.
    mockAdmin()
    await enterKey(ADMIN_KEY)
    expect(await findBlock(milk)).toBeInTheDocument()
  })

  it('blendet die Tabs auch aus, wenn erst eine Entscheidung abgelehnt wird', async () => {
    signIn()
    mockAdmin()
    renderRoute('/admin')
    await findBlock(milk)

    mockAdmin({ key: 'inzwischen-anders' })
    await userEvent.click(button('Keiner passt'))
    expect(await screen.findByText('Der Schlüssel stimmt nicht.')).toBeInTheDocument()
    expect(screen.queryByRole('tab')).not.toBeInTheDocument()
  })
})

describe('Zu prüfen', () => {
  beforeEach(signIn)

  it('zeigt Zeile und Kandidaten mit allen Angaben', async () => {
    mockAdmin({
      blocks: [
        reviewBlock({
          candidates: [
            candidate({ confidence: 0.904, packageGramsFromScrapedName: true }),
            candidate({ id: 89, name: 'H-Milch', brand: null, packageGrams: null, fat100g: null }),
          ],
        }),
      ],
    })
    renderRoute('/admin')

    const block = await findBlock(milk)
    expect(within(block).getByRole('link', { name: milk.rawName })).toHaveAttribute(
      'href',
      milk.sourceUrl,
    )
    expect(within(block).getByText('1,09 €')).toBeInTheDocument()

    const [best, second] = within(block).getAllByRole('listitem')
    expect(within(best).getByRole('link', { name: 'Milsani Vollmilch' })).toHaveAttribute(
      'href',
      'https://world.openfoodfacts.org/product/4061458003485',
    )
    expect(within(best).getByText('90,4 %')).toBeInTheDocument()
    expect(within(best).getByText('Milsani · 1 kg (aus dem Aldi-Namen)')).toBeInTheDocument()
    expect(
      within(best).getByText(
        'pro 100 g: 64 kcal · Fett 3,5 g · Kohlenhydrate 4,8 g · Eiweiß 3,4 g',
      ),
    ).toBeInTheDocument()
    expect(within(second).getByText('Keine Packungsgröße')).toBeInTheDocument()
    expect(within(second).getByText(/Fett – ·/)).toBeInTheDocument()
  })

  it('zeigt Größen und Nährwerte in der Einheit der Zeile, ohne Einheit in Gramm', async () => {
    const water = reviewBlock({
      scrapedItemId: 20,
      rawName: 'Mineralwasser 1,5 l',
      unit: 'ML',
      candidates: [candidate({ id: 100, name: 'Wasser', packageGrams: 1500 })],
    })
    const rice = reviewBlock({
      scrapedItemId: 21,
      rawName: 'Reis 500 g',
      unit: null,
      candidates: [candidate({ id: 101, name: 'Reis', packageGrams: 500 })],
    })
    mockAdmin({ blocks: [water, rice] })
    renderRoute('/admin')

    const waterBlock = await findBlock(water)
    expect(within(waterBlock).getByText('Milsani · 1,5 l')).toBeInTheDocument()
    expect(within(waterBlock).getByText(/^pro 100 ml:/)).toBeInTheDocument()
    const riceBlock = await findBlock(rice)
    expect(within(riceBlock).getByText('Milsani · 500 g')).toBeInTheDocument()
    expect(within(riceBlock).getByText(/^pro 100 g:/)).toBeInTheDocument()
  })

  it('nennt einen Kandidaten ohne Namen nach seinem Barcode', async () => {
    mockAdmin({ blocks: [reviewBlock({ candidates: [candidate({ name: null })] })] })
    renderRoute('/admin')
    const block = await findBlock(milk)

    expect(
      within(block).getByRole('link', { name: 'Ohne Namen (4061458003485)' }),
    ).toBeInTheDocument()
    expect(
      within(block).getByRole('button', { name: 'Ohne Namen (4061458003485) übernehmen' }),
    ).toBeInTheDocument()
  })

  it('zeigt die Bilder von Zeile und Kandidat als Vorschau am Namen', async () => {
    mockAdmin()
    renderRoute('/admin')
    const block = await findBlock(milk)

    await userEvent.hover(within(block).getByRole('link', { name: milk.rawName }))
    expect(screen.getByRole('img')).toHaveAttribute('src', milk.imageUrl)
    await userEvent.unhover(within(block).getByRole('link', { name: milk.rawName }))
    await userEvent.hover(within(block).getByRole('link', { name: 'Milsani Vollmilch' }))
    expect(screen.getByRole('img')).toHaveAttribute('src', milk.candidates[0].imageUrl)
  })

  it('schickt Kategorie, Konfidenz und Seite mit, ein Filter springt auf Seite 1', async () => {
    mockAdmin({
      blocks: [milk, oats],
      pageSize: 1,
      categories: [
        { category: 'Frühstück', count: 1234 },
        { category: 'Milchprodukte', count: 1 },
      ],
    })
    renderRoute('/admin')
    await findBlock(milk)
    expect(lastReview()).toEqual({ page: '1', pageSize: '20' })

    await userEvent.click(button('Weiter ›'))
    await findBlock(oats)
    expect(lastReview()).toEqual({ page: '2', pageSize: '20' })

    await userEvent.selectOptions(screen.getByLabelText('Kategorie'), 'Frühstück (1.234)')
    await findBlock(milk)
    await userEvent.selectOptions(screen.getByLabelText('Konfidenz'), '0.8')
    await waitFor(() =>
      expect(lastReview()).toEqual({
        page: '1',
        pageSize: '20',
        category: 'Frühstück',
        minConfidence: '0.8',
      }),
    )
  })

  it('behält eine fertig geprüfte Kategorie im Filter und bietet Zurücksetzen an', async () => {
    const categories = [{ category: 'Milchprodukte', count: 1 }]
    mockAdmin({ categories })
    renderRoute('/admin')
    await findBlock(milk)
    await userEvent.selectOptions(
      screen.getByLabelText('Kategorie'),
      await screen.findByRole('option', { name: 'Milchprodukte (1)' }),
    )
    await waitFor(() => expect(lastReview().category).toBe('Milchprodukte'))

    // Der Server nennt nur Kategorien mit offenen Zeilen.
    categories.pop()
    await userEvent.click(button('Keiner passt'))
    expect(await screen.findByText('Keine Zeilen mit diesen Filtern.')).toBeInTheDocument()
    expect(screen.getByLabelText('Kategorie')).toHaveDisplayValue('Milchprodukte (0)')

    await userEvent.click(button('Filter zurücksetzen'))
    expect(await screen.findByText('Es gibt nichts zu prüfen.')).toBeInTheDocument()
    expect(screen.getByLabelText('Kategorie')).toHaveDisplayValue('Alle Kategorien')
  })

  it('übernimmt einen einzelnen Kandidaten, danach ist der Block weg', async () => {
    mockAdmin({ blocks: [milk, oats] })
    renderRoute('/admin')
    await findBlock(oats)
    await userEvent.click(button('Haferflocken kernig übernehmen'))

    await waitFor(() => expect(queryBlock(oats)).not.toBeInTheDocument())
    expect(queryBlock(milk)).toBeInTheDocument()
    expect(callsTo('POST review/13/choose').map(({ body }) => body)).toEqual([{ candidateId: 91 }])
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('lehnt mit „Keiner passt“ alle Kandidaten ab, danach ist der Block weg', async () => {
    mockAdmin({ blocks: [milk, oats] })
    renderRoute('/admin')
    const block = await findBlock(milk)
    await userEvent.click(within(block).getByRole('button', { name: 'Keiner passt' }))

    await waitFor(() => expect(queryBlock(milk)).not.toBeInTheDocument())
    expect(queryBlock(oats)).toBeInTheDocument()
    expect(callsTo('POST review/12/none')).toHaveLength(1)
  })

  it('lädt nach einer 404 neu, weil die Liste veraltet ist', async () => {
    mockAdmin({ blocks: [milk, oats] })
    server.use(
      http.post('*/api/v1/admin/review/12/none', () =>
        problem(404, { title: 'Ressource nicht gefunden', detail: 'Zeile nicht gefunden.' }),
      ),
    )
    renderRoute('/admin')
    const block = await findBlock(milk)
    expect(callsTo('GET review')).toHaveLength(1)

    await userEvent.click(within(block).getByRole('button', { name: 'Keiner passt' }))
    expect(await within(block).findByRole('alert')).toHaveTextContent('Zeile nicht gefunden.')
    await waitFor(() => expect(callsTo('GET review')).toHaveLength(2))
  })

  it('geht eine Seite zurück, wenn die letzte Seite leer geprüft ist', async () => {
    mockAdmin({ blocks: [milk, oats], pageSize: 1 })
    renderRoute('/admin')
    await findBlock(milk)
    await userEvent.click(button('Weiter ›'))
    await findBlock(oats)

    await userEvent.click(button('Keiner passt'))
    expect(await findBlock(milk)).toBeInTheDocument()
  })

  it.each([
    ['REFUSED_NO_PACKAGE_SIZE', 'Keine Packungsgröße, daraus lässt sich kein Preis machen.'],
    [
      'REFUSED_OFF_CODE_TAKEN',
      'Dieses Open-Food-Facts-Produkt gehört schon zu einem anderen Produkt.',
    ],
    [undefined, 'Titel vom ServerDetail vom Server'],
  ])('zeigt eine 409 mit reason %s am Kandidaten, der Block bleibt', async (reason, text) => {
    mockAdmin({ blocks: [oats] })
    server.use(
      http.post('*/api/v1/admin/review/13/choose', () =>
        problem(409, { title: 'Titel vom Server', detail: 'Detail vom Server', reason }),
      ),
    )
    renderRoute('/admin')
    const block = await findBlock(oats)
    await userEvent.click(button('Haferflocken kernig übernehmen'))

    const alert = await within(block).findByRole('alert')
    expect(alert.textContent).toBe(text)
    // Der Fehler steht beim zweiten Kandidaten, nicht beim ersten.
    expect(within(block).getAllByRole('listitem')[1]).toContainElement(alert)

    // Man kann sich noch anders entscheiden.
    await userEvent.click(button('Keiner passt'))
    await waitFor(() => expect(queryBlock(oats)).not.toBeInTheDocument())
  })
})

describe('Sammelfreigabe', () => {
  beforeEach(signIn)

  it('hat eine Checkbox nur beim ersten Kandidaten jedes Blocks', async () => {
    mockAdmin({ blocks: [oats] })
    renderRoute('/admin')
    await findBlock(oats)
    // Der zweite Kandidat hat hier die höhere Konfidenz. Es zählt trotzdem die Reihenfolge vom Server.
    expect(screen.getByRole('checkbox')).toHaveAccessibleName('Haferflocken zart auswählen')
  })

  it('hakt über 90 % an, genau 90 % nicht, und jeder Haken lässt sich entfernen', async () => {
    mockAdmin({ blocks: [milk, oats, pils] })
    renderRoute('/admin')
    await findBlock(milk)
    const [milkBox, oatsBox, pilsBox] = screen.getAllByRole('checkbox')
    expect(button('Auswahl bestätigen')).toBeDisabled()

    await userEvent.click(button('Alle ab 90 % auswählen'))
    expect(milkBox).toBeChecked()
    expect(oatsBox).toBeChecked() // 0,91
    expect(pilsBox).not.toBeChecked() // genau 0,90

    await userEvent.click(milkBox)
    expect(milkBox).not.toBeChecked()
    await userEvent.click(button('Auswahl bestätigen (1)'))

    await screen.findByText('1 übernommen, 0 abgelehnt')
    expect(callsTo('POST review/bulk-choose').map(({ body }) => body)).toEqual([
      { pairs: [{ scrapedItemId: 13, candidateId: 90 }] },
    ])
  })

  it('zeigt einen von Hand verknüpften Kandidaten ohne Konfidenz und hakt ihn nie an', async () => {
    const linked = reviewBlock({
      scrapedItemId: 15,
      rawName: 'Von Hand verknüpft',
      candidates: [candidate({ id: 96, name: 'Gewählt', confidence: null })],
    })
    mockAdmin({ blocks: [milk, linked] })
    renderRoute('/admin')
    const block = await findBlock(linked)
    expect(within(block).getByText('von Hand')).toBeInTheDocument()

    await userEvent.click(button('Alle ab 90 % auswählen'))
    expect(within(block).getByRole('checkbox')).not.toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Milsani Vollmilch auswählen' })).toBeChecked()
  })

  it('zeigt das Ergebnis je Paar, auch wenn die Blöcke nach dem Neuladen weg sind', async () => {
    mockAdmin({ blocks: [milk, oats, pils] })
    server.use(
      http.post('*/api/v1/admin/review/bulk-choose', () => {
        // Danach ist nur noch der abgelehnte Block offen.
        server.use(...adminHandlers({ blocks: [oats] }))
        return HttpResponse.json<BulkChooseResult>({
          approvedCount: 1,
          refusedCount: 1,
          outcomes: [
            { scrapedItemId: 12, candidateId: 88, result: 'APPROVED' },
            { scrapedItemId: 13, candidateId: 90, result: 'REFUSED_NO_PACKAGE_SIZE' },
            { scrapedItemId: 14, candidateId: 95, result: 'ALREADY_DECIDED' },
          ],
        })
      }),
    )
    renderRoute('/admin')
    await findBlock(milk)
    for (const box of screen.getAllByRole('checkbox')) {
      await userEvent.click(box)
    }
    await userEvent.click(button('Auswahl bestätigen (3)'))

    const result = await screen.findByRole('status', { name: 'Ergebnis der Sammelfreigabe' })
    expect(queryBlock(milk)).not.toBeInTheDocument()
    const lines = within(result).getAllByRole('listitem')
    expect(lines.map((item) => item.textContent)).toEqual([
      'MILSANI Vollmilch 3,5 % 1 l: Übernommen',
      'Haferflocken 500 g: Keine Packungsgröße, daraus lässt sich kein Preis machen',
      'Pils: Wurde schon entschieden',
    ])
    // Der abgelehnte Block steht noch da, aber ohne Haken.
    expect(screen.getByRole('checkbox')).not.toBeChecked()

    // Das Ergebnis übersteht einen Wechsel des Tabs.
    await userEvent.click(screen.getByRole('tab', { name: 'Ohne Treffer' }))
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('tab', { name: 'Zu prüfen' }))
    expect(screen.getByRole('status')).toBeInTheDocument()
    await userEvent.click(button('Ausblenden'))
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  it('zeigt einen Fehler und behält die Haken, wenn die Sammelfreigabe scheitert', async () => {
    mockAdmin({ blocks: [milk] })
    server.use(
      http.post('*/api/v1/admin/review/bulk-choose', () =>
        problem(500, { title: 'Interner Fehler' }),
      ),
    )
    renderRoute('/admin')
    await findBlock(milk)
    await userEvent.click(screen.getByRole('checkbox'))
    await userEvent.click(button('Auswahl bestätigen (1)'))

    expect(await screen.findByRole('alert')).toHaveTextContent('Interner Fehler')
    expect(screen.getByRole('checkbox')).toBeChecked()
    expect(button('Auswahl bestätigen (1)')).toBeEnabled()
  })

  it('vergisst die Haken beim Seitenwechsel', async () => {
    mockAdmin({ blocks: [milk, oats], pageSize: 1 })
    renderRoute('/admin')
    await findBlock(milk)
    await userEvent.click(screen.getByRole('checkbox'))
    await userEvent.click(button('Weiter ›'))
    await findBlock(oats)
    expect(button('Auswahl bestätigen')).toBeDisabled()

    await userEvent.click(button('‹ Zurück'))
    await findBlock(milk)
    expect(screen.getByRole('checkbox')).not.toBeChecked()
  })
})

describe('Ohne Treffer', () => {
  const url = 'https://world.openfoodfacts.org/product/4008400401211'
  const row = unmatchedRow()
  const other = unmatchedRow({ scrapedItemId: 71, rawName: 'Riesen' })

  async function openTab() {
    renderRoute('/admin')
    await userEvent.click(await screen.findByRole('tab', { name: 'Ohne Treffer' }))
    return screen.findByRole('listitem', { name: row.rawName })
  }

  beforeEach(signIn)

  it('zeigt Name, Preis und Link zur Quelle', async () => {
    mockAdmin()
    const item = await openTab()
    expect(within(item).getByRole('link', { name: 'Pils 0,5 l' })).toHaveAttribute(
      'href',
      row.sourceUrl,
    )
    expect(within(item).getByText('0,59 €')).toBeInTheDocument()
    expect(button('Pils 0,5 l verknüpfen')).toBeDisabled()
  })

  it('verknüpft eine Zeile, danach ist sie weg', async () => {
    mockAdmin({ unmatched: [row, other] })
    const item = await openTab()
    await userEvent.type(within(item).getByLabelText('Open-Food-Facts-URL'), ` ${url} `)
    await userEvent.click(button('Pils 0,5 l verknüpfen'))

    await waitFor(() => expect(item).not.toBeInTheDocument())
    expect(screen.getByRole('listitem', { name: 'Riesen' })).toBeInTheDocument()
    expect(callsTo('POST unmatched/70/link').map(({ body }) => body)).toEqual([{ url }])
    // Die verknüpfte Zeile kann jetzt unter „Zu prüfen“ stehen, also lädt auch der andere Tab neu.
    expect(callsTo('GET review')).toHaveLength(2)
  })

  it.each([
    [400, 'Ungültige Anfrage', 'Das ist keine Produkt-URL von openfoodfacts.org.'],
    [404, 'Ressource nicht gefunden', 'Zu diesem Barcode gibt es kein Produkt.'],
    [409, 'Konflikt mit bestehender Ressource', 'Das Produkt hat keine Nährwerte.'],
  ])('zeigt eine %i mit title und detail an der Zeile', async (status, title, detail) => {
    mockAdmin({ unmatched: [row, other] })
    server.use(
      http.post('*/api/v1/admin/unmatched/70/link', () => problem(status, { title, detail })),
    )
    const item = await openTab()
    const field = within(item).getByLabelText('Open-Food-Facts-URL')
    await userEvent.type(field, url)
    await userEvent.click(button('Pils 0,5 l verknüpfen'))

    const alert = await within(item).findByRole('alert')
    expect(alert).toHaveTextContent(title)
    expect(alert).toHaveTextContent(detail)
    expect(field).toHaveValue(url)

    // Sobald man die Eingabe ändert, ist der alte Fehler weg.
    await userEvent.type(field, '1')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('sagt Bescheid, wenn es nichts zu verknüpfen gibt', async () => {
    mockAdmin({ unmatched: [] })
    renderRoute('/admin')
    await userEvent.click(await screen.findByRole('tab', { name: 'Ohne Treffer' }))
    expect(await screen.findByText('Es gibt keine Zeilen ohne Treffer.')).toBeInTheDocument()
  })
})

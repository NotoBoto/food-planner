import { fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { catalogInfo, page, product } from '../test/handlers'
import { renderRoute } from '../test/render'
import { server } from '../test/server'

// Merkt sich die Query-Parameter jeder Suchanfrage, damit die Tests sie prüfen können.
let searches: URLSearchParams[] = []

function answerSearch(response: () => Response = () => HttpResponse.json(page([product()]))) {
  server.use(
    http.get('*/api/v1/products/search', ({ request }) => {
      searches.push(new URL(request.url).searchParams)
      return response()
    }),
  )
}

const lastSearch = () => searches[searches.length - 1]

beforeEach(() => {
  searches = []
  answerSearch()
})

describe('SearchPage', () => {
  it('sucht erst 300 ms nach dem letzten Tastendruck', async () => {
    renderRoute('/')
    await screen.findByText('Haferflocken zart')

    await userEvent.type(screen.getByLabelText('Produkt, Marke oder EAN'), 'milch')

    // Direkt nach dem Tippen ist noch nichts mit dem Suchbegriff angefragt.
    expect(searches.some((s) => s.has('q'))).toBe(false)
    await waitFor(() => expect(lastSearch().get('q')).toBe('milch'))
    // Kein Zwischenstand wie „m“ oder „mil“ wurde angefragt.
    expect(searches.filter((s) => s.has('q')).map((s) => s.get('q'))).toEqual(['milch'])
  })

  it('schickt eine EAN unverändert als Suchbegriff', async () => {
    renderRoute('/')
    await userEvent.type(screen.getByLabelText('Produkt, Marke oder EAN'), '4008400401211')
    await waitFor(() => expect(lastSearch().get('q')).toBe('4008400401211'))
  })

  it('schickt Filter und Sortierung als Query-Parameter, Preise in Cent', async () => {
    renderRoute('/')
    await screen.findByRole('option', { name: 'Milchprodukte' })

    await userEvent.selectOptions(screen.getByLabelText('Kategorie'), 'Milchprodukte')
    await userEvent.selectOptions(screen.getByLabelText('Sortierung'), 'Preis aufsteigend')
    await userEvent.type(screen.getByLabelText('Preis von (€)'), '1,50')
    await userEvent.type(screen.getByLabelText('Preis bis (€)'), '4')
    await userEvent.type(screen.getByLabelText('Eiweiß ab (g pro 100 g)'), '10')

    await waitFor(() => {
      const s = lastSearch()
      expect(s.get('category')).toBe('Milchprodukte')
      expect(s.get('sort')).toBe('price_asc')
      expect(s.get('minPriceCents')).toBe('150')
      expect(s.get('maxPriceCents')).toBe('400')
      expect(s.get('minProtein100g')).toBe('10')
      expect(s.get('page')).toBe('1')
    })
  })

  it('behält Preisfilter, die im selben Tick geändert werden', async () => {
    renderRoute('/')
    await screen.findByText('Haferflocken zart')

    fireEvent.change(screen.getByLabelText('Preis von (€)'), { target: { value: '1,50' } })
    fireEvent.change(screen.getByLabelText('Preis bis (€)'), { target: { value: '4' } })

    await waitFor(() => {
      const search = lastSearch()
      expect(search.get('minPriceCents')).toBe('150')
      expect(search.get('maxPriceCents')).toBe('400')
    })
  })

  it.each([
    ['relevance', 'Relevanz'],
    ['price_asc', 'Preis aufsteigend'],
    ['price_desc', 'Preis absteigend'],
    ['protein_desc', 'Eiweiß absteigend'],
    ['kcal_asc', 'kcal aufsteigend'],
  ])('schickt die Sortierung %s', async (value, label) => {
    renderRoute('/?sort=price_desc')
    await screen.findByText('Haferflocken zart')
    await userEvent.selectOptions(screen.getByLabelText('Sortierung'), label)
    await waitFor(() => expect(lastSearch().get('sort')).toBe(value))
  })

  it('blättert und springt bei einem neuen Filter auf Seite 1 zurück', async () => {
    answerSearch(() => HttpResponse.json(page([product()], { totalCount: 50, totalPages: 3 })))
    renderRoute('/')

    expect(await screen.findByText('Seite 1 von 3')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '‹ Zurück' })).toBeDisabled()

    await userEvent.click(screen.getByRole('button', { name: 'Weiter ›' }))
    await waitFor(() => expect(lastSearch().get('page')).toBe('2'))

    await userEvent.selectOptions(screen.getByLabelText('Sortierung'), 'Preis absteigend')
    await waitFor(() => {
      expect(lastSearch().get('sort')).toBe('price_desc')
      expect(lastSearch().get('page')).toBe('1')
    })
  })

  it('zeigt einen 400 der API mit title, detail und dem Grund je Feld', async () => {
    // So antwortet das echte Backend auf minPriceCents > maxPriceCents.
    answerSearch(() =>
      HttpResponse.json(
        {
          title: 'Ungültige Anfrage',
          status: 400,
          detail: 'Die Anfrage enthält ungültige Werte.',
          instance: '/api/v1/products/search',
          errors: { minPriceCents: 'darf nicht größer als maxPriceCents sein' },
        },
        { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    )
    renderRoute('/?minPriceCents=500&maxPriceCents=100')

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Ungültige Anfrage')
    expect(alert).toHaveTextContent('Die Anfrage enthält ungültige Werte.')
    expect(alert).toHaveTextContent('Preis von: darf nicht größer als maxPriceCents sein')
  })

  it('zeigt bei leerem Ergebnis einen Hinweis und setzt Filter zurück', async () => {
    answerSearch(() => HttpResponse.json(page([])))
    renderRoute('/?q=milsch&category=Milchprodukte')

    expect(await screen.findByText('Keine Treffer für „milsch“.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Filter zurücksetzen' }))
    await waitFor(() => {
      expect(lastSearch().has('category')).toBe(false)
      expect(lastSearch().get('q')).toBe('milsch')
    })
  })

  it('zeigt Katalogumfang und Preisstand unter dem Suchfeld', async () => {
    renderRoute('/')
    expect(
      await screen.findByText('312 Produkte im Katalog · Preise vom 17.11.2026'),
    ).toBeInTheDocument()
  })

  it('sagt bei leerem Katalog Bescheid und sperrt die Suche', async () => {
    server.use(
      http.get('*/api/v1/catalog/info', () =>
        HttpResponse.json({ ...catalogInfo, productCount: 0, lastScrapedAt: null }),
      ),
    )
    answerSearch(() => HttpResponse.json(page([])))
    const router = renderRoute('/')
    expect(await screen.findByText('Der Katalog ist noch leer.')).toBeInTheDocument()
    expect(screen.getByLabelText('Produkt, Marke oder EAN')).toBeDisabled()

    // Sobald der Katalog sicher leer ist, wird nicht mehr gesucht, auch nicht bei einer neuen Adresse.
    await new Promise((resolve) => setTimeout(resolve, 100))
    const searchesBefore = searches.length
    await router.navigate('/?q=milch')
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(searches).toHaveLength(searchesBefore)
    expect(screen.queryByText(/Keine Treffer/)).not.toBeInTheDocument()
  })

  it('wartet mit der Suche nicht auf den Katalogstand', async () => {
    server.use(
      http.get('*/api/v1/catalog/info', async () => {
        await delay('infinite')
        return HttpResponse.json(catalogInfo)
      }),
    )
    renderRoute('/')
    expect(await screen.findByText('Haferflocken zart')).toBeInTheDocument()
  })

  it('zeigt die Treffer als Karten und behält den Suchbegriff in der Adresse', async () => {
    const router = renderRoute('/?q=hafer')
    expect(await screen.findByText('1 Treffer')).toBeInTheDocument()
    expect(screen.getByLabelText('Produkt, Marke oder EAN')).toHaveValue('hafer')
    expect(router.state.location.search).toBe('?q=hafer')
  })

  it('stellt Filter aus der Adresse exakt wieder her, ohne sie umzuschreiben', async () => {
    const address = '?q=milch&maxPriceCents=123400&minProtein100g=2.5&page=2'
    const router = renderRoute(`/${address}`)

    await waitFor(() => expect(searches.length).toBeGreaterThan(0))
    expect(screen.getByLabelText('Preis bis (€)')).toHaveValue('1234')
    expect(screen.getByLabelText('Eiweiß ab (g pro 100 g)')).toHaveValue('2,5')

    // Länger warten als die Verzögerung: Die Adresse darf sich nicht von selbst ändern.
    await new Promise((resolve) => setTimeout(resolve, 400))
    expect(router.state.location.search).toBe(address)
    for (const s of searches) {
      expect(s.get('maxPriceCents')).toBe('123400')
      expect(s.get('minProtein100g')).toBe('2.5')
      expect(s.get('page')).toBe('2')
    }
  })

  it('schreibt die Adresse auch dann nicht um, wenn ein Wert anders zurückkommt', async () => {
    // „2.50“ wird im Feld zu „2,5“ und zurück zu „2.5“. Beim Laden darf das nicht in der URL landen,
    // sonst wäre auch page=2 weg.
    const address = '?q=milch&minProtein100g=2.50&page=2'
    const router = renderRoute(`/${address}`)

    await waitFor(() => expect(searches.length).toBeGreaterThan(0))
    await new Promise((resolve) => setTimeout(resolve, 400))
    expect(router.state.location.search).toBe(address)
    expect(lastSearch().get('minProtein100g')).toBe('2.5')
    expect(lastSearch().get('page')).toBe('2')
  })

  it('nennt bei ungültiger Eingabe den Filter, der weiter gilt', async () => {
    renderRoute('/?minPriceCents=150')
    await screen.findByText('Haferflocken zart')

    const field = screen.getByLabelText('Preis von (€)')
    await userEvent.clear(field)
    await userEvent.type(field, '1.000,50')

    expect(
      await screen.findByText('Bitte eine Zahl wie 1,50 eingeben. Es gilt weiter ab 1,50 €.'),
    ).toBeInTheDocument()
    expect(lastSearch().get('minPriceCents')).toBe('150')
  })

  it('markiert eine ungültige Preiseingabe und schickt sie nicht ab', async () => {
    renderRoute('/')
    await screen.findByText('Haferflocken zart')

    await userEvent.type(screen.getByLabelText('Preis von (€)'), '1.000,50')

    expect(await screen.findByText('Bitte eine Zahl wie 1,50 eingeben.')).toBeInTheDocument()
    expect(screen.getByLabelText('Preis von (€)')).toHaveAttribute('aria-invalid', 'true')
    expect(searches.some((s) => s.has('minPriceCents'))).toBe(false)
  })

  it('weist bei 200 Treffern auf die Grenze hin, auch bei anderer Sortierung', async () => {
    answerSearch(() => HttpResponse.json(page([product()], { totalCount: 200, totalPages: 10 })))
    renderRoute('/?q=milch&sort=price_asc')
    expect(
      await screen.findByText('Mindestens 200 Treffer, grenze die Suche ein.'),
    ).toBeInTheDocument()
  })

  it('sagt Bescheid, wenn Kategorien oder Katalogstand nicht laden', async () => {
    server.use(
      http.get('*/api/v1/categories', () => new HttpResponse(null, { status: 500 })),
      http.get('*/api/v1/catalog/info', () => new HttpResponse(null, { status: 500 })),
    )
    renderRoute('/')
    expect(await screen.findByText('Kategorien konnten nicht geladen werden.')).toBeInTheDocument()
    expect(screen.getByText('Der Katalogstand konnte nicht geladen werden.')).toBeInTheDocument()
    // Die Suche läuft trotzdem.
    expect(await screen.findByText('Haferflocken zart')).toBeInTheDocument()
  })
})

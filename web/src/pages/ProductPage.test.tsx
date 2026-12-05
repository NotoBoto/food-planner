import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import type { ProductDetail } from '../api/types'
import { reloadList } from '../list/store'
import { STORAGE_KEY, writeList, type ListItem } from '../list/storage'
import { productDetail } from '../test/handlers'
import { renderRoute } from '../test/render'
import { server } from '../test/server'

function answer(overrides: Partial<ProductDetail>) {
  server.use(
    http.get('*/api/v1/products/:id', () =>
      HttpResponse.json({ ...productDetail('aldi:1001'), ...overrides }),
    ),
  )
}

// Text jeder Tabellenzeile, Zellen mit Leerzeichen getrennt. Das geschützte Leerzeichen vor
// „g“ oder „€“ wird zu einem normalen, damit die Erwartungen lesbar bleiben.
function rowTexts(container: HTMLElement): string[] {
  return within(container)
    .getAllByRole('row')
    .map((row) =>
      Array.from(row.children)
        .map((cell) => cell.textContent?.replace(/\s+/g, ' ').trim())
        .join(' '),
    )
}

function seedList(items: ListItem[]) {
  writeList({ version: 1, items, goals: null })
  reloadList()
}

function listItem(productKey: string, quantity = 1): ListItem {
  return {
    productKey,
    quantity,
    name: productKey,
    priceAtAddCents: 89,
    addedAt: '2026-11-20T10:00:00Z',
  }
}

const milk: Partial<ProductDetail> = {
  name: 'Vollmilch 3,5 %',
  brand: 'Milsani',
  category: 'Milchprodukte',
  unit: 'ML',
  packageGrams: 1000,
  priceCents: 109,
  pricePerKgCents: 109,
  kcal100g: 64,
  fat100g: 3.5,
  carbs100g: 4.8,
  protein100g: 3.4,
}

describe('ProductPage', () => {
  it('zeigt ein Produkt in Gramm mit Kilopreis und Nährwerten pro 100 g', async () => {
    renderRoute('/product/1001')

    expect(await screen.findByRole('heading', { name: 'Haferflocken zart' })).toBeInTheDocument()
    expect(screen.getByText('Golden Bridge · Frühstück')).toBeInTheDocument()
    expect(screen.getByText('0,89 €')).toBeInTheDocument()
    expect(screen.getByText('500 g · 1,78 €/kg')).toBeInTheDocument()

    const nutrients = screen.getByRole('table', { name: 'Nährwerte pro 100 g' })
    expect(rowTexts(nutrients)).toEqual([
      'Energie 372 kcal',
      'Fett 7,0 g',
      'Kohlenhydrate 58,7 g',
      'Eiweiß 13,5 g',
    ])
  })

  it('zeigt ein Produkt in Millilitern mit Literpreis und Nährwerten pro 100 ml', async () => {
    answer(milk)
    renderRoute('/product/1001')

    expect(await screen.findByText('1 l · 1,09 €/l')).toBeInTheDocument()
    expect(screen.getByRole('table', { name: 'Nährwerte pro 100 ml' })).toBeInTheDocument()
  })

  it('zeigt ohne Nährwerte einen Satz statt einer leeren Tabelle', async () => {
    answer({ kcal100g: null, fat100g: null, carbs100g: null, protein100g: null })
    renderRoute('/product/1001')

    expect(await screen.findByText('Keine Nährwerte.')).toBeInTheDocument()
    expect(screen.queryByRole('table', { name: /Nährwerte/ })).not.toBeInTheDocument()
  })

  it('zeigt EAN, Abteilung und Links nur, wenn es sie gibt', async () => {
    answer({
      offCode: '4061458003485',
      aldiDepartment: 'Kühlregal',
      aldiUrl: 'https://www.aldi-sued.de/de/p.1001.html',
      offUrl: 'https://world.openfoodfacts.org/product/4061458003485',
    })
    renderRoute('/product/1001')

    expect(await screen.findByText('4061458003485')).toBeInTheDocument()
    expect(screen.getByText('Kühlregal')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Bei Aldi ansehen' })).toHaveAttribute(
      'href',
      'https://www.aldi-sued.de/de/p.1001.html',
    )
    expect(screen.getByRole('link', { name: 'Bei Open Food Facts ansehen' })).toBeInTheDocument()
  })

  it('lässt EAN und Links ohne Daten weg', async () => {
    renderRoute('/product/1001')
    await screen.findByRole('heading', { name: 'Haferflocken zart' })

    expect(screen.queryByText('EAN')).not.toBeInTheDocument()
    expect(screen.queryByText('Abteilung bei Aldi')).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /ansehen/ })).not.toBeInTheDocument()
  })

  it('zeigt den Preisverlauf als Tabelle', async () => {
    answer({
      priceHistory: [
        { priceCents: 99, scrapedAt: '2026-11-17T10:00:00Z', isCurrent: true },
        { priceCents: 89, scrapedAt: '2026-11-03T10:00:00Z', isCurrent: false },
      ],
    })
    renderRoute('/product/1001')

    const history = await screen.findByRole('region', { name: 'Preisverlauf' })
    expect(rowTexts(history)).toEqual([
      'Datum Preis',
      '17.11.2026 aktuell 0,99 €',
      '03.11.2026 0,89 €',
    ])
    // Kein Diagramm, nur die Tabelle
    expect(history.querySelector('svg, canvas')).toBeNull()
  })

  it('sagt ohne Preisänderung Bescheid statt einer leeren Tabelle', async () => {
    renderRoute('/product/1001')
    const history = await screen.findByRole('region', { name: 'Preisverlauf' })
    expect(within(history).getByText('Bisher keine Preisänderung.')).toBeInTheDocument()
    expect(within(history).queryByRole('table')).not.toBeInTheDocument()
  })

  it('zeigt bei 404 „Produkt nicht gefunden“', async () => {
    server.use(
      http.get('*/api/v1/products/:id', () =>
        HttpResponse.json(
          { title: 'Nicht gefunden', status: 404, detail: 'Es gibt kein Produkt mit der ID 999.' },
          { status: 404, headers: { 'Content-Type': 'application/problem+json' } },
        ),
      ),
    )
    renderRoute('/product/999')
    expect(
      await screen.findByRole('heading', { name: 'Produkt nicht gefunden' }),
    ).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it.each(['abc', '0', '01', '1e3', '1.5', '99999999999999999999'])(
    'zeigt für die Adresse /product/%s „Produkt nicht gefunden“ und fragt nichts an',
    async (param) => {
      let requested = false
      server.use(
        http.get('*/api/v1/products/:id', () => {
          requested = true
          return HttpResponse.json(productDetail('aldi:1001'))
        }),
      )
      renderRoute(`/product/${param}`)
      expect(
        await screen.findByRole('heading', { name: 'Produkt nicht gefunden' }),
      ).toBeInTheDocument()
      expect(requested).toBe(false)
    },
  )

  it('legt das Produkt auf die Liste', async () => {
    renderRoute('/product/1001')
    const add = await screen.findByRole('button', { name: 'Zur Liste hinzufügen' })

    await userEvent.click(add)
    await userEvent.click(add)

    expect(screen.getByRole('link', { name: '2 auf der Liste' })).toHaveAttribute('href', '/list')
    expect(JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null').items).toEqual([
      expect.objectContaining({ productKey: 'aldi:1001', quantity: 2, priceAtAddCents: 89 }),
    ])
  })

  it('lässt ein Produkt ohne aktuellen Preis nicht hinzufügen', async () => {
    answer({ priceCents: null, pricePerKgCents: null })
    renderRoute('/product/1001')

    expect(await screen.findByText('Kein aktueller Preis')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Zur Liste hinzufügen' })).toBeDisabled()
  })

  it('sagt bei voller Liste, warum nichts hinzukommt', async () => {
    seedList(Array.from({ length: 200 }, (_, index) => listItem(`aldi:${5000 + index}`)))
    renderRoute('/product/1001')

    expect(await screen.findByText('Die Liste ist voll (200 Produkte).')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Zur Liste hinzufügen' })).toBeDisabled()
  })

  it('sagt bei 1000 Packungen, warum keine mehr dazukommt', async () => {
    seedList([listItem('aldi:1001', 1000)])
    renderRoute('/product/1001')

    expect(await screen.findByText('Höchstens 1000 Packungen.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Zur Liste hinzufügen' })).toBeDisabled()
  })

  it('verweist bei einer abgelehnten gespeicherten Liste auf die Einkaufsliste', async () => {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({ version: 2, items: [] }))
    reloadList()
    renderRoute('/product/1001')

    const hint = await screen.findByText(
      /Die gespeicherte Einkaufsliste konnte nicht geladen werden/,
    )
    expect(within(hint).getByRole('link', { name: 'Einkaufsliste' })).toHaveAttribute(
      'href',
      '/list',
    )
    expect(screen.getByRole('button', { name: 'Zur Liste hinzufügen' })).toBeDisabled()
  })

  it('öffnet aus der Suche dieselbe Seite wie ein direkter Link', async () => {
    renderRoute('/')
    await userEvent.click(await screen.findByRole('link', { name: 'Haferflocken zart' }))
    expect(await screen.findByRole('table', { name: 'Nährwerte pro 100 g' })).toBeInTheDocument()
  })
})

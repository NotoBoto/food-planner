import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SummaryRequest } from '../api/types'
import { exportFileName } from '../list/exportImport'
import { reloadList } from '../list/store'
import { STORAGE_KEY, writeList, type ShoppingList } from '../list/storage'
import { summaryFor } from '../test/handlers'
import { renderRoute } from '../test/render'
import { server } from '../test/server'

const fileList: ShoppingList = {
  version: 1,
  items: [
    {
      productKey: 'aldi:1001',
      quantity: 2,
      name: 'Vollmilch 3,5 %',
      priceAtAddCents: 109,
      addedAt: '2026-10-30T10:00:00Z',
    },
    {
      productKey: 'aldi:1002',
      quantity: 1,
      name: 'Magerquark',
      priceAtAddCents: 119,
      addedAt: '2026-10-30T10:05:00Z',
    },
  ],
  goals: { protein: 120, fat: null, carbs: null, kcal: 2000, budgetCents: null },
}

const current: ShoppingList = {
  version: 1,
  items: [{ ...fileList.items[1], productKey: 'aldi:2000', name: 'Bananen' }],
  goals: null,
}

function seed(list: ShoppingList) {
  writeList(list)
  reloadList()
}

const stored = () => JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null')
const jsonFile = (content: string) =>
  new File([content], 'liste.json', { type: 'application/json' })

async function importText(content: string) {
  await userEvent.upload(screen.getByLabelText('Datei zum Importieren'), jsonFile(content))
}

// jsdom kann keine Dateien herunterladen. Festgehalten wird, was heruntergeladen worden wäre.
let downloads: { name: string; blob: Blob }[] = []
beforeEach(() => {
  downloads = []
  let lastBlob: Blob | undefined
  URL.createObjectURL = (blob: Blob) => {
    lastBlob = blob
    return 'blob:test'
  }
  URL.revokeObjectURL = () => {}
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    downloads.push({ name: this.download, blob: lastBlob! })
  })
})
afterEach(() => vi.restoreAllMocks())

describe('Export', () => {
  it('benennt die Datei mit dem Datum von heute', () => {
    expect(exportFileName(new Date(2026, 10, 3))).toBe('foodplanner-list-2026-11-03.json')
  })

  it('lädt genau das gespeicherte Objekt herunter', async () => {
    seed(fileList)
    renderRoute('/list')
    await userEvent.click(await screen.findByRole('button', { name: 'Exportieren' }))

    expect(downloads).toHaveLength(1)
    expect(downloads[0].name).toBe(exportFileName())
    expect(JSON.parse(await downloads[0].blob.text())).toEqual(stored())
  })

  it('ergibt nach Export und Import wieder dieselbe Liste', async () => {
    seed(fileList)
    renderRoute('/list')
    await userEvent.click(await screen.findByRole('button', { name: 'Exportieren' }))
    const exported = await downloads[0].blob.text()

    seed(current)
    vi.spyOn(window, 'confirm').mockReturnValueOnce(true)
    await importText(exported)

    await waitFor(() => expect(stored()).toEqual(fileList))
  })
})

describe('Import', () => {
  it('ersetzt Liste und Ziele und behält Preis und Zeitpunkt aus der Datei', async () => {
    renderRoute('/list')
    await screen.findByText('Die Liste ist leer.')
    await importText(JSON.stringify(fileList))

    expect(await screen.findByText('Importiert: 2 Produkte.')).toHaveAttribute('role', 'status')
    expect(stored()).toEqual(fileList)
    // Die Zielfelder zeigen die Werte aus der Datei
    expect(screen.getByLabelText('Eiweiß (g)')).toHaveValue('120')
    expect(screen.getByLabelText('Energie (kcal)')).toHaveValue('2000')
  })

  it.each([
    ['eine fremde Version', JSON.stringify({ ...fileList, version: 2 }), 'anderen Version'],
    ['kaputtes JSON', '{"version": 1, "items": [', 'keine gültige Einkaufsliste'],
    [
      'eine Zeile ohne Namen',
      JSON.stringify({ ...fileList, items: [{ ...fileList.items[0], name: undefined }] }),
      'keine gültige Einkaufsliste',
    ],
  ])('lehnt %s ab und lässt die Liste unverändert', async (_, content, reason) => {
    seed(current)
    renderRoute('/list')
    await screen.findByText('Bananen')
    await importText(content)

    expect(await screen.findByRole('alert')).toHaveTextContent(reason)
    expect(stored()).toEqual(current)
  })

  it('fragt bei einer vollen Liste nach, Abbrechen lässt sie unverändert', async () => {
    seed(current)
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false)
    renderRoute('/list')
    await screen.findByText('Bananen')
    await importText(JSON.stringify(fileList))

    await waitFor(() => expect(confirm).toHaveBeenCalled())
    expect(stored()).toEqual(current)
  })

  it('behandelt eine Liste nur mit Zielen als nicht leer', async () => {
    const onlyGoals: ShoppingList = { version: 1, items: [], goals: fileList.goals }
    seed(onlyGoals)
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false)
    renderRoute('/list')

    expect(await screen.findByRole('button', { name: 'Exportieren' })).toBeEnabled()
    expect(screen.getByRole('button', { name: 'Drucken' })).toBeDisabled()

    await importText(JSON.stringify(fileList))
    await waitFor(() => expect(confirm).toHaveBeenCalled())
    expect(stored()).toEqual(onlyGoals)
  })

  it('prüft die Schlüssel und zeigt unbekannte unter „Nicht mehr im Katalog“', async () => {
    const batchKeys: string[][] = []
    server.use(
      // Eine andere Installation: Magerquark gibt es hier nicht, die IDs sind andere.
      http.post('*/api/v1/products/batch', async ({ request }) => {
        const { keys } = (await request.json()) as { keys: string[] }
        batchKeys.push(keys)
        return HttpResponse.json([])
      }),
      http.post('*/api/v1/shopping-list/summary', async ({ request }) => {
        const body = (await request.json()) as SummaryRequest
        const known = body.items?.filter((item) => item?.productKey !== 'aldi:1002') ?? []
        return HttpResponse.json({
          ...summaryFor({ ...body, items: known }),
          missingProductKeys: ['aldi:1002'],
        })
      }),
    )
    renderRoute('/list')
    await screen.findByText('Die Liste ist leer.')
    await importText(JSON.stringify(fileList))

    const gone = await screen.findByRole('region', { name: 'Nicht mehr im Katalog' })
    expect(within(gone).getByText('Magerquark')).toBeInTheDocument()
    const bon = screen.getByRole('region', { name: 'Kassenbon' })
    expect(within(bon).getByText('Vollmilch 3,5 %')).toBeInTheDocument()
    // Nichts verworfen: Beide Zeilen stehen weiter in der gespeicherten Liste.
    expect(stored().items).toHaveLength(2)
    await waitFor(() => expect(batchKeys.at(-1)).toEqual(['aldi:1001', 'aldi:1002']))
  })
})

describe('Drucken', () => {
  it('öffnet den Druckdialog', async () => {
    seed(fileList)
    const print = vi.spyOn(window, 'print').mockImplementation(() => {})
    renderRoute('/list')
    await userEvent.click(await screen.findByRole('button', { name: 'Drucken' }))
    expect(print).toHaveBeenCalledOnce()
  })

  it('blendet Kopfzeile, Bedienelemente, Mengenschalter und Ziele im Druck aus', async () => {
    seed(fileList)
    renderRoute('/list')
    await screen.findByText('Summe')

    const hiddenInPrint = (element: HTMLElement) => element.closest('.print\\:hidden') !== null
    expect(hiddenInPrint(screen.getByRole('banner'))).toBe(true)
    expect(hiddenInPrint(screen.getByRole('button', { name: 'Exportieren' }))).toBe(true)
    expect(hiddenInPrint(screen.getByRole('button', { name: 'Liste leeren' }))).toBe(true)
    expect(
      hiddenInPrint(screen.getByRole('button', { name: 'Vollmilch 3,5 %: eine Packung mehr' })),
    ).toBe(true)
    expect(hiddenInPrint(screen.getByRole('region', { name: 'Ziele' }))).toBe(true)
    // Die Liste selbst und die Summe bleiben
    expect(hiddenInPrint(screen.getByRole('region', { name: 'Kassenbon' }))).toBe(false)
    expect(hiddenInPrint(screen.getByText('Summe'))).toBe(false)
  })

  it('setzt im Druck die Menge vor den Namen', async () => {
    seed(fileList)
    renderRoute('/list')
    await screen.findByText('Summe')

    // Am Bildschirm versteckt (hidden), nur im Druck sichtbar (print:inline)
    const quantity = screen.getByText('2 ×')
    expect(quantity).toHaveClass('hidden', 'print:inline')
  })
})

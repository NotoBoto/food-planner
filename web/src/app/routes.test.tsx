import { screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { renderRoute } from '../test/render'

describe('Routing', () => {
  it.each([
    ['/', 'Produkte suchen'],
    ['/product/42', 'Haferflocken zart'],
    ['/list', 'Einkaufsliste'],
    ['/admin', 'Review'],
  ])('zeigt unter %s die Überschrift „%s“', async (path, heading) => {
    renderRoute(path)
    expect(await screen.findByRole('heading', { name: heading })).toBeInTheDocument()
  })

  it('zeigt „Seite nicht gefunden“ für eine unbekannte Adresse', async () => {
    renderRoute('/gibt-es-nicht')
    expect(await screen.findByRole('heading', { name: 'Seite nicht gefunden' })).toBeInTheDocument()
  })
})

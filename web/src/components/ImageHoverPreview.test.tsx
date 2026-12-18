import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ImageHoverPreview } from './ImageHoverPreview'

function renderPreview(imageUrl: string | null) {
  render(
    <ImageHoverPreview imageUrl={imageUrl} alt="Bild zu Milch">
      <a href="/milch">Milch</a>
    </ImageHoverPreview>,
  )
  return screen.getByRole('link', { name: 'Milch' })
}

describe('ImageHoverPreview', () => {
  it('zeigt das Bild nur, solange die Maus auf dem Namen steht', async () => {
    const name = renderPreview('https://example.org/milch.jpg')
    expect(screen.queryByRole('img')).not.toBeInTheDocument()

    await userEvent.hover(name)
    expect(screen.getByRole('img', { name: 'Bild zu Milch' })).toHaveAttribute(
      'src',
      'https://example.org/milch.jpg',
    )
    await userEvent.unhover(name)
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })

  it('zeigt das Bild nur, solange der Name den Tastaturfokus hat', async () => {
    renderPreview('https://example.org/milch.jpg')
    await userEvent.tab()
    expect(screen.getByRole('img')).toBeInTheDocument()
    await userEvent.tab()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })

  it('liegt außerhalb des Dokumentflusses, damit sich nichts verschiebt', async () => {
    await userEvent.hover(renderPreview('https://example.org/milch.jpg'))
    expect(screen.getByRole('img').parentElement).toHaveClass('absolute')
  })

  it('zeigt ohne Bild einen Platzhalter', async () => {
    await userEvent.hover(renderPreview(null))
    expect(screen.getByText('Kein Bild')).toBeInTheDocument()
  })

  it('zeigt den Platzhalter, wenn das Bild nicht lädt', async () => {
    await userEvent.hover(renderPreview('https://example.org/weg.jpg'))
    fireEvent.error(screen.getByRole('img'))
    expect(screen.getByText('Kein Bild')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })
})

import { useState, type ReactNode } from 'react'

type Props = {
  imageUrl: string | null
  /** Beschreibt das Bild für Screenreader, z. B. „Bild zu Vollmilch“ */
  alt: string
  /** Der Name, an dem die Vorschau hängt. Muss fokussierbar sein, z. B. ein Link. */
  children: ReactNode
}

// Zeigt das Bild über dem Namen, solange die Maus darauf steht oder er den Tastaturfokus hat.
// Die Vorschau liegt mit absolute außerhalb des Dokumentflusses, deshalb verschiebt sich nichts.
// Das Bild wird erst geladen, wenn es gebraucht wird.
export function ImageHoverPreview({ imageUrl, alt, children }: Props) {
  const [hovered, setHovered] = useState(false)
  const [focused, setFocused] = useState(false)
  // Gemerkt wird die Adresse, nicht nur „kaputt“: Kommt ein anderes Bild, wird es wieder versucht.
  const [brokenUrl, setBrokenUrl] = useState<string | null>(null)

  return (
    <span
      className="relative inline-block"
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      onFocus={() => setFocused(true)}
      onBlur={() => setFocused(false)}
    >
      {children}
      {(hovered || focused) && (
        <span className="pointer-events-none absolute bottom-full left-0 z-10 mb-1 flex size-40 items-center justify-center rounded-md border border-line-strong bg-panel p-2">
          {imageUrl === null || imageUrl === brokenUrl ? (
            <span className="text-sm font-normal text-ink-muted">Kein Bild</span>
          ) : (
            <img
              src={imageUrl}
              alt={alt}
              onError={() => setBrokenUrl(imageUrl)}
              className="max-h-full max-w-full object-contain"
            />
          )}
        </span>
      )}
    </span>
  )
}

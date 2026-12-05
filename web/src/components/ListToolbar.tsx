import { useRef, useState } from 'react'
import { downloadList, readListFile } from '../list/exportImport'
import type { ShoppingList } from '../list/storage'
import { changeList } from '../list/store'

type Message = { kind: 'ok' | 'error'; text: string }

// Exportieren, Importieren und Drucken über der Liste. Im Druck fällt die Leiste weg.
export function ListToolbar({ list }: { list: ShoppingList }) {
  const fileInput = useRef<HTMLInputElement>(null)
  const [message, setMessage] = useState<Message | null>(null)
  // Ziele zählen mit: Eine Liste nur mit Zielen lässt sich exportieren und wird nicht ohne Rückfrage
  // ersetzt. Drucken ohne Produkte ergibt dagegen keinen Sinn.
  const hasItems = list.items.length > 0
  const isEmpty = !hasItems && list.goals === null

  async function importFile(file: File) {
    const result = await readListFile(file)
    if (!result.ok) {
      setMessage({
        kind: 'error',
        text:
          result.reason === 'version'
            ? 'Die Datei stammt aus einer anderen Version der App und wurde nicht importiert.'
            : 'Die Datei ist keine gültige Einkaufsliste und wurde nicht importiert.',
      })
      return
    }
    // Der Import ersetzt Liste und Ziele, bei einer nicht leeren Liste erst nach Rückfrage.
    if (!isEmpty && !window.confirm('Die aktuelle Liste und die Ziele durch die Datei ersetzen?')) {
      setMessage(null)
      return
    }
    changeList({ type: 'replace', list: result.list })
    const count = result.list.items.length
    setMessage({
      kind: 'ok',
      text: `Importiert: ${count} ${count === 1 ? 'Produkt' : 'Produkte'}.`,
    })
  }

  return (
    <div className="print:hidden">
      <div className="flex flex-wrap gap-3">
        <button
          type="button"
          onClick={() => downloadList(list)}
          disabled={isEmpty}
          className={buttonClass}
        >
          Exportieren
        </button>
        <button type="button" onClick={() => fileInput.current?.click()} className={buttonClass}>
          Importieren
        </button>
        <button
          type="button"
          onClick={() => window.print()}
          disabled={!hasItems}
          className={buttonClass}
        >
          Drucken
        </button>
        <input
          ref={fileInput}
          type="file"
          accept="application/json,.json"
          aria-label="Datei zum Importieren"
          className="hidden"
          onChange={(event) => {
            const file = event.target.files?.[0]
            // Zurücksetzen, damit dieselbe Datei auch ein zweites Mal gewählt werden kann
            event.target.value = ''
            if (file) void importFile(file)
          }}
        />
      </div>
      {message && (
        <p
          role={message.kind === 'error' ? 'alert' : 'status'}
          className={`mt-2 text-sm ${message.kind === 'error' ? 'text-danger' : 'text-ink-muted'}`}
        >
          {message.text}
        </p>
      )}
    </div>
  )
}

const buttonClass =
  'rounded-md border border-line-strong px-3 py-1.5 text-sm hover:bg-accent-soft focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40'

import { useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { saveAdminKey, useAdminAccess } from '../api/adminKey'
import { ReviewTab } from '../components/ReviewTab'
import { UnmatchedTab } from '../components/UnmatchedTab'

const TABS = [
  { id: 'review', label: 'Zu prüfen', Content: ReviewTab },
  { id: 'unmatched', label: 'Ohne Treffer', Content: UnmatchedTab },
]

// Zuordnungen zwischen Aldi und Open Food Facts prüfen. Nur mit Admin-Schlüssel, nur über /admin erreichbar.
export function AdminPage() {
  const { key, problem } = useAdminAccess()
  const [activeTab, setActiveTab] = useState('review')

  return (
    <>
      <h1 className="text-2xl font-semibold">Review</h1>
      <KeyForm />

      {/* Lehnt der Server den Schlüssel ab, verschwinden die Tabs samt Inhalt. */}
      {key !== null && problem === null && (
        <>
          <div role="tablist" className="mt-8 flex gap-6 border-b border-line">
            {TABS.map(({ id, label }) => (
              <button
                key={id}
                type="button"
                role="tab"
                id={`tab-${id}`}
                aria-selected={activeTab === id}
                aria-controls={`panel-${id}`}
                onClick={() => setActiveTab(id)}
                className={`-mb-px border-b-2 py-2 ${
                  activeTab === id
                    ? 'border-accent text-ink'
                    : 'border-transparent text-ink-muted hover:text-ink'
                }`}
              >
                {label}
              </button>
            ))}
          </div>
          {/* Beide Tabs bleiben da und werden nur versteckt. So überleben Filter, Auswahl und Ergebnis
              einen Wechsel. */}
          {TABS.map(({ id, Content }) => (
            <div
              key={id}
              role="tabpanel"
              id={`panel-${id}`}
              aria-labelledby={`tab-${id}`}
              hidden={activeTab !== id}
              className="pt-6"
            >
              <Content />
            </div>
          ))}
        </>
      )}
    </>
  )
}

function KeyForm() {
  const queryClient = useQueryClient()
  const { key, problem } = useAdminAccess()
  const [text, setText] = useState('')

  function submit(event: FormEvent) {
    event.preventDefault()
    saveAdminKey(text.trim())
    setText('')
    // Daten, die mit dem alten Schlüssel geladen wurden, verwerfen und neu holen.
    void queryClient.resetQueries({ queryKey: ['admin'] })
  }

  return (
    <form onSubmit={submit} className="mt-6">
      <div className="flex items-end gap-3">
        <label className="flex w-full max-w-xs min-w-0 flex-col gap-1 text-sm">
          Admin-Schlüssel
          <input
            type="password"
            autoComplete="off"
            value={text}
            onChange={(event) => setText(event.target.value)}
            aria-invalid={problem === 'wrongKey'}
            aria-describedby="admin-key-hint"
            className="h-10 w-full rounded-md border border-line-strong bg-white px-3 text-base focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          />
        </label>
        <button
          type="submit"
          disabled={text.trim() === ''}
          className="h-10 rounded-md bg-accent px-4 text-white hover:bg-accent/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40"
        >
          Anmelden
        </button>
      </div>
      <p
        id="admin-key-hint"
        role={problem ? 'alert' : undefined}
        className={`mt-1 text-sm ${problem ? 'text-danger' : 'text-ink-muted'}`}
      >
        {problem === 'wrongKey' && 'Der Schlüssel stimmt nicht.'}
        {problem === 'notConfigured' &&
          'Der Admin-Zugang ist auf dem Server nicht eingerichtet (ADMIN_KEY fehlt).'}
        {problem === null &&
          (key === null
            ? 'Der Schlüssel gilt nur für diese Browsersitzung.'
            : 'Schlüssel gespeichert, er gilt nur für diese Browsersitzung.')}
      </p>
    </form>
  )
}

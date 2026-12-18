import { useSyncExternalStore } from 'react'

// Der Admin-Schlüssel und ob der Server ihn annimmt. Er liegt im sessionStorage, gilt also nur für diesen
// Tab und ist weg, wenn der Tab zugeht. Aufgebaut wie der Speicher der Einkaufsliste (list/store.ts).

export const ADMIN_KEY_STORAGE = 'foodplanner.adminKey'

type AdminAccess = {
  key: string | null
  /** wrongKey: 401, notConfigured: 503 (auf dem Server fehlt ADMIN_KEY) */
  problem: 'wrongKey' | 'notConfigured' | null
}

let access = load()
const listeners = new Set<() => void>()

function load(): AdminAccess {
  try {
    return { key: sessionStorage.getItem(ADMIN_KEY_STORAGE), problem: null }
  } catch {
    return { key: null, problem: null }
  }
}

function setAccess(next: AdminAccess) {
  access = next
  try {
    if (next.key === null) sessionStorage.removeItem(ADMIN_KEY_STORAGE)
    else sessionStorage.setItem(ADMIN_KEY_STORAGE, next.key)
  } catch {
    // Ohne sessionStorage gilt der Schlüssel nur, bis die Seite neu geladen wird.
  }
  listeners.forEach((listener) => listener())
}

export function getAdminKey(): string | null {
  return access.key
}

export function saveAdminKey(key: string): void {
  // Zeichen wie „€“ kann ein HTTP-Header nicht übertragen, so ein Schlüssel ist also sicher falsch.
  const sendable = /^[\x20-\x7e\xa0-\xff]+$/.test(key)
  setAccess(sendable ? { key, problem: null } : { key: null, problem: 'wrongKey' })
}

/** Der Server hat den Schlüssel abgelehnt. usedKey: der Schlüssel, mit dem gefragt wurde. */
export function reportAccessProblem(status: 401 | 503, usedKey: string | null): void {
  // Eine späte Antwort auf einen alten Schlüssel darf den neuen nicht löschen.
  if (usedKey !== access.key) {
    return
  }
  setAccess(
    status === 401
      ? { key: null, problem: 'wrongKey' }
      : { key: access.key, problem: 'notConfigured' },
  )
}

/** Liest den Schlüssel neu aus dem sessionStorage, für die Tests. */
export function reloadAdminKey(): void {
  setAccess(load())
}

export function useAdminAccess(): AdminAccess {
  return useSyncExternalStore(subscribe, () => access)
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

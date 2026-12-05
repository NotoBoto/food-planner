import { parseStoredList, type LoadResult, type ShoppingList } from './storage'

// Sichern und Laden der Liste als Datei (Spezifikation 7.3). Die Datei enthält genau das gespeicherte
// Objekt, also productKey statt Datenbank-IDs. So lässt sie sich auch in eine andere Installation laden.

/** foodplanner-list-2026-11-30.json, mit dem Datum von heute */
export function exportFileName(today = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  const date = `${today.getFullYear()}-${pad(today.getMonth() + 1)}-${pad(today.getDate())}`
  return `foodplanner-list-${date}.json`
}

/** Lädt die Liste als JSON-Datei herunter. */
export function downloadList(list: ShoppingList): void {
  const blob = new Blob([JSON.stringify(list, null, 2)], { type: 'application/json' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = exportFileName()
  link.click()
  URL.revokeObjectURL(url)
}

/** Liest eine Datei und prüft sie mit demselben Schema wie den gespeicherten Stand. */
export async function readListFile(file: File): Promise<LoadResult> {
  return parseStoredList(await file.text())
}

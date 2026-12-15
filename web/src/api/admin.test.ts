import { http } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { ADMIN_KEY, adminHandlers, problem } from '../test/handlers'
import { server } from '../test/server'
import { choose, fetchReviewCategories, link, none, shouldRetryAdmin } from './admin'
import { ADMIN_KEY_STORAGE, getAdminKey, saveAdminKey } from './adminKey'
import { ApiError } from './errorHandling'

describe('Admin-Aufrufe', () => {
  beforeEach(() => {
    server.use(...adminHandlers())
    saveAdminKey(ADMIN_KEY)
  })

  it('kommen mit 204 ohne Inhalt zurecht', async () => {
    await expect(choose(12, 88)).resolves.toBeUndefined()
    await expect(none(12)).resolves.toBeUndefined()
    await expect(link(70, 'https://world.openfoodfacts.org/product/1')).resolves.toBeUndefined()
  })

  it('löschen mit einer späten 401 auf den alten Schlüssel nicht den neuen', async () => {
    server.use(
      http.get('*/api/v1/admin/review/categories', () => {
        // Während die Anfrage läuft, gibt jemand einen anderen Schlüssel ein.
        saveAdminKey('neuer-schluessel')
        return problem(401, { title: 'Nicht angemeldet' })
      }),
    )
    await expect(fetchReviewCategories()).rejects.toThrow('Nicht angemeldet')
    expect(getAdminKey()).toBe('neuer-schluessel')
    expect(sessionStorage.getItem(ADMIN_KEY_STORAGE)).toBe('neuer-schluessel')
  })
})

describe('shouldRetryAdmin', () => {
  it('wiederholt keine 401 und keine 503, aber andere Serverfehler', () => {
    expect(shouldRetryAdmin(0, new ApiError(401, null))).toBe(false)
    expect(shouldRetryAdmin(0, new ApiError(503, null))).toBe(false)
    expect(shouldRetryAdmin(0, new ApiError(500, null))).toBe(true)
  })
})

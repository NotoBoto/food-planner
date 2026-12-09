import { describe, expect, it } from 'vitest'
import { parseProblem } from './errorHandling'

describe('parseProblem', () => {
  it('behält den Grund einer 409', () => {
    const body = { title: 'Konflikt', status: 409, reason: 'REFUSED_NO_PACKAGE_SIZE' }
    expect(parseProblem(body)).toEqual(body)
  })

  it('ergibt null, wenn kein ProblemDetail kommt', () => {
    expect(parseProblem('<html>')).toBeNull()
  })
})

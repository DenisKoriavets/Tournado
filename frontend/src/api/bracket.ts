import type { Bracket, CheckInResult, GenerateBracketResult, Standings } from '../types/bracket'
import { ApiError, requestJson } from './http'

const tournamentUrl = (tournamentId: string) => `/api/v1/tournaments/${encodeURIComponent(tournamentId)}`

/** US-21: public bracket tree. 404 while the bracket has not been generated yet. */
export function getBracket(tournamentId: string): Promise<Bracket> {
  return requestJson<Bracket>(`${tournamentUrl(tournamentId)}/bracket`, { method: 'GET' })
}

/** US-18: the organizer starts the tournament early (the scheduler does it at start time otherwise). */
export function generateBracket(tournamentId: string): Promise<GenerateBracketResult> {
  return requestJson<GenerateBracketResult>(`${tournamentUrl(tournamentId)}/generate-bracket`, {
    method: 'POST'
  })
}

/** US-16: the captain confirms the team's attendance while check-in is open. */
export function checkInTeam(tournamentId: string, teamId: string): Promise<CheckInResult> {
  return requestJson<CheckInResult>(`${tournamentUrl(tournamentId)}/check-in`, {
    method: 'POST',
    body: JSON.stringify({ teamId })
  })
}

/** US-35: public final placements. */
export function getStandings(tournamentId: string): Promise<Standings> {
  return requestJson<Standings>(`${tournamentUrl(tournamentId)}/standings`, { method: 'GET' })
}

/**
 * US-36: organizer-only CSV report. Fetched as a blob so RFC 7807 errors (403, 409) can be shown
 * instead of navigating the browser to a JSON error page.
 */
export async function downloadStandingsCsv(tournamentId: string, fileBaseName: string): Promise<void> {
  let res: Response
  try {
    res = await fetch(`${tournamentUrl(tournamentId)}/standings/export`, {
      method: 'GET',
      credentials: 'include',
      headers: { Accept: 'text/csv' }
    })
  } catch {
    throw new ApiError({
      title: 'Помилка з’єднання',
      status: 0,
      detail: 'Не вдалося підключитися до сервера Tournado.',
      code: 'NETWORK_ERROR'
    })
  }
  if (!res.ok) {
    let problem = { title: 'Не вдалося експортувати звіт', status: res.status, detail: `Сервер повернув статус ${res.status}.` }
    try {
      const raw = await res.json()
      if (raw && typeof raw === 'object') problem = { ...problem, ...raw }
    } catch {
      // keep the generic message
    }
    throw new ApiError(problem)
  }
  const blob = await res.blob()
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `${fileBaseName}.csv`
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

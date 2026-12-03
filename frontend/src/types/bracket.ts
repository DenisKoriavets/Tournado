import type { MatchStatus } from './matches'
import type { TournamentStatus } from './tournament'

// GET /api/v1/tournaments/{id}/bracket (api-contracts.md §5.3)
export interface BracketTeam {
  id: string
  name: string
}

export interface BracketMatch {
  matchId: string
  matchOrder: number
  status: MatchStatus
  team1: BracketTeam | null
  team2: BracketTeam | null
  winnerTeamId: string | null
  isBye: boolean
  team1Score: number | null
  team2Score: number | null
}

export interface BracketRound {
  roundNumber: number
  roundName: string
  matches: BracketMatch[]
}

export interface Bracket {
  tournamentId: string
  status: TournamentStatus
  rounds: BracketRound[]
}

// POST /api/v1/tournaments/{id}/generate-bracket (§5.2)
export interface GenerateBracketResult {
  bracketId: string
  totalRounds: number
  activeTeamsCount: number
  byesAssignedCount: number
  firstRoundMatchesCount: number
}

// GET /api/v1/tournaments/{id}/standings (§9.1)
export interface Standings {
  tournamentId: string
  standings: { place: number; teamName: string }[]
}

// POST /api/v1/tournaments/{id}/check-in (§5.1)
export interface CheckInResult {
  status: 'CHECKED_IN'
  checkedInAt: string
}

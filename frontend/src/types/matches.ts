import type { Discipline } from './tournament'

export type MatchStatus =
  | 'PENDING'
  | 'READY_CHECK'
  | 'PICK_BAN'
  | 'IN_PROGRESS'
  | 'COMPLETED'
  | 'FORFEIT'
  | 'DISPUTED'

export interface MatchTeamState {
  id: string
  name: string | null
  isReady: boolean
}

export interface BannedMap {
  mapName: string
  bannedByTeamId: string
  order: number
}

export interface MatchCredentials {
  discipline: Discipline
  cs2ConnectString: string | null
  brawlStarsCode: string | null
  chessGameUrl: string | null
  decidedMap: string | null
}

export interface MatchRoom {
  matchId: string
  status: MatchStatus
  discipline: Discipline
  readyDeadlineAt: string | null
  banDeadlineAt: string | null
  team1: MatchTeamState
  team2: MatchTeamState
  currentBanTurnTeamId: string | null
  bannedMaps: BannedMap[]
  remainingMaps: string[]
  decidedMap: string | null
  credentials: MatchCredentials | null
  ownResultReported?: boolean
}

// US-29: POST /api/v1/matches/{id}/chess/sync response (api-contracts.md §7.2)
export interface ChessSyncResult {
  externalGameUrl: string | null
  whiteScore: number | null
  blackScore: number | null
  winnerTeamId: string | null
  status: 'IMPORTED' | 'PENDING_RESULT' | 'DRAW' | 'UNAVAILABLE'
}

// /topic/tournaments/{id}/dashboard payload (api-contracts.md §3.1)
export interface DashboardEvent {
  type: 'DISPUTE_OPENED' | 'DISPUTE_AI_ANALYZED' | 'DISPUTE_RESOLVED' | 'CHESS_SYNC_UNAVAILABLE'
  tournamentId: string
  matchId: string | null
  disputeId: string | null
  openDisputesCount: number
  occurredAt: string
}

export interface ReadyState {
  isReady: boolean
}

// US-27 / US-28: POST /api/v1/matches/{id}/scores response (api-contracts.md §7.1)
export interface SubmitScoreResult {
  matchStatus: MatchStatus
  winnerTeamId: string | null
  bothSubmitted: boolean
  scoresMatched: boolean
}

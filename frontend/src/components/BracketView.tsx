import React, { useCallback, useEffect, useState } from 'react'
import { downloadStandingsCsv, generateBracket, getBracket, getStandings } from '../api/bracket'
import { ApiError } from '../api/http'
import { useRealtimeTopic } from '../api/realtime'
import type { Bracket, BracketMatch, Standings } from '../types/bracket'
import type { MatchStatus } from '../types/matches'
import type { ProblemDetail, Tournament } from '../types/tournament'
import { AlertCircleIcon, CrownIcon, DownloadIcon, TrophyIcon, ZapIcon } from './icons/Icons'

const MATCH_STATUS_LABELS: Record<MatchStatus, string> = {
  PENDING: 'Очікується',
  READY_CHECK: 'Ready Check',
  PICK_BAN: 'Бан карт',
  IN_PROGRESS: 'Триває',
  COMPLETED: 'Завершено',
  FORFEIT: 'Тех. поразка',
  DISPUTED: 'Спір'
}

const STATUS_PILL: Record<MatchStatus, string> = {
  PENDING: 'bg-slate-800 text-slate-400 border-slate-700',
  READY_CHECK: 'bg-amber-500/10 text-amber-300 border-amber-500/30',
  PICK_BAN: 'bg-amber-500/10 text-amber-300 border-amber-500/30',
  IN_PROGRESS: 'bg-orange-500/10 text-orange-300 border-orange-500/30',
  COMPLETED: 'bg-emerald-500/10 text-emerald-300 border-emerald-500/30',
  FORFEIT: 'bg-slate-700/40 text-slate-300 border-slate-600',
  DISPUTED: 'bg-rose-600/20 text-rose-300 border-rose-500/60'
}

const FALLBACK_POLL_MS = 20000

interface BracketViewProps {
  tournament: Tournament
  isOrganizer: boolean
  /** Team ids the viewer plays for, used to highlight "your" matches. */
  myTeamIds: Set<string>
  canOpenMatches: boolean
  onOpenMatch: (matchId: string) => void
  /** Organizer only: a disputed match opens its dispute card (US-31). */
  disputeIdByMatchId: Map<string, string>
  onOpenDispute: (disputeId: string) => void
  onTournamentChanged: () => void
}

export const BracketView: React.FC<BracketViewProps> = ({
  tournament,
  isOrganizer,
  myTeamIds,
  canOpenMatches,
  onOpenMatch,
  disputeIdByMatchId,
  onOpenDispute,
  onTournamentChanged
}) => {
  const [bracket, setBracket] = useState<Bracket | null>(null)
  const [notGenerated, setNotGenerated] = useState(false)
  const [loadError, setLoadError] = useState<ProblemDetail | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [standings, setStandings] = useState<Standings | null>(null)
  const [actionError, setActionError] = useState<ProblemDetail | null>(null)
  const [isGenerating, setIsGenerating] = useState(false)
  const [isExporting, setIsExporting] = useState(false)
  const [nonce, setNonce] = useState(0)

  const reload = useCallback(() => setNonce((n) => n + 1), [])

  useEffect(() => {
    let cancelled = false
    const load = async () => {
      try {
        const data = await getBracket(tournament.id)
        if (cancelled) return
        // api-contracts.md §5.3: before generation the endpoint answers 200 with `rounds: []`.
        const isEmpty = data.rounds.length === 0
        setBracket(isEmpty ? null : data)
        setNotGenerated(isEmpty)
        setLoadError(null)
        if (data.status === 'COMPLETED') {
          const result = await getStandings(tournament.id).catch(() => null)
          if (!cancelled) setStandings(result)
        }
      } catch (err: unknown) {
        if (cancelled) return
        if (err instanceof ApiError && err.problem.status === 404) {
          setNotGenerated(true)
          setBracket(null)
        } else {
          setLoadError(
            err instanceof ApiError
              ? err.problem
              : { title: 'Помилка', status: 0, detail: 'Не вдалося завантажити турнірну сітку.' }
          )
        }
      } finally {
        if (!cancelled) setIsLoading(false)
      }
    }
    void load()
    const interval = window.setInterval(() => void load(), FALLBACK_POLL_MS)
    return () => {
      cancelled = true
      window.clearInterval(interval)
    }
  }, [tournament.id, nonce])

  // US-21 / ADR-0005: the bracket refreshes live when a match starts, closes or a bye cascades.
  useRealtimeTopic(`/topic/tournaments/${tournament.id}/bracket`, () => {
    reload()
    onTournamentChanged()
  })

  const handleGenerate = async () => {
    setActionError(null)
    setIsGenerating(true)
    try {
      await generateBracket(tournament.id)
      reload()
      onTournamentChanged()
    } catch (err: unknown) {
      setActionError(
        err instanceof ApiError
          ? err.problem
          : { title: 'Помилка', status: 0, detail: 'Не вдалося згенерувати сітку.' }
      )
    } finally {
      setIsGenerating(false)
    }
  }

  const handleExport = async () => {
    setActionError(null)
    setIsExporting(true)
    try {
      await downloadStandingsCsv(tournament.id, `tournado-${tournament.publicSlug || tournament.id}-results`)
    } catch (err: unknown) {
      setActionError(
        err instanceof ApiError
          ? err.problem
          : { title: 'Помилка', status: 0, detail: 'Не вдалося експортувати звіт.' }
      )
    } finally {
      setIsExporting(false)
    }
  }

  if (isLoading) {
    return <div className="h-48 rounded-xl bg-[#0B0E14] border border-[#1E2536] animate-pulse" />
  }

  return (
    <div className="space-y-5">
      {actionError && (
        <div role="alert" className="p-3.5 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-200 flex items-start gap-2.5">
          <AlertCircleIcon className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
          <div>
            <div className="font-bold text-rose-300">{actionError.title}</div>
            <div className="mt-0.5">{actionError.detail}</div>
          </div>
        </div>
      )}

      {standings && standings.standings.length > 0 && (
        <div className="p-4 rounded-xl bg-[#0B0E14] border border-amber-500/30 space-y-3">
          <div className="flex items-center justify-between gap-3">
            <h3 className="text-xs font-mono uppercase tracking-wider text-amber-300 flex items-center gap-1.5">
              <TrophyIcon className="w-4 h-4" />
              <span>Підсумкові місця</span>
            </h3>
            {isOrganizer && (
              <button
                type="button"
                onClick={handleExport}
                disabled={isExporting}
                className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 disabled:opacity-60 text-[11px] font-semibold text-slate-200 transition flex items-center gap-1.5 cursor-pointer"
              >
                <DownloadIcon className="w-3.5 h-3.5" />
                <span>{isExporting ? 'Експорт...' : 'Експорт у CSV'}</span>
              </button>
            )}
          </div>
          <ol className="space-y-1.5">
            {standings.standings.map((item) => (
              <li
                key={`${item.place}-${item.teamName}`}
                className="flex items-center gap-3 px-3 py-2 rounded-lg bg-[#121620] border border-[#1E2536]"
              >
                <span
                  className={`w-7 h-7 rounded-full flex items-center justify-center text-xs font-extrabold ${
                    item.place === 1
                      ? 'bg-amber-400 text-slate-950'
                      : item.place === 2
                        ? 'bg-slate-300 text-slate-900'
                        : 'bg-orange-800 text-orange-100'
                  }`}
                >
                  {item.place}
                </span>
                <span className="text-sm font-bold text-white truncate">{item.teamName}</span>
                {item.place === 1 && <CrownIcon className="w-4 h-4 text-amber-400 shrink-0" />}
              </li>
            ))}
          </ol>
        </div>
      )}

      {bracket?.status === 'COMPLETED' && standings && standings.standings.length === 0 && (
        <div className="p-4 rounded-xl bg-[#0B0E14] border border-[#1E2536] text-xs text-slate-400">
          Турнір завершено без призерів: фінал закрито технічною поразкою обох команд.
        </div>
      )}

      {loadError ? (
        <div className="p-4 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-200">
          {loadError.detail}
        </div>
      ) : notGenerated || !bracket ? (
        <div className="p-5 rounded-xl bg-[#0B0E14] border border-[#1E2536] text-center space-y-3">
          <p className="text-xs text-slate-400">
            Сітка з’явиться на початку турніру: система випадково розставить команди, що пройшли
            Check-in, і за потреби призначить технічні проходи (Bye).
          </p>
          {isOrganizer && tournament.status === 'CHECK_IN_ACTIVE' && (
            <button
              type="button"
              onClick={handleGenerate}
              disabled={isGenerating}
              className="px-4 py-2 rounded-xl bg-orange-500 hover:bg-orange-400 disabled:bg-slate-800 disabled:text-slate-500 text-white text-xs font-bold transition inline-flex items-center gap-1.5 cursor-pointer"
            >
              <ZapIcon className="w-3.5 h-3.5" />
              <span>{isGenerating ? 'Генерація...' : 'Закрити Check-in і згенерувати сітку'}</span>
            </button>
          )}
        </div>
      ) : (
        <div className="overflow-x-auto pb-2 -mx-1 px-1">
          <div className="flex gap-4 min-w-max">
            {bracket.rounds.map((round) => (
              <div key={round.roundNumber} className="w-56 shrink-0 flex flex-col">
                <div className="text-[11px] font-mono uppercase tracking-wider text-slate-400 mb-2">
                  {roundLabel(round.roundNumber, bracket.rounds.length)}
                </div>
                <div className="flex-1 flex flex-col justify-around gap-3">
                  {round.matches.map((match) => (
                    <BracketMatchCard
                      key={match.matchId}
                      match={match}
                      isFirstRound={round.roundNumber === 1}
                      isMine={Boolean(
                        (match.team1 && myTeamIds.has(match.team1.id)) ||
                          (match.team2 && myTeamIds.has(match.team2.id))
                      )}
                      onClick={resolveClick(match)}
                    />
                  ))}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  )

  function resolveClick(match: BracketMatch): (() => void) | undefined {
    const disputeId = disputeIdByMatchId.get(match.matchId)
    if (isOrganizer && match.status === 'DISPUTED' && disputeId) {
      return () => onOpenDispute(disputeId)
    }
    if (!canOpenMatches || match.isBye || !match.team1 || !match.team2) return undefined
    return () => onOpenMatch(match.matchId)
  }
}

function roundLabel(roundNumber: number, totalRounds: number): string {
  const fromEnd = totalRounds - roundNumber
  if (fromEnd === 0) return 'Фінал'
  if (fromEnd === 1) return 'Півфінал'
  if (fromEnd === 2) return 'Чвертьфінал'
  return `1/${2 ** fromEnd} фіналу`
}

const BracketMatchCard: React.FC<{
  match: BracketMatch
  isFirstRound: boolean
  isMine: boolean
  onClick?: () => void
}> = ({ match, isFirstRound, isMine, onClick }) => {
  const rows = [
    { team: match.team1, score: match.team1Score },
    { team: match.team2, score: match.team2Score }
  ]
  const content = (
    <>
      <div className="flex items-center justify-between gap-2 px-2.5 pt-2">
        <span className="text-[10px] font-mono text-slate-500">#{match.matchOrder}</span>
        <span className={`px-1.5 py-0.5 rounded border text-[9px] font-mono font-bold ${STATUS_PILL[match.status]}`}>
          {match.isBye ? 'Bye' : MATCH_STATUS_LABELS[match.status]}
        </span>
      </div>
      <div className="p-2 space-y-1">
        {rows.map(({ team, score }, idx) => {
          const isWinner = Boolean(team && match.winnerTeamId === team.id)
          return (
            <div
              key={idx}
              className={`flex items-center justify-between gap-2 px-2 py-1.5 rounded-md text-xs ${
                isWinner ? 'bg-emerald-500/10 text-emerald-200 font-bold' : 'bg-[#121620] text-slate-200'
              }`}
            >
              <span className={`truncate ${team ? '' : 'italic text-slate-500 font-normal'}`}>
                {team
                  ? team.name
                  : match.isBye
                    ? 'Технічний прохід'
                    : isFirstRound
                      ? '—'
                      : 'Очікується переможець'}
              </span>
              {score !== null && <span className="font-mono shrink-0">{score}</span>}
            </div>
          )
        })}
      </div>
    </>
  )

  const frame = `w-full text-left rounded-lg border transition ${
    match.status === 'DISPUTED'
      ? 'border-rose-500/70 bg-rose-950/30'
      : isMine
        ? 'border-orange-500/60 bg-[#181F2E]'
        : 'border-[#1E2536] bg-[#0B0E14]'
  }`

  return onClick ? (
    <button
      type="button"
      onClick={onClick}
      className={`${frame} hover:border-orange-400 cursor-pointer`}
      aria-label={`Матч ${match.team1?.name ?? '—'} проти ${match.team2?.name ?? '—'}`}
    >
      {content}
    </button>
  ) : (
    <div className={frame}>{content}</div>
  )
}

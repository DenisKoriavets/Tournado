import React, { useCallback, useEffect, useRef, useState } from 'react'
import { banMatchMap, getMatchRoom, markMatchReady, syncChessMatch } from '../api/matches'
import { ApiError } from '../api/http'
import { useRealtimeTopic } from '../api/realtime'
import { getTeamById } from '../api/teams'
import { useAuth } from '../context/AuthContext'
import type { MatchRoom } from '../types/matches'
import type { TeamDetails } from '../types/teams'
import { DISCIPLINE_CONFIG, type ProblemDetail } from '../types/tournament'
import { DisciplineLogo } from './DisciplineLogo'
import { OpenDisputeDialog } from './OpenDisputeDialog'
import { ScoreEntryForm } from './ScoreEntryForm'
import {
  AlertCircleIcon,
  CheckIcon,
  ClockIcon,
  CloseIcon,
  CopyIcon,
  CrownIcon,
  GamepadIcon,
  ServerIcon,
  ShieldIcon,
  UsersIcon
} from './icons/Icons'

export interface MatchRoomModalProps {
  matchId: string | null
  onClose: () => void
}

const STATUS_LABELS: Record<MatchRoom['status'], string> = {
  PENDING: 'Очікування кімнати',
  READY_CHECK: 'Ready Check',
  PICK_BAN: 'Вибір/бан карт',
  IN_PROGRESS: 'Матч триває',
  COMPLETED: 'Завершено',
  FORFEIT: 'Технічна поразка',
  DISPUTED: 'Спір'
}

// Live updates arrive over STOMP; polling is only a safety net for a dropped connection.
const REFRESH_INTERVAL_MS = 10000

const CHESS_SYNC_MESSAGES: Record<string, string> = {
  PENDING_RESULT: 'Партію ще не знайдено в архіві Chess.com. Система перевірятиме її автоматично.',
  DRAW: 'Партія завершилась нічиєю. Організатор турніру визначить подальші дії.',
  UNAVAILABLE: 'Архів Chess.com зараз недоступний. Спробуйте пізніше.'
}

/** Seconds left until an ISO deadline, ticking once per second; null when there is no deadline. */
function useSecondsLeft(deadline: string | null): number | null {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    if (!deadline) return
    const interval = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(interval)
  }, [deadline])
  if (!deadline) return null
  return Math.max(0, Math.ceil((new Date(deadline).getTime() - now) / 1000))
}

function formatCountdown(seconds: number): string {
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${m}:${s.toString().padStart(2, '0')}`
}

const Countdown: React.FC<{ deadline: string | null; label: string }> = ({ deadline, label }) => {
  const seconds = useSecondsLeft(deadline)
  if (seconds === null) return null
  return (
    <span
      className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg border text-xs font-mono font-bold ${
        seconds <= 10
          ? 'bg-rose-500/10 border-rose-500/40 text-rose-300'
          : 'bg-[#121620] border-[#263147] text-slate-200'
      }`}
      aria-label={`${label}: ${formatCountdown(seconds)}`}
    >
      <ClockIcon className="w-3.5 h-3.5" />
      {formatCountdown(seconds)}
    </span>
  )
}

interface RoomBundle {
  room: MatchRoom
  team1: TeamDetails | null
  team2: TeamDetails | null
}

async function fetchRoomBundle(matchId: string): Promise<RoomBundle> {
  const room = await getMatchRoom(matchId)
  const [team1, team2] = await Promise.all([
    getTeamById(room.team1.id).catch(() => null),
    getTeamById(room.team2.id).catch(() => null)
  ])
  return { room, team1, team2 }
}

export const MatchRoomModal: React.FC<MatchRoomModalProps> = ({ matchId, onClose }) => {
  if (!matchId) return null
  return <MatchRoomContent key={matchId} matchId={matchId} onClose={onClose} />
}

const MatchRoomContent: React.FC<{ matchId: string; onClose: () => void }> = ({ matchId, onClose }) => {
  const { user, openAuthModal } = useAuth()
  const [room, setRoom] = useState<MatchRoom | null>(null)
  const [team1Details, setTeam1Details] = useState<TeamDetails | null>(null)
  const [team2Details, setTeam2Details] = useState<TeamDetails | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [loadError, setLoadError] = useState<ProblemDetail | null>(null)
  const [actionError, setActionError] = useState<ProblemDetail | null>(null)
  const [isSubmittingReady, setIsSubmittingReady] = useState(false)
  const [banningMap, setBanningMap] = useState<string | null>(null)
  const [copiedField, setCopiedField] = useState<string | null>(null)
  const [isDisputeDialogOpen, setIsDisputeDialogOpen] = useState(false)
  const [disputeOpenedNotice, setDisputeOpenedNotice] = useState(false)
  const [isSyncingChess, setIsSyncingChess] = useState(false)
  const [chessSyncMessage, setChessSyncMessage] = useState<string | null>(null)
  const hasRoomRef = useRef(false)

  const applyBundle = useCallback((bundle: RoomBundle) => {
    setRoom(bundle.room)
    hasRoomRef.current = true
    setLoadError(null)
    if (bundle.team1) setTeam1Details(bundle.team1)
    if (bundle.team2) setTeam2Details(bundle.team2)
  }, [])

  const applyLoadError = useCallback(
    (err: unknown) => {
      // A failed background poll keeps the last known room on screen.
      if (hasRoomRef.current) return
      if (err instanceof ApiError) {
        if (err.problem.status === 401) {
          openAuthModal('Увійдіть, щоб переглянути Match Room.')
        }
        setLoadError(err.problem)
      } else {
        setLoadError({
          title: 'Помилка завантаження',
          status: 500,
          detail: 'Не вдалося завантажити кімнату матчу.'
        })
      }
    },
    [openAuthModal]
  )

  /** Manual refresh after user actions (ready, score, dispute). */
  const loadRoom = useCallback(async () => {
    try {
      applyBundle(await fetchRoomBundle(matchId))
    } catch (err: unknown) {
      applyLoadError(err)
    }
  }, [matchId, applyBundle, applyLoadError])

  // Capture phase + stopPropagation: Escape closes only the room, not the tournament drawer under it.
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return
      e.stopPropagation()
      onClose()
    }
    window.addEventListener('keydown', handleKeyDown, true)
    return () => window.removeEventListener('keydown', handleKeyDown, true)
  }, [onClose])

  // US-23 / US-25: the opponent's ready click and bans appear without reloading. Subscribed only once
  // the room loaded, i.e. the viewer is a participant or the organizer (the broker rejects others).
  useRealtimeTopic(room ? `/topic/matches/${matchId}/room` : null, () => void loadRoom())

  // Initial load + polling. State is only set after an await (react-hooks/set-state-in-effect),
  // and isLoading starts as true, so nothing is set synchronously in the effect body.
  useEffect(() => {
    let cancelled = false
    const refresh = async () => {
      try {
        const bundle = await fetchRoomBundle(matchId)
        if (!cancelled) applyBundle(bundle)
      } catch (err: unknown) {
        if (!cancelled) applyLoadError(err)
      } finally {
        if (!cancelled) setIsLoading(false)
      }
    }
    void refresh()
    const interval = window.setInterval(() => void refresh(), REFRESH_INTERVAL_MS)
    return () => {
      cancelled = true
      window.clearInterval(interval)
    }
  }, [matchId, applyBundle, applyLoadError])

  const handleReady = async () => {
    setActionError(null)
    setIsSubmittingReady(true)
    try {
      await markMatchReady(matchId)
      await loadRoom()
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setActionError(err.problem)
      }
    } finally {
      setIsSubmittingReady(false)
    }
  }

  const handleBan = async (mapName: string) => {
    setActionError(null)
    setBanningMap(mapName)
    try {
      const updated = await banMatchMap(matchId, mapName)
      setRoom(updated)
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setActionError(err.problem)
      }
    } finally {
      setBanningMap(null)
    }
  }

  const handleChessSync = async () => {
    setActionError(null)
    setChessSyncMessage(null)
    setIsSyncingChess(true)
    try {
      const result = await syncChessMatch(matchId)
      if (result.status === 'IMPORTED') {
        await loadRoom()
      } else {
        setChessSyncMessage(CHESS_SYNC_MESSAGES[result.status] ?? null)
        if (result.status === 'DRAW') await loadRoom()
      }
    } catch (err: unknown) {
      if (err instanceof ApiError) setActionError(err.problem)
    } finally {
      setIsSyncingChess(false)
    }
  }

  const handleCopy = async (field: string, value: string) => {
    try {
      await navigator.clipboard.writeText(value)
      setCopiedField(field)
      setTimeout(() => setCopiedField(null), 2000)
    } catch {
      // clipboard fallback ignored
    }
  }

  if (isLoading) {
    return (
      <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm animate-fadeIn">
        <div className="w-full max-w-3xl h-72 rounded-2xl bg-[#121620] border border-[#1E2536] animate-pulse" />
      </div>
    )
  }

  if (loadError || !room) {
    return (
      <div
        className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm animate-fadeIn"
        role="dialog"
        aria-modal="true"
      >
        <div className="absolute inset-0" onClick={onClose} />
        <div className="relative w-full max-w-md bg-[#121620] border border-[#1E2536] rounded-2xl shadow-2xl p-6 space-y-4 text-center animate-scaleIn">
          <AlertCircleIcon className="w-10 h-10 text-rose-400 mx-auto" />
          <h3 className="text-base font-bold text-white">{loadError?.title ?? 'Match Room недоступна'}</h3>
          <p className="text-xs text-slate-400">{loadError?.detail ?? 'Не вдалося знайти цей матч.'}</p>
          <button
            type="button"
            onClick={onClose}
            className="px-5 py-2.5 rounded-xl bg-orange-500 hover:bg-orange-400 text-white text-xs font-bold transition cursor-pointer"
          >
            Закрити
          </button>
        </div>
      </div>
    )
  }

  const discipline = DISCIPLINE_CONFIG[room.discipline]
  const isCaptain1 = Boolean(user && team1Details && user.id === team1Details.captainId)
  const isCaptain2 = Boolean(user && team2Details && user.id === team2Details.captainId)
  const myTeamId = isCaptain1 ? room.team1.id : isCaptain2 ? room.team2.id : null
  const myTeamReady = isCaptain1 ? room.team1.isReady : isCaptain2 ? room.team2.isReady : null
  const canMarkReady =
    Boolean(myTeamId) &&
    !myTeamReady &&
    (room.status === 'PENDING' || room.status === 'READY_CHECK')
  const isMyBanTurn = room.status === 'PICK_BAN' && myTeamId !== null && myTeamId === room.currentBanTurnTeamId
  const vetoApplies = room.discipline !== 'CHESS'
  const showVetoSection = vetoApplies && (room.status === 'PICK_BAN' || room.bannedMaps.length > 0 || Boolean(room.decidedMap))
  const allMapTiles = [...room.bannedMaps.map((b) => b.mapName), ...room.remainingMaps]
  const teamNameById = (teamId: string | null) =>
    teamId === room.team1.id ? room.team1.name : teamId === room.team2.id ? room.team2.name : null
  const cs2ConnectString = room.credentials?.cs2ConnectString ?? null
  const brawlStarsCode = room.credentials?.brawlStarsCode ?? null
  const chessGameUrl = room.credentials?.chessGameUrl ?? null
  const showScoreEntry = room.status === 'IN_PROGRESS' && room.discipline !== 'CHESS' && myTeamId !== null

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 overflow-y-auto bg-black/75 backdrop-blur-sm animate-fadeIn"
      role="dialog"
      aria-modal="true"
    >
      <div className="absolute inset-0" onClick={onClose} />

      <div className="relative w-full max-w-3xl bg-[#121620] border border-[#1E2536] rounded-2xl shadow-2xl overflow-hidden my-8 animate-scaleIn">
        <div className="p-6 border-b border-[#1E2536] bg-[#0E121A] flex items-center justify-between gap-4">
          <div className="flex items-center gap-3 min-w-0">
            <DisciplineLogo discipline={room.discipline} className="w-11 h-11 rounded-xl shrink-0" />
            <div className="min-w-0">
              <h2 className="text-lg font-extrabold text-white tracking-tight">Match Room</h2>
              <p className="text-xs text-slate-400">{discipline.name} | {discipline.formatLabel}</p>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <span className="px-3 py-1 rounded-full border border-orange-500/30 bg-orange-500/10 text-orange-400 text-[11px] font-mono font-bold">
              {room.discipline === 'CHESS' && room.status === 'IN_PROGRESS'
                ? 'Очікується результат'
                : STATUS_LABELS[room.status]}
            </span>
            <button
              type="button"
              onClick={onClose}
              className="text-slate-400 hover:text-white p-2 rounded-lg hover:bg-slate-800 transition"
              aria-label="Закрити Match Room"
            >
              <CloseIcon className="w-5 h-5" />
            </button>
          </div>
        </div>

        <div className="p-6 space-y-6 max-h-[75vh] overflow-y-auto">
          {actionError && (
            <div className="p-3.5 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-200 flex items-start gap-2.5">
              <AlertCircleIcon className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
              <div>
                <div className="font-bold text-rose-300">{actionError.title}</div>
                <div className="mt-0.5">{actionError.detail}</div>
              </div>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <TeamPanel
              team={room.team1}
              details={team1Details}
              isCaptainView={isCaptain1}
            />
            <TeamPanel
              team={room.team2}
              details={team2Details}
              isCaptainView={isCaptain2}
            />
          </div>

          {(room.status === 'PENDING' || room.status === 'READY_CHECK') && (
            <div className="p-4 rounded-xl bg-[#0B0E14] border border-[#1E2536] flex items-center justify-between gap-3 flex-wrap">
              <div className="flex items-center gap-2 text-xs text-slate-400 flex-wrap">
                <Countdown deadline={room.readyDeadlineAt} label="До кінця Ready Check" />
                <span>
                  Обидва капітани мають підтвердити готовність. Хто не встигне, отримає технічну поразку.
                </span>
              </div>
              {canMarkReady ? (
                <button
                  type="button"
                  onClick={handleReady}
                  disabled={isSubmittingReady}
                  className="px-4 py-2 rounded-xl bg-orange-500 hover:bg-orange-400 disabled:bg-slate-800 disabled:text-slate-500 text-white text-xs font-bold transition flex items-center gap-1.5 cursor-pointer"
                >
                  <CheckIcon className="w-3.5 h-3.5" />
                  <span>{isSubmittingReady ? 'Підтвердження...' : 'Я готовий'}</span>
                </button>
              ) : myTeamReady ? (
                <span className="text-xs font-mono text-emerald-400">Ваша команда вже готова</span>
              ) : (
                <span className="text-xs font-mono text-slate-500">Лише капітан може підтвердити готовність</span>
              )}
            </div>
          )}

          {showVetoSection && (
            <div className="space-y-3">
              <div className="flex items-center justify-between">
                <h3 className="text-xs font-mono uppercase tracking-wider text-slate-400 flex items-center gap-1.5">
                  <ShieldIcon className="w-3.5 h-3.5 text-orange-400" />
                  <span>Map Veto</span>
                </h3>
                {room.status === 'PICK_BAN' && (
                  <span className="flex items-center gap-2 text-xs font-mono text-orange-400">
                    <span>
                      {isMyBanTurn ? 'Ваш хід' : `Хід: ${teamNameById(room.currentBanTurnTeamId) ?? '—'}`}
                    </span>
                    <Countdown deadline={room.banDeadlineAt} label="До кінця ходу" />
                  </span>
                )}
              </div>

              <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
                {allMapTiles.map((mapName) => {
                  const ban = room.bannedMaps.find((b) => b.mapName === mapName)
                  const isDecided = room.decidedMap === mapName
                  return (
                    <div
                      key={mapName}
                      className={`p-3 rounded-xl border flex flex-col gap-2 ${
                        ban
                          ? 'bg-rose-500/5 border-rose-500/30'
                          : isDecided
                            ? 'bg-emerald-500/10 border-emerald-500/40'
                            : 'bg-[#0B0E14] border-[#1E2536]'
                      }`}
                    >
                      <span
                        className={`text-sm font-bold ${ban ? 'text-rose-300 line-through' : 'text-white'}`}
                      >
                        {mapName}
                      </span>
                      {ban ? (
                        <span className="text-[10px] font-mono text-rose-400">
                          Забанено: {teamNameById(ban.bannedByTeamId) ?? '—'}
                        </span>
                      ) : isDecided ? (
                        <span className="text-[10px] font-mono text-emerald-400">Ігрова карта</span>
                      ) : (
                        <button
                          type="button"
                          onClick={() => handleBan(mapName)}
                          disabled={!isMyBanTurn || banningMap !== null}
                          className="px-2.5 py-1.5 rounded-lg bg-slate-800 hover:bg-rose-600 disabled:bg-slate-900 disabled:text-slate-600 text-white text-[11px] font-semibold transition cursor-pointer disabled:cursor-not-allowed"
                        >
                          {banningMap === mapName ? 'Банимо...' : 'Викреслити'}
                        </button>
                      )}
                    </div>
                  )
                })}
              </div>
            </div>
          )}

          {room.status === 'IN_PROGRESS' && room.credentials && (
            <div className="p-4 rounded-xl bg-[#0B0E14] border border-amber-900/40 space-y-3">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold uppercase tracking-wider text-amber-400 flex items-center gap-1.5">
                  <GamepadIcon className="w-4 h-4" />
                  <span>Підключення до гри</span>
                </span>
                {room.decidedMap && (
                  <span className="text-[11px] font-mono text-slate-400">Карта: {room.decidedMap}</span>
                )}
              </div>

              {room.discipline === 'CS2' && cs2ConnectString && (
                <div className="space-y-2">
                  <div className="p-3 bg-black/80 rounded-lg border border-amber-900/40 font-mono text-xs text-amber-300 select-all break-all flex items-center gap-2">
                    <ServerIcon className="w-3.5 h-3.5 shrink-0" />
                    <span>{cs2ConnectString}</span>
                  </div>
                  <button
                    type="button"
                    onClick={() => handleCopy('cs2', cs2ConnectString)}
                    className="w-full py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-xs font-semibold text-slate-200 transition flex items-center justify-center gap-1.5 cursor-pointer"
                  >
                    {copiedField === 'cs2' ? (
                      <CheckIcon className="w-3.5 h-3.5 text-emerald-400" />
                    ) : (
                      <CopyIcon className="w-3.5 h-3.5" />
                    )}
                    <span>{copiedField === 'cs2' ? 'Скопійовано!' : 'Копіювати connect IP'}</span>
                  </button>
                </div>
              )}

              {room.discipline === 'BRAWL_STARS' && brawlStarsCode && (
                <div className="space-y-2">
                  <div className="p-3 bg-black/80 rounded-lg border border-amber-900/40 font-mono text-sm text-amber-300 select-all text-center tracking-widest">
                    {brawlStarsCode}
                  </div>
                  <button
                    type="button"
                    onClick={() => handleCopy('brawl', brawlStarsCode)}
                    className="w-full py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-xs font-semibold text-slate-200 transition flex items-center justify-center gap-1.5 cursor-pointer"
                  >
                    {copiedField === 'brawl' ? (
                      <CheckIcon className="w-3.5 h-3.5 text-emerald-400" />
                    ) : (
                      <CopyIcon className="w-3.5 h-3.5" />
                    )}
                    <span>{copiedField === 'brawl' ? 'Скопійовано!' : 'Копіювати код кімнати'}</span>
                  </button>
                </div>
              )}

              {room.discipline === 'CHESS' && chessGameUrl && (
                <a
                  href={chessGameUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="w-full py-2.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-xs font-bold text-white transition flex items-center justify-center gap-1.5"
                >
                  <span>Перейти до партії на Chess.com</span>
                </a>
              )}
            </div>
          )}

          {room.status === 'DISPUTED' && (
            <div role="status" className="p-4 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-200 flex items-start gap-2">
              <ShieldIcon className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
              <span>
                У матчі відкрито спір. Просування по сітці зупинено до рішення організатора турніру.
              </span>
            </div>
          )}

          {disputeOpenedNotice && room.status !== 'DISPUTED' && (
            <div role="status" className="p-4 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-200">
              Спір відкрито — організатор розгляне його найближчим часом.
            </div>
          )}

          {showScoreEntry && !disputeOpenedNotice && (
            <ScoreEntryForm
              matchId={matchId}
              team1Id={room.team1.id}
              team2Id={room.team2.id}
              team1Name={room.team1.name ?? 'Команда 1'}
              team2Name={room.team2.name ?? 'Команда 2'}
              onMatchCompleted={() => void loadRoom()}
              onRoomOutdated={() => void loadRoom()}
              onOpenDispute={() => setIsDisputeDialogOpen(true)}
            />
          )}

          {room.status === 'IN_PROGRESS' && room.discipline === 'CHESS' && (
            <div className="p-4 rounded-xl bg-[#0B0E14] border border-[#1E2536] space-y-3">
              <p className="text-xs text-slate-400">
                Результат імпортується автоматично з публічного архіву Chess.com за нікнеймами з
                профілів гравців, вводити рахунок не потрібно. Після партії можна перевірити одразу.
              </p>
              {chessSyncMessage && (
                <p role="status" className="text-xs text-amber-300">
                  {chessSyncMessage}
                </p>
              )}
              <button
                type="button"
                onClick={handleChessSync}
                disabled={isSyncingChess}
                className="px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 disabled:bg-slate-800 disabled:text-slate-500 text-white text-xs font-bold transition cursor-pointer"
              >
                {isSyncingChess ? 'Перевіряємо архів...' : 'Перевірити результат зараз'}
              </button>
            </div>
          )}

          {(room.status === 'COMPLETED' || room.status === 'FORFEIT') && (
            <div role="status" className="p-4 rounded-xl bg-emerald-500/10 border border-emerald-500/30 text-xs text-emerald-200">
              {room.status === 'FORFEIT'
                ? 'Матч закрито технічною поразкою.'
                : 'Матч завершено. Рахунок і переможця видно в турнірній сітці.'}
            </div>
          )}
        </div>
      </div>

      {isDisputeDialogOpen && (
        <OpenDisputeDialog
          matchId={matchId}
          onClose={() => setIsDisputeDialogOpen(false)}
          onOpened={() => {
            setIsDisputeDialogOpen(false)
            setDisputeOpenedNotice(true)
            void loadRoom()
          }}
        />
      )}
    </div>
  )
}

const TeamPanel: React.FC<{
  team: MatchRoom['team1']
  details: TeamDetails | null
  isCaptainView: boolean
}> = ({ team, details, isCaptainView }) => (
  <div
    className={`p-4 rounded-xl border space-y-3 ${
      isCaptainView ? 'bg-[#181F2E] border-orange-500/40' : 'bg-[#0B0E14] border-[#1E2536]'
    }`}
  >
    <div className="flex items-center justify-between gap-2">
      <div className="flex items-center gap-2 min-w-0">
        <UsersIcon className="w-4 h-4 text-orange-400 shrink-0" />
        <span className="text-sm font-bold text-white truncate">{team.name ?? 'Команда'}</span>
      </div>
      <span
        className={`shrink-0 px-2 py-0.5 rounded-md border text-[10px] font-mono font-bold ${
          team.isReady
            ? 'bg-emerald-500/10 text-emerald-400 border-emerald-500/30'
            : 'bg-slate-800 text-slate-400 border-slate-700'
        }`}
      >
        {team.isReady ? 'Готова' : 'Не готова'}
      </span>
    </div>

    {details && (
      <div className="divide-y divide-[#1E2536] rounded-lg border border-[#1E2536] bg-[#121620] overflow-hidden">
        {details.members.map((member) => (
          <div key={member.userId} className="px-3 py-2 flex items-center justify-between gap-2">
            <span className="text-xs font-semibold text-white truncate flex items-center gap-1.5">
              {member.displayName}
              {member.isCaptain && <CrownIcon className="w-3 h-3 text-orange-400 shrink-0" />}
            </span>
            {member.gameIdentifier && (
              <span className="text-[10px] font-mono text-slate-400 shrink-0">{member.gameIdentifier}</span>
            )}
          </div>
        ))}
      </div>
    )}
  </div>
)

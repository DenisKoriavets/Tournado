import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as bracketApi from '../api/bracket'
import { ApiError } from '../api/http'
import type { Bracket } from '../types/bracket'
import type { Tournament } from '../types/tournament'
import { BracketView } from './BracketView'

const tournament: Tournament = {
  id: 't-1',
  publicSlug: 'kma-cup',
  name: 'KMA Cup',
  discipline: 'CS2',
  teamSize: 5,
  format: 'SINGLE_ELIMINATION',
  slotLimit: 8,
  status: 'IN_PROGRESS',
  registrationDeadlineAt: '2026-11-20T16:00:00Z',
  checkInOpensAt: '2026-11-20T17:00:00Z',
  startTimeAt: '2026-11-20T18:00:00Z',
  registeredTeamsCount: 3,
  createdAt: '2026-11-10T12:00:00Z'
}

const bracket: Bracket = {
  tournamentId: 't-1',
  status: 'IN_PROGRESS',
  rounds: [
    {
      roundNumber: 1,
      roundName: 'Semi-final',
      matches: [
        {
          matchId: 'm-1',
          matchOrder: 1,
          status: 'COMPLETED',
          team1: { id: 'a', name: 'Alpha' },
          team2: { id: 'b', name: 'Bravo' },
          winnerTeamId: 'a',
          isBye: false,
          team1Score: 13,
          team2Score: 9
        },
        {
          matchId: 'm-2',
          matchOrder: 2,
          status: 'COMPLETED',
          team1: { id: 'c', name: 'Charlie' },
          team2: null,
          winnerTeamId: 'c',
          isBye: true,
          team1Score: null,
          team2Score: null
        }
      ]
    },
    {
      roundNumber: 2,
      roundName: 'Final',
      matches: [
        {
          matchId: 'm-3',
          matchOrder: 1,
          status: 'DISPUTED',
          team1: { id: 'a', name: 'Alpha' },
          team2: null,
          winnerTeamId: null,
          isBye: false,
          team1Score: null,
          team2Score: null
        }
      ]
    }
  ]
}

const baseProps = {
  tournament,
  isOrganizer: false,
  myTeamIds: new Set<string>(),
  canOpenMatches: true,
  onOpenMatch: vi.fn(),
  disputeIdByMatchId: new Map<string, string>(),
  onOpenDispute: vi.fn(),
  onTournamentChanged: vi.fn()
}

describe('BracketView (US-21)', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
  })

  it('shows rounds, statuses, scores, byes and a pending winner slot', async () => {
    vi.spyOn(bracketApi, 'getBracket').mockResolvedValue(bracket)

    render(<BracketView {...baseProps} />)

    expect(await screen.findByText('Півфінал')).toBeInTheDocument()
    expect(screen.getByText('Фінал')).toBeInTheDocument()
    expect(screen.getByText('13')).toBeInTheDocument()
    expect(screen.getByText('9')).toBeInTheDocument()
    expect(screen.getByText('Bye')).toBeInTheDocument()
    expect(screen.getByText('Технічний прохід')).toBeInTheDocument()
    expect(screen.getByText('Очікується переможець')).toBeInTheDocument()
    expect(screen.getByText('Спір')).toBeInTheDocument()
  })

  it('opens the Match Room of a played pair', async () => {
    vi.spyOn(bracketApi, 'getBracket').mockResolvedValue(bracket)
    const onOpenMatch = vi.fn()

    render(<BracketView {...baseProps} onOpenMatch={onOpenMatch} />)
    fireEvent.click(await screen.findByRole('button', { name: 'Матч Alpha проти Bravo' }))

    expect(onOpenMatch).toHaveBeenCalledWith('m-1')
  })

  it('opens the dispute card when the organizer clicks a disputed match (US-31)', async () => {
    vi.spyOn(bracketApi, 'getBracket').mockResolvedValue(bracket)
    const onOpenDispute = vi.fn()

    render(
      <BracketView
        {...baseProps}
        isOrganizer
        disputeIdByMatchId={new Map([['m-3', 'd-1']])}
        onOpenDispute={onOpenDispute}
      />
    )
    fireEvent.click(await screen.findByRole('button', { name: 'Матч Alpha проти —' }))

    expect(onOpenDispute).toHaveBeenCalledWith('d-1')
  })

  describe('bracket not generated yet (US-21 Sc.3, US-18)', () => {
    // GET /bracket answers 200 with empty rounds before generation (api-contracts.md §5.3).
    const notGeneratedBracket = (status: Bracket['status']): Bracket => ({
      tournamentId: 't-1',
      status,
      rounds: []
    })

    it('shows the explanation and the generate button to the organizer during check-in', async () => {
      vi.spyOn(bracketApi, 'getBracket').mockResolvedValue(notGeneratedBracket('CHECK_IN_ACTIVE'))

      render(<BracketView {...baseProps} isOrganizer tournament={{ ...tournament, status: 'CHECK_IN_ACTIVE' }} />)

      expect(await screen.findByText(/Сітка з’явиться на початку турніру/)).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'Закрити Check-in і згенерувати сітку' })).toBeInTheDocument()
    })

    it('shows only the explanation to a visitor who is not the organizer', async () => {
      vi.spyOn(bracketApi, 'getBracket').mockResolvedValue(notGeneratedBracket('CHECK_IN_ACTIVE'))

      render(<BracketView {...baseProps} tournament={{ ...tournament, status: 'CHECK_IN_ACTIVE' }} />)

      expect(await screen.findByText(/Сітка з’явиться на початку турніру/)).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: /згенерувати сітку/i })).not.toBeInTheDocument()
    })

    it('shows only the explanation to the organizer outside of check-in', async () => {
      vi.spyOn(bracketApi, 'getBracket').mockResolvedValue(notGeneratedBracket('REGISTRATION_OPEN'))

      render(<BracketView {...baseProps} isOrganizer tournament={{ ...tournament, status: 'REGISTRATION_OPEN' }} />)

      expect(await screen.findByText(/Сітка з’явиться на початку турніру/)).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: /згенерувати сітку/i })).not.toBeInTheDocument()
    })

    it('generates the bracket on click and shows the loaded rounds', async () => {
      vi.spyOn(bracketApi, 'getBracket')
        .mockResolvedValueOnce(notGeneratedBracket('CHECK_IN_ACTIVE'))
        .mockResolvedValue(bracket)
      const generate = vi.spyOn(bracketApi, 'generateBracket').mockResolvedValue({
        bracketId: 'b-1',
        totalRounds: 2,
        activeTeamsCount: 3,
        byesAssignedCount: 1,
        firstRoundMatchesCount: 2
      })

      render(<BracketView {...baseProps} isOrganizer tournament={{ ...tournament, status: 'CHECK_IN_ACTIVE' }} />)
      fireEvent.click(await screen.findByRole('button', { name: 'Закрити Check-in і згенерувати сітку' }))

      await waitFor(() => expect(generate).toHaveBeenCalledWith('t-1'))
      expect(await screen.findByText('Фінал')).toBeInTheDocument()
      expect(screen.queryByText(/Сітка з’явиться на початку турніру/)).not.toBeInTheDocument()
    })

    it('still treats a 404 from the bracket endpoint as not generated', async () => {
      vi.spyOn(bracketApi, 'getBracket').mockRejectedValue(
        new ApiError({ title: 'Not found', status: 404, detail: 'Bracket not found' })
      )

      render(<BracketView {...baseProps} tournament={{ ...tournament, status: 'REGISTRATION_OPEN' }} />)

      expect(await screen.findByText(/Сітка з’явиться на початку турніру/)).toBeInTheDocument()
    })
  })

  it('shows final placements and the CSV export for the organizer (US-35, US-36)', async () => {
    vi.spyOn(bracketApi, 'getBracket').mockResolvedValue({ ...bracket, status: 'COMPLETED' })
    vi.spyOn(bracketApi, 'getStandings').mockResolvedValue({
      tournamentId: 't-1',
      standings: [
        { place: 1, teamName: 'Alpha' },
        { place: 2, teamName: 'Charlie' }
      ]
    })
    const download = vi.spyOn(bracketApi, 'downloadStandingsCsv').mockResolvedValue()

    render(<BracketView {...baseProps} isOrganizer tournament={{ ...tournament, status: 'COMPLETED' }} />)
    fireEvent.click(await screen.findByRole('button', { name: /Експорт у CSV/ }))

    expect(screen.getByText('Підсумкові місця')).toBeInTheDocument()
    await waitFor(() => expect(download).toHaveBeenCalledWith('t-1', 'tournado-kma-cup-results'))
  })
})

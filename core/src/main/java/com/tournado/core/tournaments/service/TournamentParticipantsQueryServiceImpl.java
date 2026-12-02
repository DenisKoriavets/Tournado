package com.tournado.core.tournaments.service;

import com.tournado.core.tournaments.domain.RegistrationEntity;
import com.tournado.core.tournaments.domain.RegistrationStatus;
import com.tournado.core.tournaments.domain.RosterSnapshotEntity;
import com.tournado.core.tournaments.domain.TournamentEntity;
import com.tournado.core.tournaments.repository.RegistrationRepository;
import com.tournado.core.tournaments.repository.RosterSnapshotRepository;
import com.tournado.core.tournaments.repository.TournamentRepository;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TournamentParticipantsQueryServiceImpl implements TournamentParticipantsQueryService {

    private final TournamentRepository tournamentRepository;
    private final RegistrationRepository registrationRepository;
    private final RosterSnapshotRepository rosterSnapshotRepository;

    public TournamentParticipantsQueryServiceImpl(
            TournamentRepository tournamentRepository,
            RegistrationRepository registrationRepository,
            RosterSnapshotRepository rosterSnapshotRepository) {
        this.tournamentRepository = tournamentRepository;
        this.registrationRepository = registrationRepository;
        this.rosterSnapshotRepository = rosterSnapshotRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> findOrganizerId(UUID tournamentId) {
        return tournamentRepository.findById(tournamentId).map(TournamentEntity::getCreatedByUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RosterEntryView> findLockedRoster(UUID tournamentId, UUID teamId) {
        return registrationRepository.findByTournamentIdAndTeamId(tournamentId, teamId)
                .map(registration -> rosterSnapshotRepository.findByRegistrationIdIn(List.of(registration.getId())))
                .orElse(List.of())
                .stream()
                .sorted(Comparator.comparing(RosterSnapshotEntity::isCaptain).reversed()
                        .thenComparing(RosterSnapshotEntity::getDisplayName))
                .map(this::toView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, List<RosterEntryView>> findLockedRostersByTournamentId(UUID tournamentId) {
        List<RegistrationEntity> registrations = registrationRepository.findByTournamentIdAndStatusInOrderByRegisteredAtAsc(
                tournamentId,
                List.of(RegistrationStatus.REGISTERED, RegistrationStatus.CHECKED_IN)
        );
        if (registrations.isEmpty()) {
            return Map.of();
        }
        Map<UUID, UUID> teamByRegistration = registrations.stream()
                .collect(Collectors.toMap(RegistrationEntity::getId, RegistrationEntity::getTeamId));
        Map<UUID, List<RosterSnapshotEntity>> snapshotsByRegistration = rosterSnapshotRepository
                .findByRegistrationIdIn(registrations.stream().map(RegistrationEntity::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(RosterSnapshotEntity::getRegistrationId));

        Map<UUID, List<RosterEntryView>> result = new LinkedHashMap<>();
        for (RegistrationEntity reg : registrations) {
            List<RosterEntryView> roster = snapshotsByRegistration.getOrDefault(reg.getId(), List.of()).stream()
                    .sorted(Comparator.comparing(RosterSnapshotEntity::isCaptain).reversed()
                            .thenComparing(RosterSnapshotEntity::getDisplayName))
                    .map(this::toView)
                    .toList();
            if (!roster.isEmpty()) {
                result.put(teamByRegistration.get(reg.getId()), roster);
            }
        }
        return result;
    }

    private RosterEntryView toView(RosterSnapshotEntity snapshot) {
        return new RosterEntryView(
                snapshot.getUserId(),
                snapshot.getDisplayName(),
                snapshot.getGameIdentifier(),
                snapshot.isCaptain()
        );
    }
}

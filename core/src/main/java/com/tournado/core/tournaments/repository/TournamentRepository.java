package com.tournado.core.tournaments.repository;

import com.tournado.core.tournaments.domain.RegistrationStatus;
import com.tournado.core.tournaments.domain.TournamentEntity;
import com.tournado.core.tournaments.domain.TournamentStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface TournamentRepository extends JpaRepository<TournamentEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TournamentEntity t WHERE t.id = :id")
    Optional<TournamentEntity> findByIdForUpdate(@Param("id") UUID id);

    List<TournamentEntity> findByStatusAndCheckInOpensAtLessThanEqualAndStartTimeAtGreaterThan(
            TournamentStatus status,
            Instant checkInOpensAt,
            Instant startTimeAt
    );

    List<TournamentEntity> findByStatusInAndStartTimeAtLessThanEqualAndAutoStartAttemptedAtIsNull(
            Collection<TournamentStatus> statuses,
            Instant startTimeAt
    );

    @Query("""
            SELECT t.id FROM TournamentEntity t
            WHERE t.status IN :statuses
              AND t.registrationDeadlineAt <= :now
              AND EXISTS (
                  SELECT 1 FROM RegistrationEntity r
                  WHERE r.tournamentId = t.id
                    AND r.status IN :activeStatuses
                    AND NOT EXISTS (
                        SELECT 1 FROM RosterSnapshotEntity s WHERE s.registrationId = r.id
                    )
              )
            """)
    List<UUID> findTournamentIdsNeedingRosterFreeze(
            @Param("statuses") Collection<TournamentStatus> statuses,
            @Param("activeStatuses") Collection<RegistrationStatus> activeStatuses,
            @Param("now") Instant now
    );
}

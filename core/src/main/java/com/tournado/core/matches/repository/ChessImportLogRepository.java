package com.tournado.core.matches.repository;

import com.tournado.core.matches.domain.ChessImportLogEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChessImportLogRepository extends JpaRepository<ChessImportLogEntity, UUID> {

    Optional<ChessImportLogEntity> findByMatchId(UUID matchId);
}

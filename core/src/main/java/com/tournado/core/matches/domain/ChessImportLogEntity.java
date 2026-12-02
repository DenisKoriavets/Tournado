package com.tournado.core.matches.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chess_import_logs")
public class ChessImportLogEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "match_id", nullable = false, unique = true, updatable = false)
    private UUID matchId;

    @Column(name = "external_game_url", nullable = false)
    private String externalGameUrl;

    @Column(name = "white_username", nullable = false, length = 64)
    private String whiteUsername;

    @Column(name = "black_username", nullable = false, length = 64)
    private String blackUsername;

    @Column(name = "white_score", nullable = false, precision = 2, scale = 1)
    private BigDecimal whiteScore;

    @Column(name = "black_score", nullable = false, precision = 2, scale = 1)
    private BigDecimal blackScore;

    @Column(name = "imported_at", nullable = false, updatable = false)
    private Instant importedAt;

    public ChessImportLogEntity() {
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getMatchId() {
        return matchId;
    }

    public void setMatchId(UUID matchId) {
        this.matchId = matchId;
    }

    public String getExternalGameUrl() {
        return externalGameUrl;
    }

    public void setExternalGameUrl(String externalGameUrl) {
        this.externalGameUrl = externalGameUrl;
    }

    public String getWhiteUsername() {
        return whiteUsername;
    }

    public void setWhiteUsername(String whiteUsername) {
        this.whiteUsername = whiteUsername;
    }

    public String getBlackUsername() {
        return blackUsername;
    }

    public void setBlackUsername(String blackUsername) {
        this.blackUsername = blackUsername;
    }

    public BigDecimal getWhiteScore() {
        return whiteScore;
    }

    public void setWhiteScore(BigDecimal whiteScore) {
        this.whiteScore = whiteScore;
    }

    public BigDecimal getBlackScore() {
        return blackScore;
    }

    public void setBlackScore(BigDecimal blackScore) {
        this.blackScore = blackScore;
    }

    public Instant getImportedAt() {
        return importedAt;
    }

    public void setImportedAt(Instant importedAt) {
        this.importedAt = importedAt;
    }
}

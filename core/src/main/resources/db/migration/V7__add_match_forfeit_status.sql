-- Add FORFEIT status to matches.status CHECK constraint for US-24 Ready Check timeout forfeits.
ALTER TABLE matches DROP CONSTRAINT IF EXISTS chk_matches_status;
ALTER TABLE matches ADD CONSTRAINT chk_matches_status CHECK (
    status IN ('PENDING', 'READY_CHECK', 'PICK_BAN', 'IN_PROGRESS', 'COMPLETED', 'FORFEIT', 'DISPUTED')
);

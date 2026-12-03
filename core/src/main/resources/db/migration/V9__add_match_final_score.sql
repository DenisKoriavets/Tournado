-- US-21: the public bracket shows the final score of every closed match.
-- Filled when both captains confirm the same score (US-28), when the organizer resolves a dispute (US-34)
-- and when a Chess.com result is imported (US-29, 1:0). NULL for byes, forfeits and open matches.
ALTER TABLE matches
    ADD COLUMN team1_score INTEGER NULL,
    ADD COLUMN team2_score INTEGER NULL,
    ADD CONSTRAINT chk_matches_final_score_non_negative CHECK (
        (team1_score IS NULL OR team1_score >= 0) AND
        (team2_score IS NULL OR team2_score >= 0)
    );

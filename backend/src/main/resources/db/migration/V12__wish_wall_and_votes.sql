ALTER TABLE dish_wishes
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED',
    ADD COLUMN status_note VARCHAR(240),
    ADD COLUMN wall_title_key VARCHAR(80) COLLATE utf8mb4_0900_as_ci,
    ADD COLUMN publish_note BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN active_wall_title_key VARCHAR(80) COLLATE utf8mb4_0900_as_ci GENERATED ALWAYS AS (
        CASE WHEN status IN ('SUBMITTED', 'REVIEWING', 'ACCEPTED') THEN wall_title_key END
    ) STORED,
    ADD CONSTRAINT chk_wish_status CHECK (status IN ('SUBMITTED', 'REVIEWING', 'ACCEPTED', 'LIVE', 'DECLINED')),
    ADD CONSTRAINT chk_wish_note_visibility CHECK (wall_title_key IS NOT NULL OR NOT publish_note),
    ADD UNIQUE KEY uq_wish_active_title (stall_id, active_wall_title_key);

CREATE TABLE dish_wish_votes (
    wish_id BIGINT NOT NULL,
    diner_id BIGINT NOT NULL,
    PRIMARY KEY (wish_id, diner_id),
    INDEX ix_wish_vote_diner (diner_id, wish_id),
    CONSTRAINT fk_wish_vote_wish FOREIGN KEY (wish_id) REFERENCES dish_wishes (id),
    CONSTRAINT fk_wish_vote_diner FOREIGN KEY (diner_id) REFERENCES accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

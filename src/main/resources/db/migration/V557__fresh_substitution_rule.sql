-- V557: Product substitution rules for MANA Fresh.
-- NULL community_id = platform-wide; non-null = community-specific override.

CREATE TABLE IF NOT EXISTS fresh_substitution_rule (
    id                    BIGSERIAL   PRIMARY KEY,
    original_product_id   BIGINT      NOT NULL,
    substitute_product_id BIGINT      NOT NULL,
    priority              INT         NOT NULL DEFAULT 1,
    community_id          BIGINT,
    is_active             BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fsr_original_substitute_community
        UNIQUE (original_product_id, substitute_product_id, community_id),
    CONSTRAINT chk_fsr_priority CHECK (priority >= 1),
    CONSTRAINT chk_fsr_different CHECK (original_product_id != substitute_product_id)
);

CREATE INDEX IF NOT EXISTS idx_fsr_original  ON fresh_substitution_rule (original_product_id);
CREATE INDEX IF NOT EXISTS idx_fsr_community ON fresh_substitution_rule (community_id);

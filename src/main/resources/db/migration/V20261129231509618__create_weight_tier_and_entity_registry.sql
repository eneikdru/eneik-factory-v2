-- Single source of truth for tier weights.
-- T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, max 1.5).
-- The CHECK constraints below make a contradicting configuration fail at
-- startup/ingestion time instead of silently drifting across services.

CREATE TABLE IF NOT EXISTS weight_tier (
    tier_code   VARCHAR(2)   NOT NULL,
    base_weight NUMERIC(4, 2) NOT NULL,
    max_weight  NUMERIC(4, 2) NOT NULL,
    CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code),
    CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')),
    CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0),
    CONSTRAINT ck_weight_tier_max_ge_base CHECK (max_weight >= base_weight),
    CONSTRAINT ck_weight_tier_t1_bounds CHECK (
        tier_code <> 'T1' OR (base_weight = 1.0 AND max_weight = 1.5)
    ),
    CONSTRAINT ck_weight_tier_t2_bounds CHECK (
        tier_code <> 'T2' OR (base_weight = 2.5 AND max_weight = 4.0)
    ),
    CONSTRAINT ck_weight_tier_t3_bounds CHECK (
        tier_code <> 'T3' OR (base_weight = 5.0 AND max_weight = 8.0)
    )
);

INSERT INTO weight_tier (tier_code, base_weight, max_weight)
VALUES
    ('T1', 1.0, 1.5),
    ('T2', 2.5, 4.0),
    ('T3', 5.0, 8.0)
ON CONFLICT (tier_code) DO NOTHING;

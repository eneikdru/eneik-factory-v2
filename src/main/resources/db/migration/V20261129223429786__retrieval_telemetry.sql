-- Retrieval telemetry: one row per retrieval run, one row per selected slot.
-- Normalized (3NF): selection rows carry only their own attributes plus the run FK.

CREATE TABLE retrieval_run (
    run_id          VARCHAR(64)  NOT NULL,
    query_text      VARCHAR(2048),
    status          VARCHAR(16)  NOT NULL,
    degraded_reason VARCHAR(512),
    created_at      TIMESTAMP    NOT NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),
    CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED', 'DEGRADED'))
);

CREATE TABLE retrieval_selection (
    selection_id    BIGINT       NOT NULL AUTO_INCREMENT,
    run_id          VARCHAR(64)  NOT NULL,
    slot_id         VARCHAR(32)  NOT NULL,
    effective_weight DOUBLE       NOT NULL,
    tie_break       VARCHAR(64)  NOT NULL,
    failed          BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE
);

CREATE INDEX ix_retrieval_selection_run_weight
    ON retrieval_selection (run_id, effective_weight DESC);

CREATE INDEX ix_retrieval_run_created_at
    ON retrieval_run (created_at);

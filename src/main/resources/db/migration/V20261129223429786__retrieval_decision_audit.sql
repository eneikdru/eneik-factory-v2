-- V20261129223429786__retrieval_decision_audit.sql
--
-- Retrieval decision audit trail (JTBD: every retrieval selection is stored with its weights so
-- that later calibration and A/B comparison have real evidence to work from).
--
-- Scope note: this repository currently ships no datastore (see pom.xml: JPA, a migration tool and
-- a driver are consequences of the datastore the runtime contract declares, ACP-104). This file is
-- the schema of record, so the first datastore follows the model instead of inventing one. It is
-- inert until Flyway is wired in; today's runtime behaviour is provided by
-- com.eneik.generated.retrieval.InMemoryRetrievalDecisionStore, which implements exactly this model.
--
-- Retention: old runs are removed with a single statement
--   DELETE FROM retrieval_run WHERE created_at < :cutoff;
-- which cascades to retrieval_selection and retrieval_run_failed_slot. Newer runs and every
-- selection of a surviving run are therefore untouched - referential integrity is preserved by the
-- engine, not by the caller's bookkeeping.

CREATE TABLE retrieval_run (
    run_id     VARCHAR(64)              NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- Free-text identifier of the ordering rule actually applied by the ranker, kept verbatim so a
    -- later calibration can reproduce the order without re-deriving it from the weights alone.
    tie_break  VARCHAR(128)             NOT NULL,
    -- Derived from retrieval_run_failed_slot being non-empty; stored to keep the common
    -- "was this run degraded" filter a single-table read.
    degraded   BOOLEAN                  NOT NULL,
    CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id)
);

CREATE INDEX ix_retrieval_run_created_at ON retrieval_run (created_at);

CREATE TABLE retrieval_selection (
    run_id           VARCHAR(64)        NOT NULL,
    slot_id          VARCHAR(16)        NOT NULL,
    rank_position    INTEGER            NOT NULL,
    effective_weight DOUBLE PRECISION   NOT NULL,
    CONSTRAINT pk_retrieval_selection PRIMARY KEY (run_id, slot_id),
    CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT ck_retrieval_selection_slot_id CHECK (slot_id SIMILAR TO 'SLOT-(0[0-9]|1[0-2])'),
    CONSTRAINT ck_retrieval_selection_rank CHECK (rank_position >= 0),
    CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0)
);

-- Serves "all selections for that run, in weight order" without a sort node.
CREATE INDEX ix_retrieval_selection_weight
    ON retrieval_selection (run_id, effective_weight DESC, rank_position ASC);

CREATE TABLE retrieval_run_failed_slot (
    run_id  VARCHAR(64) NOT NULL,
    slot_id VARCHAR(16) NOT NULL,
    CONSTRAINT pk_retrieval_run_failed_slot PRIMARY KEY (run_id, slot_id),
    CONSTRAINT fk_retrieval_run_failed_slot_run FOREIGN KEY (run_id)
        REFERENCES retrieval_run (run_id) ON DELETE CASCADE,
    CONSTRAINT ck_retrieval_run_failed_slot_slot_id CHECK (slot_id SIMILAR TO 'SLOT-(0[0-9]|1[0-2])')
);

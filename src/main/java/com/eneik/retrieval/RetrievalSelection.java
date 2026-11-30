package com.eneik.retrieval;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Objects;

/**
 * One selected slot within a retrieval run, stored with the effective weight
 * that drove the decision and the tie-break that resolved equal weights.
 */
@Entity
@Table(name = "retrieval_selection")
@IdClass(RetrievalSelection.Key.class)
public class RetrievalSelection {

    @Id
    @Column(name = "run_id", nullable = false, updatable = false)
    private java.util.UUID runId;

    @Id
    @Column(name = "slot_id", nullable = false, updatable = false, length = 64)
    private String slotId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id", referencedColumnName = "run_id", insertable = false, updatable = false)
    private RetrievalRun run;

    @Column(name = "effective_weight", nullable = false)
    private double effectiveWeight;

    @Column(name = "tie_break", nullable = false, length = 64)
    private String tieBreak;

    @Column(name = "rank_position", nullable = false)
    private int rankPosition;

    protected RetrievalSelection() {
        // for JPA
    }

    public RetrievalSelection(String slotId, double effectiveWeight, String tieBreak, int rankPosition) {
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.effectiveWeight = effectiveWeight;
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
        this.rankPosition = rankPosition;
    }

    void attachTo(RetrievalRun run) {
        this.run = run;
        this.runId = run.getRunId();
    }

    public java.util.UUID getRunId() {
        return runId;
    }

    public String getSlotId() {
        return slotId;
    }

    public double getEffectiveWeight() {
        return effectiveWeight;
    }

    public String getTieBreak() {
        return tieBreak;
    }

    public int getRankPosition() {
        return rankPosition;
    }

    public RetrievalRun getRun() {
        return run;
    }

    /** Composite primary key for {@link RetrievalSelection}. */
    public static class Key implements Serializable {

        private java.util.UUID runId;
        private String slotId;

        public Key() {
        }

        public Key(java.util.UUID runId, String slotId) {
            this.runId = runId;
            this.slotId = slotId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return Objects.equals(runId, key.runId) && Objects.equals(slotId, key.slotId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(runId, slotId);
        }
    }
}

package com.eneik.factory.retrieval;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "retrieval_selection")
public class RetrievalSelection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "selection_id", nullable = false)
    private Long selectionId;

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "slot_id", nullable = false, length = 32)
    private String slotId;

    @Column(name = "effective_weight", nullable = false)
    private double effectiveWeight;

    @Column(name = "tie_break", nullable = false, length = 64)
    private String tieBreak;

    @Column(name = "failed", nullable = false)
    private boolean failed;

    protected RetrievalSelection() {
    }

    public RetrievalSelection(String runId, String slotId, double effectiveWeight, String tieBreak, boolean failed) {
        this.runId = runId;
        this.slotId = slotId;
        this.effectiveWeight = effectiveWeight;
        this.tieBreak = tieBreak;
        this.failed = failed;
    }

    public Long getSelectionId() {
        return selectionId;
    }

    public String getRunId() {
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

    public boolean isFailed() {
        return failed;
    }
}

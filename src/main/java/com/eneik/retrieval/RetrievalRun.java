package com.eneik.retrieval;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One retrieval run: the audit record of a single selection pass.
 *
 * <p>Owns its {@link RetrievalSelection} rows. The foreign key is declared
 * {@code ON DELETE CASCADE} in the migration, so retention purges of old runs
 * cannot orphan or break the referential integrity of newer runs.</p>
 */
@Entity
@Table(name = "retrieval_run")
public class RetrievalRun {

    @Id
    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "query_text", nullable = false, length = 4096)
    private String queryText;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private RetrievalRunStatus status;

    @Column(name = "failed_slot_id", length = 64)
    private String failedSlotId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "run", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("effectiveWeight DESC, tieBreak ASC")
    private List<RetrievalSelection> selections = new ArrayList<>();

    protected RetrievalRun() {
        // for JPA
    }

    public RetrievalRun(UUID runId, String queryText, Instant createdAt) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.queryText = Objects.requireNonNull(queryText, "queryText");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.status = RetrievalRunStatus.COMPLETED;
    }

    public void addSelection(RetrievalSelection selection) {
        selection.attachTo(this);
        this.selections.add(selection);
    }

    /**
     * Marks the run degraded because a slot could not be loaded. The run is
     * never flipped to FAILED here: the selection evidence already gathered
     * stays valid and must remain queryable.
     */
    public void markDegraded(String slotId) {
        this.status = RetrievalRunStatus.DEGRADED;
        this.failedSlotId = Objects.requireNonNull(slotId, "slotId");
    }

    public UUID getRunId() {
        return runId;
    }

    public String getQueryText() {
        return queryText;
    }

    public RetrievalRunStatus getStatus() {
        return status;
    }

    public String getFailedSlotId() {
        return failedSlotId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<RetrievalSelection> getSelections() {
        return selections;
    }
}

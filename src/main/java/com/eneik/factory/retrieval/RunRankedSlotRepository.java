package com.eneik.factory.retrieval;

import java.util.List;
import java.util.Optional;

/**
 * Read-only access to a run's ranked retrieval slots.
 *
 * <p>Implementations must return slots already ordered by descending
 * effective weight, with ties broken by ascending entity code and then
 * ascending slot code. The tie-break rule is part of the contract and is
 * reported verbatim by {@link #tieBreakDescription()}.</p>
 */
public interface RunRankedSlotRepository {

    /**
     * @param runId the run identifier
     * @return the ranked slots, or empty when the run does not exist
     */
    Optional<List<RankedSlot>> findRankedSlots(String runId);

    /**
     * @return a human-readable description of the tie-break rule applied to
     *         the returned ordering
     */
    String tieBreakDescription();

    /**
     * One ranked slot row as read from storage.
     */
    final class RankedSlot {

        private final String entityCode;
        private final String slotCode;
        private final String tier;
        private final double baseWeight;
        private final double effectiveWeight;

        public RankedSlot(
                String entityCode,
                String slotCode,
                String tier,
                double baseWeight,
                double effectiveWeight) {
            this.entityCode = entityCode;
            this.slotCode = slotCode;
            this.tier = tier;
            this.baseWeight = baseWeight;
            this.effectiveWeight = effectiveWeight;
        }

        public String getEntityCode() {
            return entityCode;
        }

        public String getSlotCode() {
            return slotCode;
        }

        public String getTier() {
            return tier;
        }

        public double getBaseWeight() {
            return baseWeight;
        }

        public double getEffectiveWeight() {
            return effectiveWeight;
        }
    }
}

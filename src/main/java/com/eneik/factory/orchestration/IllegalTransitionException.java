package com.eneik.factory.orchestration;

/**
 * Typed rejection of a transition that the state machine does not permit.
 *
 * <p>Thrown before any state is persisted, so a rejected request leaves the
 * run untouched.</p>
 */
public class IllegalTransitionException extends RuntimeException {

    private final String stageId;
    private final StageStatus from;
    private final StageStatus to;

    public IllegalTransitionException(String stageId, StageStatus from, StageStatus to) {
        super("Illegal transition for stage '" + stageId + "': " + from + " -> " + to);
        this.stageId = stageId;
        this.from = from;
        this.to = to;
    }

    public String getStageId() {
        return stageId;
    }

    public StageStatus getFrom() {
        return from;
    }

    public StageStatus getTo() {
        return to;
    }
}

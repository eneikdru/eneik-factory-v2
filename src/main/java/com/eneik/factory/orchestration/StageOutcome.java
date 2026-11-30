package com.eneik.factory.orchestration;

/**
 * Terminal outcome of a single stage attempt.
 *
 * <p>RIGID-DESIGNATOR: these three constants are the only legal attempt outcomes in the
 * whole system. No other enum, string or boolean may encode "did the attempt work".
 */
public enum StageOutcome {
    SUCCEEDED,
    FAILED,
    ABORTED
}

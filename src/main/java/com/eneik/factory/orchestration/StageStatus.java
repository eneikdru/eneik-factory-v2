package com.eneik.factory.orchestration;

/** Lifecycle of a single stage inside a run. */
public enum StageStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED
}

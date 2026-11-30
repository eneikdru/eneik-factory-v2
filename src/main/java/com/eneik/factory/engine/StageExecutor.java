package com.eneik.factory.engine;

/** Performs the side effect of a single stage. Must be idempotent per (runId, stage). */
public interface StageExecutor {

    void execute(String runId, Stage stage);
}

package com.eneik.factory.orchestration;

/** Lifecycle states of an orchestration run. */
public enum RunState {
  PENDING,
  RUNNING,
  FAILED,
  SUCCEEDED,
  FAILED_EXHAUSTED,
  CANCELLED
}

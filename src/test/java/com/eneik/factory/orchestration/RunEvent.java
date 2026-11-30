package com.eneik.factory.orchestration;

/** Events that can be applied to an orchestration run. */
public enum RunEvent {
  START,
  STAGE_SUCCEEDED,
  STAGE_FAILED,
  RETRY,
  COMPLETE,
  CANCEL
}

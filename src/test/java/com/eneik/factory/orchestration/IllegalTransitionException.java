package com.eneik.factory.orchestration;

/** Raised when an event is not legal from the current state. */
public class IllegalTransitionException extends RuntimeException {

  public IllegalTransitionException(RunState state, RunEvent event) {
    super("illegal transition: " + event + " from " + state);
  }
}

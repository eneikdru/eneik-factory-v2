package com.eneik.factory.orchestration;

import java.util.List;
import java.util.Objects;

/**
 * Deterministic orchestration state machine used by the verification slice.
 *
 * <p>Pure logic, no clock, no randomness, no I/O: the same inputs always produce the same state, so
 * a test outcome is reproducible by construction rather than by luck.
 */
public final class RunStateMachine {

  private static final List<Transition> LEGAL =
      List.of(
          new Transition(RunState.PENDING, RunEvent.START, RunState.RUNNING),
          new Transition(RunState.PENDING, RunEvent.CANCEL, RunState.CANCELLED),
          new Transition(RunState.RUNNING, RunEvent.STAGE_SUCCEEDED, RunState.RUNNING),
          new Transition(RunState.RUNNING, RunEvent.STAGE_FAILED, RunState.FAILED),
          new Transition(RunState.RUNNING, RunEvent.COMPLETE, RunState.SUCCEEDED),
          new Transition(RunState.RUNNING, RunEvent.CANCEL, RunState.CANCELLED),
          new Transition(RunState.FAILED, RunEvent.RETRY, RunState.RUNNING),
          new Transition(RunState.FAILED, RunEvent.CANCEL, RunState.CANCELLED));

  private final int maxAttempts;
  private RunState state = RunState.PENDING;
  private int attemptsUsed = 0;

  public RunStateMachine(int maxAttempts) {
    if (maxAttempts < 1) {
      throw new IllegalArgumentException("maxAttempts must be >= 1");
    }
    this.maxAttempts = maxAttempts;
  }

  public static List<Transition> legalTransitions() {
    return LEGAL;
  }

  public RunState state() {
    return state;
  }

  public int attemptsUsed() {
    return attemptsUsed;
  }

  public boolean isTerminal() {
    return state == RunState.SUCCEEDED
        || state == RunState.FAILED_EXHAUSTED
        || state == RunState.CANCELLED;
  }

  /**
   * Applies an event. Retry exhaustion is resolved here, not by the caller, so no caller can forget
   * to check the attempt budget.
   */
  public void transition(RunEvent event) {
    Objects.requireNonNull(event, "event");

    if (isTerminal()) {
      throw new IllegalTransitionException(state, event);
    }

    if (state == RunState.FAILED && event == RunEvent.RETRY) {
      if (attemptsUsed >= maxAttempts) {
        state = RunState.FAILED_EXHAUSTED;
        return;
      }
      state = RunState.RUNNING;
      return;
    }

    for (Transition transition : LEGAL) {
      if (transition.from() == state && transition.event() == event) {
        if (event == RunEvent.STAGE_FAILED) {
          attemptsUsed++;
        }
        state = transition.to();
        return;
      }
    }

    throw new IllegalTransitionException(state, event);
  }

  /** Test seam: places the machine in a state without replaying history. */
  void forceStateForTest(RunState forced) {
    this.state = forced;
  }
}

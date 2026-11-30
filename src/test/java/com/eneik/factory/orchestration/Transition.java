package com.eneik.factory.orchestration;

/** A single declared legal transition. */
public record Transition(RunState from, RunEvent event, RunState to) {}

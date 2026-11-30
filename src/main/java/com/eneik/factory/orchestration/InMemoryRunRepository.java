package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory {@link RunRepository} used by focused unit tests. The compare-and-set
 * is performed under a per-run lock so it has the same atomicity guarantee as the
 * SQL {@code UPDATE ... WHERE id = ? AND status = ?} used in production.
 */
public final class InMemoryRunRepository implements RunRepository {

    private final Map<String, RunState> states = new ConcurrentHashMap<>();
    private final Map<String, List<StageAttempt>> attempts = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public void create(String runId, RunState initialState) {
        states.put(runId, initialState);
        attempts.put(runId, new ArrayList<>());
    }

    @Override
    public boolean compareAndSetState(String runId, RunState expected, RunState target) {
        synchronized (lock) {
            RunState current = states.get(runId);
            if (current != expected) {
                return false;
            }
            states.put(runId, target);
            return true;
        }
    }

    @Override
    public Optional<RunState> findState(String runId) {
        return Optional.ofNullable(states.get(runId));
    }

    @Override
    public void recordAttempt(String runId, StageAttempt attempt) {
        attempts.computeIfAbsent(runId, k -> new ArrayList<>()).add(attempt);
    }

    public List<StageAttempt> attemptsFor(String runId) {
        return List.copyOf(attempts.getOrDefault(runId, List.of()));
    }
}

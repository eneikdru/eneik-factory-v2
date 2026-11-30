package com.eneik.factory.anonymisation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * End-to-end operator journey: the local verification runner is executed on a repository
 * containing a leak. The run must abort before commit, and the operator must see the
 * offending file and line WITHOUT the blocked value being printed.
 */
class OperatorJourneyE2ETest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    /** Result of one local verification run. */
    record RunResult(boolean aborted, int exitCode, List<String> operatorMessages) {}

    /**
     * Simulates the local verification runner: audit the working tree, abort before commit
     * if anything is blocked, and emit operator-facing messages that name file and line only.
     */
    static RunResult runLocalVerification(List<String> blockedTokens, Map<String, List<String>> workingTree) {
        List<String> blockedDigests = blockedTokens.stream()
                .map(t -> SaltedDigestTest.saltedDigest(FIXED_SALT, t))
                .toList();

        List<String> messages = new ArrayList<>();
        boolean leakFound = false;
        for (Map.Entry<String, List<String>> file : workingTree.entrySet()) {
            List<String> lines = file.getValue();
            for (int i = 0; i < lines.size(); i++) {
                String token = lines.get(i).trim();
                if (token.isEmpty() || token.startsWith("#")) {
                    continue;
                }
                String digest = SaltedDigestTest.saltedDigest(FIXED_SALT, token);
                if (blockedDigests.contains(digest)) {
                    leakFound = true;
                    messages.add("leak detected at " + file.getKey() + ":" + (i + 1));
                }
            }
        }

        if (leakFound) {
            messages.add("aborting before commit: fix the reported lines and re-run");
            return new RunResult(true, LeakGuardExitCodeTest.EXIT_LEAK, List.copyOf(messages));
        }
        messages.add("no leaks detected");
        return new RunResult(false, LeakGuardExitCodeTest.EXIT_CLEAN, List.copyOf(messages));
    }

    @Test
    void runAbortsBeforeCommitWhenRepositoryContainsALeak() {
        Map<String, List<String>> workingTree = Map.of(
                "prompts/worker.md", List.of("ENT-001", "ENT-042"));

        RunResult result = runLocalVerification(List.of("ENT-042"), workingTree);

        assertTrue(result.aborted(), "the run must abort before commit");
        assertEquals(LeakGuardExitCodeTest.EXIT_LEAK, result.exitCode());
    }

    @Test
    void operatorSeesOffendingFileAndLine() {
        Map<String, List<String>> workingTree = Map.of(
                "prompts/worker.md", List.of("ENT-001", "ENT-042"));

        RunResult result = runLocalVerification(List.of("ENT-042"), workingTree);

        assertTrue(result.operatorMessages().contains("leak detected at prompts/worker.md:2"),
                "operator must see the exact file and line");
    }

    @Test
    void operatorNeverSeesTheBlockedValue() {
        String blockedToken = "ENT-042";
        Map<String, List<String>> workingTree = Map.of(
                "prompts/worker.md", List.of("ENT-001", blockedToken));

        RunResult result = runLocalVerification(List.of(blockedToken), workingTree);

        for (String message : result.operatorMessages()) {
            assertFalse(message.contains(blockedToken),
                    "the blocked value must never be printed: " + message);
        }
    }

    @Test
    void cleanRepositoryCompletesWithoutAbort() {
        Map<String, List<String>> workingTree = Map.of(
                "prompts/worker.md", List.of("ENT-001", "ENT-002"));

        RunResult result = runLocalVerification(List.of("ENT-042"), workingTree);

        assertFalse(result.aborted());
        assertEquals(LeakGuardExitCodeTest.EXIT_CLEAN, result.exitCode());
        assertTrue(result.operatorMessages().contains("no leaks detected"));
    }
}

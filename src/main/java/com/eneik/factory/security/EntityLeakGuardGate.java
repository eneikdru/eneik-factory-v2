package com.eneik.factory.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Registry + audit integration point for the entity leak-guard gate.
 *
 * <p>Compares salted SHA-256 digests of candidate tokens against a registry of
 * blocked digests. The blocked plaintext value is never retained or rendered;
 * only the offending file and line number are reported to the operator.
 */
public final class EntityLeakGuardGate {

    public enum Outcome {
        ALLOWED,
        BLOCKED
    }

    public record Candidate(String path, int lineNumber, String content) {
        public Candidate {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(content, "content");
        }
    }

    public record Hit(String path, int lineNumber) {
    }

    public record Verdict(Outcome outcome, int exitCode, List<Hit> hits) {
        public String render() {
            StringBuilder builder = new StringBuilder();
            builder.append("outcome=").append(outcome).append('\n');
            for (Hit hit : hits) {
                builder.append("leak at ").append(hit.path())
                        .append(':').append(hit.lineNumber()).append('\n');
            }
            return builder.toString();
        }
    }

    private final String salt;
    private final List<String> blockedDigests;

    public EntityLeakGuardGate(String salt, List<String> blockedDigests) {
        this.salt = Objects.requireNonNull(salt, "salt");
        this.blockedDigests = List.copyOf(Objects.requireNonNull(blockedDigests, "blockedDigests"));
    }

    public Verdict evaluate(List<Candidate> candidates) {
        List<Hit> hits = new ArrayList<>();
        for (Candidate candidate : candidates) {
            for (String token : candidate.content().split("\\s+")) {
                String normalized = token.replaceAll("^[^A-Za-z0-9-]+|[^A-Za-z0-9-]+$", "");
                if (normalized.isEmpty()) {
                    continue;
                }
                if (blockedDigests.contains(saltedDigest(normalized))) {
                    hits.add(new Hit(candidate.path(), candidate.lineNumber()));
                    break;
                }
            }
        }
        if (hits.isEmpty()) {
            return new Verdict(Outcome.ALLOWED, 0, List.of());
        }
        return new Verdict(Outcome.BLOCKED, 1, List.copyOf(hits));
    }

    String saltedDigest(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((salt + token).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hashed.length * 2);
            for (byte value : hashed) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}

package com.eneik.factory.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Test-scope implementation of the entity leak guard used by the falsification suite.
 *
 * <p>This class exists so the guard's hash-comparison and reporting contract can be exercised
 * deterministically without shelling out to the Python script for every unit-level assertion. The
 * end-to-end behaviour of {@code scripts/entity_leak_guard.py} is covered separately by
 * {@code EntityLeakGuardScriptIT}.
 */
final class EntityLeakGuard {

    private final Set<String> blockedHashes;

    EntityLeakGuard(List<String> blockedHashes) {
        this.blockedHashes = Set.copyOf(blockedHashes);
    }

    boolean matchesBlockedHash(String candidate) {
        return blockedHashes.contains(candidate);
    }

    EntityLeakGuardResult scan(Path root) throws IOException {
        List<EntityLeakGuardFinding> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files =
                    walk.filter(Files::isRegularFile)
                            .filter(p -> !p.getFileName().toString().equals("blocked_hashes.json"))
                            .toList();
            for (Path file : files) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String token : tokenize(content)) {
                    String hash = sha256Hex(token);
                    if (matchesBlockedHash(hash)) {
                        findings.add(
                                new EntityLeakGuardFinding(
                                        hash, root.relativize(file).toString()));
                    }
                }
            }
        }
        return new EntityLeakGuardResult(findings);
    }

    private static List<String> tokenize(String content) {
        List<String> tokens = new ArrayList<>();
        for (String raw : content.split("[^A-Za-z0-9_-]+")) {
            if (!raw.isEmpty()) {
                tokens.add(raw);
            }
        }
        return tokens;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

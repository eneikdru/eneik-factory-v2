package com.eneik.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Test-scoped reference implementation of the entity leak guard used by the
 * falsification suite. It mirrors the contract of scripts/entity_leak_guard.py:
 * scan candidate files, hash their tokens, and report matches by hash and path
 * only. It never echoes plaintext tokens.
 */
final class EntityLeakGuard {

    private EntityLeakGuard() {}

    static EntityLeakGuardResult scan(List<Path> files, List<String> blockedHashes) throws IOException {
        Set<String> blocked = blockedHashes.stream()
                .map(String::toLowerCase)
                .collect(Collectors.toSet());
        List<EntityLeakGuardMatch> matches = new ArrayList<>();
        for (Path file : files) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            for (String token : tokenize(content)) {
                String hash = sha256Hex(token);
                if (blocked.contains(hash)) {
                    matches.add(new EntityLeakGuardMatch(hash, file.toString()));
                }
            }
        }
        return new EntityLeakGuardResult(matches);
    }

    private static List<String> tokenize(String content) {
        List<String> tokens = new ArrayList<>();
        for (String raw : content.split("[^A-Za-z0-9_-]+")) {
            if (!raw.isBlank()) {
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

package com.eneik.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Test-only reimplementation of the guard's hash comparison contract.
 *
 * <p>This mirrors the semantics that {@code scripts/entity_leak_guard.py} must uphold: a blocked
 * hash matches when the SHA-256 digest of a whitespace-delimited token in the scanned content
 * equals a blocked digest. Keeping the contract here lets the unit tests falsify the comparison
 * logic without shelling out to Python for every assertion.
 */
final class EntityLeakGuardSupport {

    private EntityLeakGuardSupport() {}

    static List<String> scanForBlockedHashes(String content, List<String> blockedHashes) {
        List<String> normalizedBlocked = new ArrayList<>();
        for (String hash : blockedHashes) {
            normalizedBlocked.add(hash.toLowerCase(Locale.ROOT));
        }

        List<String> matches = new ArrayList<>();
        for (String token : content.split("\\s+")) {
            String trimmed = token.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            String digest = sha256Hex(trimmed);
            if (normalizedBlocked.contains(digest)) {
                matches.add(digest);
            }
        }
        return matches;
    }

    static String formatFinding(String hash, String path) {
        return "BLOCKED_ENTITY hash=" + hash + " path=" + path;
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

package com.eneik.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Pure, side-effect-free helpers extracted from the entity leak guard so that
 * the hashing, matching, parsing and exit-code mapping can be unit tested
 * without spawning a process or touching the filesystem.
 *
 * <p>This class is intentionally package-private and lives in the test source
 * tree: it is a test-support mirror of the guard's pure logic, kept in lockstep
 * with {@code scripts/entity_leak_guard.py}. If the script's logic changes, this
 * mirror must change with it (the integration test in
 * {@code EntityLeakGuardIntegrationTest} exercises the real script and will
 * catch drift).
 */
final class EntityLeakGuardLogic {

    private static final Pattern HEX64 = Pattern.compile("^[0-9a-fA-F]{64}$");

    private EntityLeakGuardLogic() {
    }

    static String saltedDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((salt + ":" + token).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean digestMatches(String expectedDigest, String salt, String token) {
        if (expectedDigest == null || salt == null || token == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedDigest.toLowerCase().getBytes(StandardCharsets.UTF_8),
                saltedDigest(salt, token).getBytes(StandardCharsets.UTF_8));
    }

    static List<String> parseBlockedHashes(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String raw : lines) {
            if (raw == null) {
                continue;
            }
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (HEX64.matcher(trimmed).matches()) {
                out.add(trimmed.toLowerCase());
            }
        }
        return out;
    }

    static int exitCodeFor(boolean leakDetected, boolean error) {
        if (error) {
            return 2;
        }
        return leakDetected ? 1 : 0;
    }
}

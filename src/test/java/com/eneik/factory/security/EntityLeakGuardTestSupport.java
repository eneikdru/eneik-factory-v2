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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Test-only re-implementation of the pure parts of scripts/entity_leak_guard.py
 * so the guard's logic can be verified from the JVM test suite without shelling
 * out to Python for the unit tier. The integration and end-to-end tiers invoke
 * the real script.
 */
final class EntityLeakGuardTestSupport {

    private static final Pattern HEX_DIGEST = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]+");

    private EntityLeakGuardTestSupport() {
    }

    static List<String> loadBlockedDigests(Path blockedHashesFile) throws IOException {
        String raw = Files.readString(blockedHashesFile, StandardCharsets.UTF_8);
        List<String> digests = new ArrayList<>();
        Matcher matcher = Pattern.compile("\"([^\"]*)\"").matcher(raw);
        while (matcher.find()) {
            String candidate = matcher.group(1).trim();
            if (HEX_DIGEST.matcher(candidate).matches()) {
                digests.add(candidate);
            }
        }
        return digests;
    }

    static int exitCodeFor(boolean leakDetected) {
        return leakDetected ? 1 : 0;
    }

    static boolean scanFile(Path file, String salt, List<String> blockedDigests) throws IOException {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        Matcher matcher = TOKEN.matcher(content);
        while (matcher.find()) {
            String digest = saltedDigest(salt, matcher.group());
            if (blockedDigests.contains(digest)) {
                return true;
            }
        }
        return false;
    }

    static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }
}

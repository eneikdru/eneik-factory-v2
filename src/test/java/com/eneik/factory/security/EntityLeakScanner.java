package com.eneik.factory.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Minimal in-process scanner used by the integration test to exercise the registry
 * and audit wiring without shelling out to the Python gate.
 *
 * <p>It mirrors the semantics of {@code scripts/entity_leak_guard.py}: tokenise each
 * line, hash each candidate with the fixed salt, and report a finding when the digest
 * is in the blocked set. The finding never carries the blocked value.
 */
final class EntityLeakScanner {

    private static final Pattern TOKEN = Pattern.compile("ENT-\\d{3}");

    private EntityLeakScanner() {
    }

    static List<LeakFinding> scan(Path root, Set<String> blockedDigests, String salt) throws IOException {
        List<LeakFinding> findings = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    Matcher m = TOKEN.matcher(lines.get(i));
                    while (m.find()) {
                        String candidate = m.group();
                        if (blockedDigests.contains(digest(candidate, salt))) {
                            findings.add(new LeakFinding(
                                    root.relativize(file).toString().replace('\\', '/'), i + 1));
                        }
                    }
                }
            }
        }
        return findings;
    }

    private static String digest(String token, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest((salt + token).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

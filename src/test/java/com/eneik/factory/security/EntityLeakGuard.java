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
import java.util.stream.Stream;

/**
 * Test-support facade over the Python entity leak guard.
 *
 * <p>This class exists so that Java tests can exercise the guard's hash-comparison and catalogue
 * validation logic without shelling out for every assertion. It mirrors the contract of
 * scripts/entity_leak_guard.py: a blocked token is identified by its SHA-256 hash, and a report
 * names only the hash and the file path, never the plaintext token.
 */
final class EntityLeakGuard {

  private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{64}");

  private EntityLeakGuard() {}

  static EntityLeakGuardResult scan(Path root, Path blockedHashesFile) throws IOException {
    List<String> hashes;
    try {
      hashes = loadBlockedHashes(blockedHashesFile);
    } catch (IOException e) {
      return new EntityLeakGuardResult(2, List.of());
    }
    if (hashes.isEmpty()) {
      return new EntityLeakGuardResult(2, List.of());
    }

    List<EntityLeakGuardResult.Match> matches = new ArrayList<>();
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : (Iterable<Path>) paths.filter(Files::isRegularFile)::iterator) {
        String content;
        try {
          content = Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
          continue;
        }
        for (String hash : hashes) {
          if (content.contains(hash)) {
            matches.add(new EntityLeakGuardResult.Match(hash, path.toString()));
          }
        }
      }
    }
    return new EntityLeakGuardResult(matches.isEmpty() ? 0 : 1, matches);
  }

  static List<String> loadBlockedHashes(Path blockedHashesFile) throws IOException {
    String json = Files.readString(blockedHashesFile, StandardCharsets.UTF_8);
    List<String> hashes = new ArrayList<>();
    Matcher matcher = HASH_PATTERN.matcher(json);
    while (matcher.find()) {
      hashes.add(matcher.group());
    }
    if (hashes.isEmpty() && !json.trim().startsWith("{")) {
      throw new IOException("malformed blocked_hashes catalogue");
    }
    return hashes;
  }

  static String sha256Hex(String value) throws NoSuchAlgorithmException {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
  }
}

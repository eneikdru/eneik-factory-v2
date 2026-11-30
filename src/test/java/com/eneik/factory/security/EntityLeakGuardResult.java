package com.eneik.factory.security;

import java.util.List;

/** Result of a leak-guard scan: exit code plus the matches found. */
final class EntityLeakGuardResult {

  private final int exitCode;
  private final List<Match> matches;

  EntityLeakGuardResult(int exitCode, List<Match> matches) {
    this.exitCode = exitCode;
    this.matches = List.copyOf(matches);
  }

  int exitCode() {
    return exitCode;
  }

  List<Match> matches() {
    return matches;
  }

  /** A single leak match: the blocked hash and the file path where it was found. */
  static final class Match {
    private final String hash;
    private final String filePath;

    Match(String hash, String filePath) {
      this.hash = hash;
      this.filePath = filePath;
    }

    String hash() {
      return hash;
    }

    String filePath() {
      return filePath;
    }

    @Override
    public String toString() {
      return "Match{hash=" + hash + ", filePath=" + filePath + "}";
    }
  }
}

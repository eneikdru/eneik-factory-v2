package com.eneik.security;

/** A single leak-guard hit: the hash and the file path, nothing else. */
record EntityLeakGuardMatch(String hash, String filePath) {
}

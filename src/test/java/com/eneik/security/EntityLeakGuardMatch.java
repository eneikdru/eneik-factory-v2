package com.eneik.security;

/** A single leak-guard match, identified by hash and file path only. */
record EntityLeakGuardMatch(String hash, String filePath) {}

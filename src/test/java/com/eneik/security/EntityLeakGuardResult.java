package com.eneik.security;

import java.util.List;

/** Immutable result of a leak-guard scan. */
record EntityLeakGuardResult(int exitCode, List<EntityLeakGuardMatch> matches) {

    EntityLeakGuardResult {
        matches = List.copyOf(matches);
    }
}

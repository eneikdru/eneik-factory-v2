package com.eneik.factory.security;

/**
 * A single leak finding: file and line only. The blocked value is deliberately
 * absent so it can never be printed by an operator-facing report.
 */
record LeakFinding(String relativePath, int lineNumber) {

    @Override
    public String toString() {
        return relativePath + ":" + lineNumber;
    }
}

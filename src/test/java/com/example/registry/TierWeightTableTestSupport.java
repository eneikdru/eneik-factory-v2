package com.example.registry;

import java.util.Map;

/**
 * Test-only factory that exposes an unvalidated tier table so guards that
 * depend on malformed configuration can be exercised.
 */
final class TierWeightTableTestSupport {

    private TierWeightTableTestSupport() {
    }

    static TierWeightTable of(Map<String, TierWeight> tiers) {
        return TierWeightTable.unvalidatedForTest(tiers);
    }
}

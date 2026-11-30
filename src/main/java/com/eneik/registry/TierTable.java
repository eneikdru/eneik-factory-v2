package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The single tier table. Holds the only authoritative T1/T2/T3 weights in the codebase;
 * no other class may declare those numeric constants.
 */
public final class TierTable {

    private final Map<String, TierWeight> byCode;

    private TierTable(Map<String, TierWeight> byCode) {
        this.byCode = Collections.unmodifiableMap(byCode);
    }

    /**
     * Builds the tier table and validates it against the mandated contract:
     * T3 = 5.0/8.0, T2 = 2.5/4.0, T1 = 1.0/1.5. Any contradiction fails at startup.
     */
    public static TierTable of(Collection<TierWeight> tiers) {
        Objects.requireNonNull(tiers, "tiers");
        Map<String, TierWeight> byCode = new LinkedHashMap<>();
        for (TierWeight tier : tiers) {
            TierWeight previous = byCode.put(tier.tierCode(), tier);
            if (previous != null) {
                throw new IllegalStateException("duplicate tier definition: " + tier.tierCode());
            }
        }
        requireTier(byCode, "T1", "1.0", "1.5");
        requireTier(byCode, "T2", "2.5", "4.0");
        requireTier(byCode, "T3", "5.0", "8.0");
        if (byCode.size() != 3) {
            throw new IllegalStateException("tier table must contain exactly T1, T2, T3");
        }
        return new TierTable(byCode);
    }

    private static void requireTier(Map<String, TierWeight> byCode, String code, String base, String max) {
        TierWeight tier = byCode.get(code);
        if (tier == null) {
            throw new IllegalStateException("missing tier definition: " + code);
        }
        if (tier.baseWeight().compareTo(new BigDecimal(base)) != 0
                || tier.maxWeight().compareTo(new BigDecimal(max)) != 0) {
            throw new IllegalStateException("tier " + code + " contradicts the mandated weights");
        }
    }

    public TierWeight require(String tierCode) {
        TierWeight tier = byCode.get(tierCode);
        if (tier == null) {
            throw new IllegalArgumentException("unknown tier: " + tierCode);
        }
        return tier;
    }

    public boolean contains(String tierCode) {
        return byCode.containsKey(tierCode);
    }

    public Collection<TierWeight> all() {
        return byCode.values();
    }
}

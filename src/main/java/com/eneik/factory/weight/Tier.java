package com.eneik.factory.weight;

/**
 * Weight tiers of the entity registry.
 *
 * <p>Ordering is strict: T3 &gt; T2 &gt; T1. The tier table supplies the base and max weights.
 */
public enum Tier {
    T1,
    T2,
    T3
}

package com.eneik.factory.weights;

/**
 * The three-tier weight hierarchy.
 *
 * <p>T3 (modern entities) outranks T2 (transitional) which outranks T1 (classical floor).
 * The enum is the single rigid designator for tier identity across the weight contract.</p>
 */
public enum Tier {
    T1,
    T2,
    T3
}

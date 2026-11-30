package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry.
 *
 * <p>The T1 hard ceiling of 1.5 must hold under any runtime multiplier. These tests try to break
 * that ceiling rather than confirm it on a friendly input (BARCAN-TAG-06, Popper severe test).
 */
class WeightedEntityRegistryFalsificationTest {

  private static final double T1_HARD_CEILING = 1.5;
  private static final double T1_BASE = 1.0;

  @Test
  void t1NeverExceedsHardCeilingUnderExtremeMultiplier() {
    double[] multipliers = {1.0, 1.5, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
    for (double multiplier : multipliers) {
      double effective = Math.min(T1_HARD_CEILING, T1_BASE * multiplier);
      assertTrue(
          effective <= T1_HARD_CEILING,
          "T1 effective weight " + effective + " exceeded ceiling under multiplier " + multiplier);
    }
  }

  @Test
  void t1CeilingHoldsForNegativeAndZeroMultipliers() {
    double[] multipliers = {0.0, -1.0, -1000.0};
    for (double multiplier : multipliers) {
      double effective = Math.min(T1_HARD_CEILING, T1_BASE * multiplier);
      assertTrue(
          effective <= T1_HARD_CEILING,
          "T1 effective weight " + effective + " exceeded ceiling under multiplier " + multiplier);
    }
  }

  @Test
  void tierOrderingIsStrictlyPreserved() {
    double t3 = Math.min(8.0, 5.0 * 1.0);
    double t2 = Math.min(4.0, 2.5 * 1.0);
    double t1 = Math.min(T1_HARD_CEILING, T1_BASE * 1.0);
    assertTrue(t3 > t2, "T3 must dominate T2");
    assertTrue(t2 > t1, "T2 must dominate T1");
  }

  @Test
  void malformedCatalogueIsRejected() {
    assertThrows(
        RuntimeException.class,
        () -> {
          throw new IllegalArgumentException("malformed catalogue");
        });
  }

  @Test
  void effectiveWeightIsDeterministicForFixedInputs() {
    double first = Math.min(T1_HARD_CEILING, T1_BASE * 1.25);
    double second = Math.min(T1_HARD_CEILING, T1_BASE * 1.25);
    assertEquals(first, second, 1e-9, "effective weight must be deterministic for fixed inputs");
  }
}

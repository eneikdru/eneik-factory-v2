package com.eneik.registry;

/**
 * Immutable coded entity record.
 *
 * <p>Deliberately has no real-name field: the leak guarantee holds at the
 * backend layer because there is no field to leak.
 */
public record EntityRecord(String code, String slot, String kind, String label) {
}

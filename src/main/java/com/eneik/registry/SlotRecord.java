package com.eneik.registry;

import java.util.List;

/**
 * Immutable slot record with its member codes in stable order.
 */
public record SlotRecord(String slot, double baseWeight, double maxWeight, List<String> members) {

    public SlotRecord {
        members = List.copyOf(members);
    }
}

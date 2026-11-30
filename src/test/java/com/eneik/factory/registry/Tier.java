package com.eneik.factory.registry;

/** Test-scope tier definition carrying the base and max weights from the EWO-01 contract. */
enum Tier {
    T1(1.0, 1.5),
    T2(2.5, 4.0),
    T3(5.0, 8.0);

    private final double baseWeight;
    private final double maxWeight;

    Tier(double baseWeight, double maxWeight) {
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    double baseWeight() {
        return baseWeight;
    }

    double maxWeight() {
        return maxWeight;
    }
}

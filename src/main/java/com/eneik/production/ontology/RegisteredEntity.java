package com.eneik.production.ontology;

import java.util.Objects;

/** One registered entity carrying its tier and the weights resolved from the tier table. */
public final class RegisteredEntity {

    private final String code;
    private final TierWeight tierWeight;

    public RegisteredEntity(String code, TierWeight tierWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.tierWeight = Objects.requireNonNull(tierWeight, "tierWeight");
    }

    public String code() {
        return code;
    }

    public String tier() {
        return tierWeight.tier();
    }

    public double baseWeight() {
        return tierWeight.baseWeight();
    }

    public double maxWeight() {
        return tierWeight.maxWeight();
    }

    public double effectiveWeight(double runtimeMultiplier) {
        return tierWeight.effectiveWeight(runtimeMultiplier);
    }

    @Override
    public String toString() {
        return "RegisteredEntity{" + code + ", " + tierWeight + "}";
    }
}

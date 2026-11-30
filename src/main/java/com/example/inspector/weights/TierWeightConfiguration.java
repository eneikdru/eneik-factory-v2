package com.example.inspector.weights;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Binds the single tier weight configuration source and exposes the validated tier table.
 *
 * <p>Validation happens while the bean is created, so a contradicting configuration aborts
 * startup instead of producing a silently wrong ranking at runtime.
 */
@Configuration
@ConfigurationProperties(prefix = "entity.weights")
public class TierWeightConfiguration {

    private Map<String, TierProperties> tiers = new LinkedHashMap<>();

    public Map<String, TierProperties> getTiers() {
        return tiers;
    }

    public void setTiers(Map<String, TierProperties> tiers) {
        this.tiers = tiers == null ? new LinkedHashMap<>() : tiers;
    }

    @Bean
    public TierWeightTable tierWeightTable() {
        Map<String, TierWeight> configured = new LinkedHashMap<>();
        for (Map.Entry<String, TierProperties> entry : tiers.entrySet()) {
            TierProperties props = entry.getValue();
            configured.put(entry.getKey(),
                    new TierWeight(entry.getKey(), props.getBaseWeight(), props.getMaxWeight()));
        }
        return TierWeightTable.of(configured);
    }

    /** Mutable binding target for one tier's configured weights. */
    public static class TierProperties {

        private double baseWeight;
        private double maxWeight;

        public double getBaseWeight() {
            return baseWeight;
        }

        public void setBaseWeight(double baseWeight) {
            this.baseWeight = baseWeight;
        }

        public double getMaxWeight() {
            return maxWeight;
        }

        public void setMaxWeight(double maxWeight) {
            this.maxWeight = maxWeight;
        }
    }
}

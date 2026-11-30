package com.example.registry;

import java.util.List;
import java.util.Optional;

/** Read-only registry access. Consumers work exclusively with codes. */
public interface EntityRegistry {

    Optional<EntityRegistryEntry> findByCode(String code);

    List<String> findCodesBySlot(String slot);
}

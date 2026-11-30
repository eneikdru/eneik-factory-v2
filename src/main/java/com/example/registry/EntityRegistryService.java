package com.example.registry;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Read-only lookup service. Resolves codes to slots and slots to member codes.
 * Every response is code-only; no real-name field exists in any DTO.
 */
public final class EntityRegistryService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-[0-9]{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-[A-Z0-9-]+$");

    private final EntityRegistry registry;

    public EntityRegistryService(EntityRegistry registry) {
        this.registry = registry;
    }

    public EntityRegistryEntry resolveCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new RegistryException(RegistryErrorCode.REGISTRY_CODE_MALFORMED);
        }
        Optional<EntityRegistryEntry> found = registry.findByCode(code);
        if (found.isEmpty()) {
            throw new RegistryException(RegistryErrorCode.REGISTRY_CODE_NOT_FOUND);
        }
        return found.get();
    }

    public List<String> resolveSlot(String slot) {
        if (slot == null || !SLOT_PATTERN.matcher(slot).matches()) {
            throw new RegistryException(RegistryErrorCode.REGISTRY_SLOT_NOT_FOUND);
        }
        List<String> codes = registry.findCodesBySlot(slot);
        if (codes.isEmpty()) {
            throw new RegistryException(RegistryErrorCode.REGISTRY_SLOT_NOT_FOUND);
        }
        return codes;
    }
}

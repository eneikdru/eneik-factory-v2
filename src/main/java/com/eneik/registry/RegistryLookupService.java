package com.eneik.registry;

import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Read-only registry lookup service.
 *
 * <p>Resolves codes to slots and slots to member codes. Every failure is a
 * coded {@link RegistryException}; no real-name-bearing detail is ever
 * produced.
 */
@Service
public class RegistryLookupService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-[0-9]{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^T[0-9]+$");

    private final EntityRegistry registry;

    public RegistryLookupService(EntityRegistry registry) {
        this.registry = registry;
    }

    public EntityRecord resolveCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new RegistryException(RegistryErrorCode.REGISTRY_CODE_MALFORMED);
        }
        return registry.findByCode(code)
                .orElseThrow(() -> new RegistryException(RegistryErrorCode.REGISTRY_CODE_NOT_FOUND));
    }

    public SlotRecord resolveSlot(String slot) {
        if (slot == null || !SLOT_PATTERN.matcher(slot).matches()) {
            throw new RegistryException(RegistryErrorCode.REGISTRY_SLOT_MALFORMED);
        }
        return registry.findBySlot(slot)
                .orElseThrow(() -> new RegistryException(RegistryErrorCode.REGISTRY_SLOT_NOT_FOUND));
    }
}

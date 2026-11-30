package com.eneik.registry;

/**
 * Coded error identifiers for the registry lookup service.
 *
 * <p>Rigid designator: each constant has exactly one meaning across the whole
 * system. Responses carry only these identifiers, never a stack trace or file
 * content that could carry a real name.
 */
public enum RegistryErrorCode {
    REGISTRY_CODE_NOT_FOUND,
    REGISTRY_CODE_MALFORMED,
    REGISTRY_SLOT_NOT_FOUND,
    REGISTRY_SLOT_MALFORMED
}

package com.eneik.factory.verification;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates registry entity codes against the catalogue contract.
 *
 * <p>Codes must be non-blank, upper-case, and match {@code ^[A-Z][A-Z0-9_]*$}.
 * A code that collides with a blocked hash is rejected: the registry must never
 * accept a plaintext blocked token as a code.</p>
 */
public final class RegistryCodeValidator {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]*$");

    private final Set<String> blockedHashes;

    public RegistryCodeValidator(Set<String> blockedHashes) {
        this.blockedHashes = blockedHashes == null ? Set.of() : Set.copyOf(blockedHashes);
    }

    public boolean isValid(String code) {
        if (code == null || code.isBlank()) {
            return false;
        }
        if (!CODE_PATTERN.matcher(code).matches()) {
            return false;
        }
        return !blockedHashes.contains(code.toLowerCase(Locale.ROOT));
    }
}

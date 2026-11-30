package com.eneik.registry;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Read-only registry lookup: code to slot, slot to member codes.
 *
 * <p>Both directions are pure functions of the loaded registry. Member codes are
 * returned in a stable order (ascending code string) so that repeated calls and
 * repeated test runs produce identical output.
 */
public final class RegistryLookupService {

    /** A well-formed code: prefix, dash, at least three digits. */
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z]{2,8}-[0-9]{3,}$");

    private final Map<String, RegistryEntry> byCode;
    private final Map<String, List<String>> codesBySlot;

    private RegistryLookupService(Map<String, RegistryEntry> byCode, Map<String, List<String>> codesBySlot) {
        this.byCode = byCode;
        this.codesBySlot = codesBySlot;
    }

    /** Loads the registry from a classpath resource holding one entry per line. */
    public static RegistryLookupService fromClasspath(String resourcePath) {
        InputStream stream = RegistryLookupService.class.getClassLoader().getResourceAsStream(resourcePath);
        if (stream == null) {
            throw new IllegalStateException("registry resource not found on classpath: " + resourcePath);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            return fromLines(reader.lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException("failed to read registry resource: " + resourcePath, e);
        }
    }

    /**
     * Builds a service from raw registry lines. Blank lines and lines starting with
     * {@code #} are ignored. Each remaining line is tab-separated:
     * code, slot, kind, base_weight, max_weight.
     */
    public static RegistryLookupService fromLines(List<String> lines) {
        Map<String, RegistryEntry> byCode = new LinkedHashMap<>();
        Map<String, List<String>> codesBySlot = new TreeMap<>();

        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\t");
            if (parts.length != 5) {
                throw new IllegalStateException("malformed registry line: " + line);
            }
            RegistryEntry entry = new RegistryEntry(
                    parts[0].trim(),
                    parts[1].trim(),
                    parts[2].trim(),
                    Double.parseDouble(parts[3].trim()),
                    Double.parseDouble(parts[4].trim()));
            if (byCode.putIfAbsent(entry.code(), entry) != null) {
                throw new IllegalStateException("duplicate registry code: " + entry.code());
            }
            codesBySlot.computeIfAbsent(entry.slot(), key -> new ArrayList<>()).add(entry.code());
        }

        Map<String, List<String>> frozen = new TreeMap<>();
        for (Map.Entry<String, List<String>> slot : codesBySlot.entrySet()) {
            List<String> codes = new ArrayList<>(slot.getValue());
            Collections.sort(codes);
            frozen.put(slot.getKey(), Collections.unmodifiableList(codes));
        }
        return new RegistryLookupService(Collections.unmodifiableMap(byCode), Collections.unmodifiableMap(frozen));
    }

    /** True when the code is syntactically well-formed. */
    public static boolean isWellFormedCode(String code) {
        return code != null && CODE_PATTERN.matcher(code).matches();
    }

    /**
     * Resolves a code to its owning slot and coded metadata.
     *
     * @throws RegistryLookupException with {@link RegistryErrorCode#MALFORMED_CODE} for a
     *     syntactically invalid code, or {@link RegistryErrorCode#UNKNOWN_CODE} for a
     *     well-formed code that is not registered.
     */
    public RegistryEntry resolveCode(String code) {
        if (!isWellFormedCode(code)) {
            throw new RegistryLookupException(RegistryErrorCode.MALFORMED_CODE);
        }
        RegistryEntry entry = byCode.get(code);
        if (entry == null) {
            throw new RegistryLookupException(RegistryErrorCode.UNKNOWN_CODE);
        }
        return entry;
    }

    /**
     * Resolves a slot to all of its member codes, in stable ascending order.
     *
     * @throws RegistryLookupException with {@link RegistryErrorCode#MALFORMED_SLOT} for a
     *     blank slot, or {@link RegistryErrorCode#UNKNOWN_SLOT} for a slot with no members.
     */
    public List<String> resolveSlot(String slot) {
        if (slot == null || slot.isBlank()) {
            throw new RegistryLookupException(RegistryErrorCode.MALFORMED_SLOT);
        }
        List<String> codes = codesBySlot.get(slot);
        if (codes == null) {
            throw new RegistryLookupException(RegistryErrorCode.UNKNOWN_SLOT);
        }
        return codes;
    }

    /** Optional-returning variant of {@link #resolveCode(String)} for internal callers. */
    public Optional<RegistryEntry> findCode(String code) {
        if (!isWellFormedCode(code)) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }
}

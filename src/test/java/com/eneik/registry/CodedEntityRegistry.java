package com.eneik.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Test-scoped minimal catalogue parser used by the falsification suite. It
 * enforces the same validation contract as the production registry: a code
 * must be non-blank and a tier must be one of T1/T2/T3.
 */
final class CodedEntityRegistry {

    private static final Pattern ENTITY = Pattern.compile(
            "\\{\\s*\"code\"\\s*:\\s*\"([^\"]*)\"\\s*,\\s*\"tier\"\\s*:\\s*\"([^\"]*)\"\\s*\\}");
    private static final Pattern TIER = Pattern.compile("T[123]");

    private CodedEntityRegistry() {}

    static List<CodedEntity> parse(String raw) {
        if (raw == null || raw.isBlank() || !raw.trim().startsWith("{")) {
            throw new IllegalArgumentException("catalogue is not a JSON object");
        }
        List<CodedEntity> entities = new ArrayList<>();
        Matcher matcher = ENTITY.matcher(raw);
        while (matcher.find()) {
            String code = matcher.group(1);
            String tier = matcher.group(2);
            if (code.isBlank()) {
                throw new IllegalArgumentException("entity code must not be blank");
            }
            if (!TIER.matcher(tier).matches()) {
                throw new IllegalArgumentException("unknown tier: " + tier);
            }
            entities.add(new CodedEntity(code, tier));
        }
        if (entities.isEmpty()) {
            throw new IllegalArgumentException("catalogue contains no valid entities");
        }
        return entities;
    }
}

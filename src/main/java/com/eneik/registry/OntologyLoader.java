package com.eneik.registry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal, dependency-free loader for docs/factory-2.0/ONTOLOGY_ENTITIES.json.
 *
 * <p>Parses the flat entity array with a strict regex over the known schema; the file is
 * machine-generated and schema-stable, so a full JSON parser would be a redundant abstraction.
 */
public final class OntologyLoader {

    private static final Pattern ENTITY = Pattern.compile(
            "\\{\\s*\"id\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*"
                    + "\"tier\"\\s*:\\s*\"(T1|T2|T3)\"\\s*,\\s*"
                    + "\"base_weight\"\\s*:\\s*([0-9.]+)\\s*,\\s*"
                    + "\"max_weight\"\\s*:\\s*([0-9.]+)\\s*\\}");

    private OntologyLoader() {
    }

    public static List<EntityDefinition> load(Path path) throws IOException {
        return parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
    }

    public static List<EntityDefinition> loadFromClasspath(String resource) throws IOException {
        try (InputStream in = OntologyLoader.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("resource not found: " + resource);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    static List<EntityDefinition> parse(String json) {
        List<EntityDefinition> result = new ArrayList<>();
        Matcher matcher = ENTITY.matcher(json);
        while (matcher.find()) {
            result.add(new EntityDefinition(
                    matcher.group(1),
                    Tier.valueOf(matcher.group(2)),
                    Double.parseDouble(matcher.group(3)),
                    Double.parseDouble(matcher.group(4))));
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("ontology contains no entities");
        }
        return result;
    }
}

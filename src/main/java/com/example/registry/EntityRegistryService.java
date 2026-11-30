package com.example.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * Read-only coded entity registry.
 *
 * <p>Resolves codes to slots and slots to member codes. The service never
 * exposes a real-name field: only coded metadata is returned.
 */
@Service
public class EntityRegistryService {

    private final Map<String, EntityRecord> byCode;
    private final Map<String, List<String>> codesBySlot;

    public EntityRegistryService() {
        this(loadDefault());
    }

    public EntityRegistryService(JsonNode root) {
        Map<String, EntityRecord> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new TreeMap<>();

        JsonNode entities = root.path("entities");
        if (entities.isArray()) {
            for (JsonNode node : entities) {
                String code = node.path("code").asText(null);
                String slot = node.path("slot").asText(null);
                if (code == null || slot == null) {
                    continue;
                }
                EntityRecord record = new EntityRecord(
                        code,
                        slot,
                        node.path("tier").asText(null),
                        node.path("base_weight").asDouble(0.0),
                        node.path("max_weight").asDouble(0.0),
                        toMetadata(node.path("metadata")));
                codeIndex.put(code, record);
                slotIndex.computeIfAbsent(slot, k -> new ArrayList<>()).add(code);
            }
        }

        for (Map.Entry<String, List<String>> entry : slotIndex.entrySet()) {
            Collections.sort(entry.getValue());
        }

        this.byCode = Collections.unmodifiableMap(codeIndex);
        this.codesBySlot = Collections.unmodifiableMap(slotIndex);
    }

    public Optional<EntityRecord> resolveCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }

    public Optional<List<String>> resolveSlot(String slot) {
        if (slot == null) {
            return Optional.empty();
        }
        List<String> codes = codesBySlot.get(slot);
        if (codes == null) {
            return Optional.empty();
        }
        return Optional.of(Collections.unmodifiableList(new ArrayList<>(codes)));
    }

    private static Map<String, String> toMetadata(JsonNode node) {
        Map<String, String> metadata = new LinkedHashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(e -> metadata.put(e.getKey(), e.getValue().asText()));
        }
        return Collections.unmodifiableMap(metadata);
    }

    private static JsonNode loadDefault() {
        try (InputStream in = new ClassPathResource("factory-2.0/ONTOLOGY_ENTITIES.json").getInputStream()) {
            return new ObjectMapper().readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("entity registry data unavailable", e);
        }
    }
}

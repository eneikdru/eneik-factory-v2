package com.eneik.registry;

import com.eneik.ontology.registry.OntologyEntity;
import com.eneik.ontology.registry.OntologyRegistryService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Read-only registry lookup service resolving codes to slots and slots to member codes.
 *
 * <p>Every response carries coded identifiers only. There is deliberately no field for a
 * personal or real name anywhere in the returned types, so a leak is unrepresentable at the
 * type level rather than merely filtered at runtime.
 *
 * <p>Error handling follows the coded-outcome contract: an unknown code yields
 * {@code REGISTRY_ENTITY_NOT_FOUND} (HTTP 404) and a malformed code yields
 * {@code REGISTRY_CODE_MALFORMED} (HTTP 400). Neither outcome carries a stack trace or any
 * file content.
 */
public final class CodedEntityLookupService {

    public static final String ERROR_ENTITY_NOT_FOUND = "REGISTRY_ENTITY_NOT_FOUND";
    public static final String ERROR_SLOT_NOT_FOUND = "REGISTRY_SLOT_NOT_FOUND";
    public static final String ERROR_CODE_MALFORMED = "REGISTRY_CODE_MALFORMED";

    private static final Pattern ENTITY_CODE = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-\\d{2}");

    private final OntologyRegistryService ontology;

    public CodedEntityLookupService(OntologyRegistryService ontology) {
        this.ontology = Objects.requireNonNull(ontology, "ontology");
    }

    /**
     * Resolves a coded entity id to its owning slot and coded metadata.
     *
     * @param code the coded entity id, e.g. {@code ENT-042}
     * @return a found result, or a coded error result for malformed/unknown codes
     */
    public CodedLookupResult resolveCode(String code) {
        if (code == null || !ENTITY_CODE.matcher(code).matches()) {
            return CodedLookupResult.error(ERROR_CODE_MALFORMED, 400, code);
        }
        OntologyEntity entity = ontology.byCode(code);
        if (entity == null) {
            return CodedLookupResult.error(ERROR_ENTITY_NOT_FOUND, 404, code);
        }
        return CodedLookupResult.foundEntity(
                new CodedEntityView(entity.code(), entity.slot(), entity.baseWeight(), entity.maxWeight()));
    }

    /**
     * Resolves a coded slot id to all member entity codes in stable ascending order.
     *
     * @param slot the coded slot id, e.g. {@code SLOT-05}
     * @return a found result with sorted member codes, or a coded error result
     */
    public CodedLookupResult resolveSlot(String slot) {
        if (slot == null || !SLOT_CODE.matcher(slot).matches()) {
            return CodedLookupResult.error(ERROR_CODE_MALFORMED, 400, slot);
        }
        List<OntologyEntity> members = ontology.bySlot(slot);
        if (members == null || members.isEmpty()) {
            return CodedLookupResult.error(ERROR_SLOT_NOT_FOUND, 404, slot);
        }
        TreeSet<String> codes = new TreeSet<>();
        for (OntologyEntity member : members) {
            codes.add(member.code());
        }
        return CodedLookupResult.foundSlot(slot, Collections.unmodifiableList(new ArrayList<>(codes)));
    }
}

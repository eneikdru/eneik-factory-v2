package com.eneik.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RegistryLookupServiceTest {

    private RegistryLookupService service;

    @BeforeEach
    void setUp() {
        EntityRegistry registry = EntityRegistry.load(
                RegistryConfiguration.REGISTRY_RESOURCE, new ObjectMapper());
        service = new RegistryLookupService(registry);
    }

    @Test
    void resolvesKnownCodeToOwningSlot() {
        EntityRecord record = service.resolveCode("ENT-042");
        assertThat(record.code()).isEqualTo("ENT-042");
        assertThat(record.slot()).isEqualTo("T3");
        assertThat(record.kind()).isEqualTo("capability");
    }

    @Test
    void unknownCodeYieldsCodedNotFound() {
        assertThatThrownBy(() -> service.resolveCode("ENT-999"))
                .isInstanceOf(RegistryException.class)
                .extracting(e -> ((RegistryException) e).getErrorCode())
                .isEqualTo(RegistryErrorCode.REGISTRY_CODE_NOT_FOUND);
    }

    @Test
    void malformedCodeYieldsCodedBadRequest() {
        assertThatThrownBy(() -> service.resolveCode("not-a-code"))
                .isInstanceOf(RegistryException.class)
                .extracting(e -> ((RegistryException) e).getErrorCode())
                .isEqualTo(RegistryErrorCode.REGISTRY_CODE_MALFORMED);
    }

    @Test
    void slotMembersAreReturnedInStableOrder() {
        SlotRecord first = service.resolveSlot("T3");
        SlotRecord second = service.resolveSlot("T3");
        assertThat(first.members()).containsExactly("ENT-042", "ENT-043", "ENT-044");
        assertThat(second.members()).isEqualTo(first.members());
    }

    @Test
    void unknownSlotYieldsCodedNotFound() {
        assertThatThrownBy(() -> service.resolveSlot("T9"))
                .isInstanceOf(RegistryException.class)
                .extracting(e -> ((RegistryException) e).getErrorCode())
                .isEqualTo(RegistryErrorCode.REGISTRY_SLOT_NOT_FOUND);
    }

    @Test
    void malformedSlotYieldsCodedBadRequest() {
        assertThatThrownBy(() -> service.resolveSlot("slot"))
                .isInstanceOf(RegistryException.class)
                .extracting(e -> ((RegistryException) e).getErrorCode())
                .isEqualTo(RegistryErrorCode.REGISTRY_SLOT_MALFORMED);
    }

    @Test
    void entityRecordHasNoRealNameField() {
        List<String> componentNames = java.util.Arrays.stream(EntityRecord.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName)
                .toList();
        assertThat(componentNames).doesNotContain("realName", "name", "displayName");
    }
}

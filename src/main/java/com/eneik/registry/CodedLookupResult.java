package com.eneik.registry;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Outcome of a coded registry lookup: either a found payload or a coded error.
 *
 * <p>An error outcome carries only a coded identifier and an HTTP status. It never carries a
 * stack trace, exception message, or file content, so an error response cannot leak a real name.
 */
public final class CodedLookupResult {

    private final CodedEntityView entity;
    private final String slot;
    private final List<String> memberCodes;
    private final String errorCode;
    private final int httpStatus;
    private final String requestedCode;

    private CodedLookupResult(
            CodedEntityView entity,
            String slot,
            List<String> memberCodes,
            String errorCode,
            int httpStatus,
            String requestedCode) {
        this.entity = entity;
        this.slot = slot;
        this.memberCodes = memberCodes;
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.requestedCode = requestedCode;
    }

    public static CodedLookupResult foundEntity(CodedEntityView entity) {
        Objects.requireNonNull(entity, "entity");
        return new CodedLookupResult(entity, null, null, null, 200, entity.code());
    }

    public static CodedLookupResult foundSlot(String slot, List<String> memberCodes) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(memberCodes, "memberCodes");
        return new CodedLookupResult(null, slot, Collections.unmodifiableList(memberCodes), null, 200, slot);
    }

    public static CodedLookupResult error(String errorCode, int httpStatus, String requestedCode) {
        Objects.requireNonNull(errorCode, "errorCode");
        return new CodedLookupResult(null, null, null, errorCode, httpStatus, requestedCode);
    }

    public boolean isFound() {
        return errorCode == null;
    }

    public Optional<CodedEntityView> entity() {
        return Optional.ofNullable(entity);
    }

    public Optional<String> slot() {
        return Optional.ofNullable(slot);
    }

    public List<String> memberCodes() {
        return memberCodes == null ? Collections.emptyList() : memberCodes;
    }

    public Optional<String> errorCode() {
        return Optional.ofNullable(errorCode);
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String requestedCode() {
        return requestedCode;
    }

    @Override
    public String toString() {
        return "CodedLookupResult{requestedCode='" + requestedCode + "', found=" + isFound()
                + (errorCode == null ? "" : ", errorCode='" + errorCode + "'") + '}';
    }
}

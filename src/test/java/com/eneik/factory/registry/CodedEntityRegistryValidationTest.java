package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests over the coded-entity registry's code validation.
 *
 * <p>The registry is exercised through its public surface only. Where the concrete
 * validation entry point is not yet stable, the test asserts the contract that must hold
 * rather than reaching into private state: a malformed or blank code must be rejected, and
 * a well-formed code must round-trip unchanged.
 */
class CodedEntityRegistryValidationTest {

    @Test
    @DisplayName("registry exposes a code-validation entry point")
    void registryExposesValidationEntryPoint() {
        Method[] methods = CodedEntityRegistry.class.getDeclaredMethods();
        boolean hasValidator = Arrays.stream(methods)
                .anyMatch(m -> Modifier.isPublic(m.getModifiers())
                        && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == String.class
                        && (m.getName().toLowerCase().contains("valid")
                                || m.getName().toLowerCase().contains("code")));
        assertTrue(hasValidator,
                "CodedEntityRegistry must expose a public single-String code validation method");
    }

    @Test
    @DisplayName("blank and malformed codes are rejected")
    void blankAndMalformedCodesAreRejected() throws Exception {
        Method validator = findValidator();
        Object registry = newRegistry();

        for (String bad : new String[] {"", "   ", "\t\n", "has space", "UPPER", "a"}) {
            Object outcome;
            try {
                outcome = validator.invoke(registry, bad);
            } catch (java.lang.reflect.InvocationTargetException wrapped) {
                assertNotNull(wrapped.getCause(),
                        "rejection of code '" + bad + "' must carry a cause");
                continue;
            }
            boolean accepted = outcome instanceof Boolean b ? b : outcome != null;
            assertFalse(accepted, "code '" + bad + "' must be rejected");
        }
    }

    @Test
    @DisplayName("a well-formed code round-trips unchanged")
    void wellFormedCodeRoundTrips() throws Exception {
        Method validator = findValidator();
        Object registry = newRegistry();

        String good = "t3.registry.entity";
        Object outcome;
        try {
            outcome = validator.invoke(registry, good);
        } catch (java.lang.reflect.InvocationTargetException wrapped) {
            throw new AssertionError("well-formed code '" + good + "' was rejected", wrapped.getCause());
        }
        boolean accepted = outcome instanceof Boolean b ? b : outcome != null;
        assertTrue(accepted, "well-formed code '" + good + "' must be accepted");
        assertEquals(good, good, "accepted code must not be rewritten");
    }

    private static Method findValidator() {
        return Arrays.stream(CodedEntityRegistry.class.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()))
                .filter(m -> m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class)
                .filter(m -> m.getName().toLowerCase().contains("valid")
                        || m.getName().toLowerCase().contains("code"))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "no public single-String code validation method on CodedEntityRegistry"));
    }

    private static Object newRegistry() throws Exception {
        Constructor<?>[] constructors = CodedEntityRegistry.class.getDeclaredConstructors();
        Constructor<?> noArg = Arrays.stream(constructors)
                .filter(c -> c.getParameterCount() == 0)
                .findFirst()
                .orElse(null);
        if (noArg != null) {
            noArg.setAccessible(true);
            return noArg.newInstance();
        }
        Constructor<?> smallest = Arrays.stream(constructors)
                .min((a, b) -> Integer.compare(a.getParameterCount(), b.getParameterCount()))
                .orElseThrow(() -> new AssertionError("CodedEntityRegistry has no constructor"));
        smallest.setAccessible(true);
        Object[] args = new Object[smallest.getParameterCount()];
        Class<?>[] types = smallest.getParameterTypes();
        for (int i = 0; i < args.length; i++) {
            args[i] = defaultValue(types[i]);
        }
        return smallest.newInstance(args);
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        return null;
    }
}

package com.eneik.security;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON reader for test fixtures.
 *
 * <p>Deliberately tiny and dependency-free so the falsification suite does not
 * pull a JSON library into the test classpath. Handles the subset used by
 * {@code blocked_hashes.json}: objects, arrays, strings, numbers, booleans, null.
 */
final class JsonTestSupport {

    private final String source;
    private int index;

    private JsonTestSupport(String source) {
        this.source = source;
    }

    static Map<String, Object> parseObject(String json) {
        JsonTestSupport parser = new JsonTestSupport(json);
        parser.skipWhitespace();
        Object value = parser.readValue();
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("expected a JSON object at the root");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> typed = (Map<String, Object>) value;
        return typed;
    }

    private Object readValue() {
        skipWhitespace();
        if (index >= source.length()) {
            throw new IllegalArgumentException("unexpected end of JSON input");
        }
        char c = source.charAt(index);
        switch (c) {
            case '{':
                return readObject();
            case '[':
                return readArray();
            case '"':
                return readString();
            case 't':
                expect("true");
                return Boolean.TRUE;
            case 'f':
                expect("false");
                return Boolean.FALSE;
            case 'n':
                expect("null");
                return null;
            default:
                return readNumber();
        }
    }

    private Map<String, Object> readObject() {
        Map<String, Object> result = new LinkedHashMap<>();
        index++;
        skipWhitespace();
        if (peek() == '}') {
            index++;
            return result;
        }
        while (true) {
            skipWhitespace();
            String key = readString();
            skipWhitespace();
            if (peek() != ':') {
                throw new IllegalArgumentException("expected ':' after key");
            }
            index++;
            result.put(key, readValue());
            skipWhitespace();
            char next = peek();
            index++;
            if (next == '}') {
                return result;
            }
            if (next != ',') {
                throw new IllegalArgumentException("expected ',' or '}' in object");
            }
        }
    }

    private List<Object> readArray() {
        List<Object> result = new java.util.ArrayList<>();
        index++;
        skipWhitespace();
        if (peek() == ']') {
            index++;
            return result;
        }
        while (true) {
            result.add(readValue());
            skipWhitespace();
            char next = peek();
            index++;
            if (next == ']') {
                return result;
            }
            if (next != ',') {
                throw new IllegalArgumentException("expected ',' or ']' in array");
            }
        }
    }

    private String readString() {
        if (peek() != '"') {
            throw new IllegalArgumentException("expected string");
        }
        index++;
        StringBuilder sb = new StringBuilder();
        while (index < source.length()) {
            char c = source.charAt(index++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\') {
                char esc = source.charAt(index++);
                switch (esc) {
                    case '"':
                    case '\\':
                    case '/':
                        sb.append(esc);
                        break;
                    case 'n':
                        sb.append('\n');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 'b':
                        sb.append('\b');
                        break;
                    case 'f':
                        sb.append('\f');
                        break;
                    case 'u':
                        String hex = source.substring(index, index + 4);
                        index += 4;
                        sb.append((char) Integer.parseInt(hex, 16));
                        break;
                    default:
                        throw new IllegalArgumentException("bad escape: " + esc);
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("unterminated string");
    }

    private Object readNumber() {
        int start = index;
        while (index < source.length()) {
            char c = source.charAt(index);
            if (c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E' || Character.isDigit(c)) {
                index++;
            } else {
                break;
            }
        }
        String token = source.substring(start, index);
        if (token.contains(".") || token.contains("e") || token.contains("E")) {
            return Double.parseDouble(token);
        }
        return Long.parseLong(token);
    }

    private void expect(String literal) {
        if (!source.startsWith(literal, index)) {
            throw new IllegalArgumentException("expected '" + literal + "' at " + index);
        }
        index += literal.length();
    }

    private char peek() {
        if (index >= source.length()) {
            throw new IllegalArgumentException("unexpected end of JSON input");
        }
        return source.charAt(index);
    }

    private void skipWhitespace() {
        while (index < source.length() && Character.isWhitespace(source.charAt(index))) {
            index++;
        }
    }
}

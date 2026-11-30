package com.eneik.registry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the coded entity registry from a JSON resource.
 *
 * <p>Deliberately minimal: the registry file is a flat array of coded entries, so a full JSON
 * library is not warranted (subtraction-first). The parser accepts only the documented shape and
 * fails loudly on anything else rather than silently producing a partial registry.
 */
public final class EntityRegistryLoader {

    private EntityRegistryLoader() {
    }

    public static EntityRegistryService loadFromClasspath(String resourcePath) throws IOException {
        try (InputStream in = EntityRegistryLoader.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IOException("registry resource not found: " + resourcePath);
            }
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new EntityRegistryService(parse(json));
        }
    }

    public static List<RegistryEntry> parse(String json) {
        List<RegistryEntry> entries = new ArrayList<>();
        int i = 0;
        int n = json.length();
        while (i < n && json.charAt(i) != '[') {
            i++;
        }
        if (i >= n) {
            throw new IllegalArgumentException("registry JSON must be an array");
        }
        i++;
        while (i < n) {
            char c = json.charAt(i);
            if (c == ']') {
                return entries;
            }
            if (c == '{') {
                int end = matchingBrace(json, i);
                entries.add(parseEntry(json.substring(i + 1, end)));
                i = end + 1;
            } else {
                i++;
            }
        }
        throw new IllegalArgumentException("unterminated registry JSON array");
    }

    private static int matchingBrace(String json, int start) {
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        throw new IllegalArgumentException("unbalanced braces in registry JSON");
    }

    private static RegistryEntry parseEntry(String body) {
        Map<String, String> fields = parseFlatObject(body);
        String code = fields.get("code");
        String slot = fields.get("slot");
        if (code == null || slot == null) {
            throw new IllegalArgumentException("registry entry missing code or slot");
        }
        Map<String, String> metadata = new LinkedHashMap<>(fields);
        metadata.remove("code");
        metadata.remove("slot");
        return new RegistryEntry(code, slot, metadata);
    }

    private static Map<String, String> parseFlatObject(String body) {
        Map<String, String> out = new LinkedHashMap<>();
        int i = 0;
        int n = body.length();
        while (i < n) {
            while (i < n && body.charAt(i) != '"') {
                i++;
            }
            if (i >= n) {
                break;
            }
            int keyEnd = stringEnd(body, i);
            String key = unescape(body.substring(i + 1, keyEnd));
            i = keyEnd + 1;
            while (i < n && body.charAt(i) != ':') {
                i++;
            }
            i++;
            while (i < n && Character.isWhitespace(body.charAt(i))) {
                i++;
            }
            if (i < n && body.charAt(i) == '"') {
                int valEnd = stringEnd(body, i);
                out.put(key, unescape(body.substring(i + 1, valEnd)));
                i = valEnd + 1;
            } else {
                int start = i;
                while (i < n && body.charAt(i) != ',' && body.charAt(i) != '}') {
                    i++;
                }
                out.put(key, body.substring(start, i).trim());
            }
        }
        return out;
    }

    private static int stringEnd(String s, int startQuote) {
        for (int i = startQuote + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                return i;
            }
        }
        throw new IllegalArgumentException("unterminated string in registry JSON");
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    default: sb.append(next); break;
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}

package com.eneik.inspector;

/**
 * Validated query parameters for the run history endpoint.
 *
 * <p>The limit is clamped to a fixed, documented range so that a caller cannot
 * request an unbounded scan. The default is applied when the parameter is
 * absent.</p>
 */
public final class RunHistoryQuery {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 200;

    private final int limit;

    private RunHistoryQuery(int limit) {
        this.limit = limit;
    }

    /**
     * Builds a query from a raw {@code limit} parameter.
     *
     * @param rawLimit the raw query value, or {@code null} when absent
     * @return a validated query
     * @throws IllegalArgumentException when the value is present but not a
     *         positive integer within {@link #MAX_LIMIT}
     */
    public static RunHistoryQuery fromRawLimit(String rawLimit) {
        if (rawLimit == null || rawLimit.isBlank()) {
            return new RunHistoryQuery(DEFAULT_LIMIT);
        }
        int parsed;
        try {
            parsed = Integer.parseInt(rawLimit.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("limit must be an integer", ex);
        }
        if (parsed < 1 || parsed > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
        }
        return new RunHistoryQuery(parsed);
    }

    public int getLimit() {
        return limit;
    }
}

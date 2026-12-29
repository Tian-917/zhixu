package com.zhixu.common.web;

import java.util.List;
import java.util.function.Function;

public record PageQuery(int limit, String cursor) {
    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;
    public static final int MAX_CURSOR_LENGTH = 2048;

    public PageQuery {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        if (cursor != null && (cursor.isBlank() || cursor.length() > MAX_CURSOR_LENGTH)) {
            throw ApiError.INVALID_CURSOR.failure();
        }
    }

    public int fetchSize() {
        return limit + 1;
    }

    public record Page<T>(List<T> items, String nextCursor) {}

    /** Query one extra row. Continue after the last delivered row, never the extra one. */
    public <T> Page<T> page(List<T> rows, Function<T, String> encode) {
        var items = List.copyOf(rows.subList(0, Math.min(rows.size(), limit)));
        return new Page<>(items, rows.size() > limit ? encode.apply(items.get(limit - 1)) : null);
    }
}

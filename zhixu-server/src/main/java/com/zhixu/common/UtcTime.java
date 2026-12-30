package com.zhixu.common;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.time.format.DateTimeParseException;

import static com.zhixu.common.web.ApiError.VALIDATION_ERROR;

/** UTC DATETIME(6) storage and wire format shared by dated resources. */
public final class UtcTime {
    private UtcTime() {}

    public static LocalDateTime utc(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    public static Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    public static Instant parse(String value) {
        if (value == null) return null;
        try {
            if (!value.matches("[1-9]\\d{3}-\\d\\d-\\d\\dT[0-2]\\d:[0-5]\\d:[0-5]\\d(\\.\\d{1,6})?Z")) {
                throw VALIDATION_ERROR.failure();
            }
            return LocalDateTime.parse(value.substring(0, value.length() - 1)).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException invalid) {
            throw VALIDATION_ERROR.failure();
        }
    }
}

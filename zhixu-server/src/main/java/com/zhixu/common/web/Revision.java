package com.zhixu.common.web;

public final class Revision {
    private Revision() {}

    public static String etag(long revision) {
        if (revision < 1) {
            throw new IllegalArgumentException("Invalid revision");
        }
        return "\"" + revision + "\"";
    }

    /** Compare with a locked row or include the expected revision in the UPDATE. */
    public static void requireMatch(String ifMatch, long current) {
        if (ifMatch == null) {
            throw ApiError.VERSION_REQUIRED.failure();
        }
        if (!ifMatch.matches("\"[1-9][0-9]*\"")) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        if (!etag(current).equals(ifMatch)) {
            throw ApiError.VERSION_CONFLICT.failure();
        }
    }
}

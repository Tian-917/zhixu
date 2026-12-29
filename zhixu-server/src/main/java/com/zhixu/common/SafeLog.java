package com.zhixu.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Whitelist fields. Never pass a request, URL, exception message or stack trace. */
public final class SafeLog {
    private static final Logger LOG = LoggerFactory.getLogger(SafeLog.class);

    private SafeLog() {}

    public static IllegalStateException configurationError(String namesOnly) {
        LOG.error("{}", namesOnly);
        return new IllegalStateException(namesOnly);
    }

    public static void completed(int status, long millis) {
        LOG.info("status={} durationMs={}", status, millis);
    }

    public static void unexpected(Exception exception) {
        LOG.error("code=INTERNAL_ERROR type={}", exception.getClass().getName());
    }
}

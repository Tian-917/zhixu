package com.zhixu.file;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/** Keys are server generated. No public URLs or ACL options. Delete must be idempotent. */
public interface PrivateStorage {
    void write(UUID key, InputStream source, long size) throws IOException;
    void validate(UUID key, String type) throws IOException;
    InputStream open(UUID key) throws IOException;
    DocumentParser.Result parse(UUID key, String type, java.util.function.BooleanSupplier active,
                                java.time.Duration timeout) throws IOException, InterruptedException;
    void delete(UUID key) throws IOException;
}

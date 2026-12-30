package com.zhixu.file;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/** Keys are server generated. No public URLs or ACL options. Delete must be idempotent. */
public interface PrivateStorage {
    void write(UUID key, InputStream source, long size) throws IOException;
    void validate(UUID key, String type) throws IOException;
    InputStream open(UUID key) throws IOException;
    void delete(UUID key) throws IOException;
}

package com.zhixu.file;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.UUID;

import com.zhixu.common.SafeLog;
import jakarta.servlet.MultipartConfigElement;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import static com.zhixu.common.web.ApiError.*;

@Component
@Profile({"dev", "test"})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
final class LocalPrivateStorage implements PrivateStorage {
    private final Path root;
    private final Path incoming;

    LocalPrivateStorage(@Value("${zhixu.files.root:.local/private-files}") String directory) throws IOException {
        root = Path.of(directory).toAbsolutePath().normalize();
        privateDirectory(root);
        incoming = root.resolve("incoming");
        privateDirectory(incoming);
    }

    private static void privateDirectory(Path root) throws IOException {
        if (root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            var privateMode = PosixFilePermissions.fromString("rwx------");
            Files.createDirectories(root, PosixFilePermissions.asFileAttribute(privateMode));
            if (!Files.getPosixFilePermissions(root).equals(privateMode)) throw new IOException();
        } else {
            Files.createDirectories(root);
        }
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
    }

    @Bean
    MultipartConfigElement privateMultipart(MultipartProperties settings) {
        settings.setLocation(incoming.toString());
        return settings.createMultipartConfig();
    }

    // Tomcat normally unlinks parts on request completion. Sweep leftovers after process crashes.
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT5M")
    void sweepParts() {
        Instant cutoff = Instant.now().minusSeconds(3600);
        try (var parts = Files.newDirectoryStream(incoming, "upload_*.tmp")) {
            for (Path part : parts) {
                try {
                    if (Files.isRegularFile(part, LinkOption.NOFOLLOW_LINKS)
                            && Files.getLastModifiedTime(part, LinkOption.NOFOLLOW_LINKS).toInstant().isBefore(cutoff)) {
                        Files.deleteIfExists(part);
                    }
                } catch (NoSuchFileException completed) {
                    // Request completed during enumeration.
                } catch (IOException failure) {
                    SafeLog.unexpected(failure);
                }
            }
        } catch (IOException failure) {
            SafeLog.unexpected(failure);
        }
    }

    private Path path(UUID key) {
        return root.resolve(key.toString());
    }

    @Override
    public void write(UUID key, InputStream source, long size) throws IOException {
        try (var out = Files.newOutputStream(path(key), StandardOpenOption.CREATE_NEW)) {
            byte[] buffer = new byte[16384];
            long count = 0;
            for (int n; (n = source.read(buffer)) != -1;) {
                count += n;
                if (count > FileService.MAX_SIZE) throw FILE_TOO_LARGE.failure();
                out.write(buffer, 0, n);
            }
            if (count == 0 || count != size) throw INVALID_FILE.failure();
        }
    }

    @Override
    public void validate(UUID key, String type) throws IOException {
        var file = path(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        DocumentCheck.isolated(file, type);
    }

    @Override
    public DocumentParser.Result parse(UUID key, String type, java.util.function.BooleanSupplier active,
                                       java.time.Duration timeout) throws IOException, InterruptedException {
        var file = path(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        return ParseProcess.run(DocumentCheck.command("--parse-upload", type, file), active, timeout);
    }

    @Override
    public InputStream open(UUID key) throws IOException {
        return Files.newInputStream(path(key), LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public void delete(UUID key) throws IOException {
        Files.deleteIfExists(path(key));
    }
}

package com.zhixu.file;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import static com.zhixu.common.web.ApiError.*;

/** Run the preflight in a disposable JVM. Only an exit code crosses back into the service. */
public enum DocumentCheck {
    OK, TYPE, CORRUPT, ENCRYPTED, LIMIT;

    static ProcessBuilder command(String mode, String type, Path path) {
        String cp = System.getProperty("java.class.path");
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx80m", "-XX:MaxDirectMemorySize=16m", "-XX:MaxMetaspaceSize=64m",
                "-XX:ReservedCodeCacheSize=32m", "-Xss512k", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1");
        if (DocumentCheck.class.getResource("DocumentCheck.class").getProtocol().equals("jar")) {
            builder.command().addAll(java.util.List.of("-jar", cp));
        } else {
            builder.command().addAll(java.util.List.of("-cp", cp, "com.zhixu.ZhixuApplication"));
        }
        builder.command().addAll(java.util.List.of(mode, type, path.toString()));
        builder.environment().keySet().removeIf(k -> !k.matches("(?i)PATH|SYSTEMROOT|TMP|TEMP|LANG"));
        return builder.redirectError(ProcessBuilder.Redirect.DISCARD);
    }

    static void isolated(Path path, String type) throws IOException {
        Process process = command("--check-upload", type, path).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!process.waitFor(12, TimeUnit.SECONDS)) throw STRUCTURE_LIMIT.failure();
            int code = process.exitValue() - 40;
            if (code < 0 || code >= values().length) throw STORAGE_UNAVAILABLE.failure();
            switch (values()[code]) {
                case OK -> { }
                case TYPE -> throw FILE_TYPE.failure();
                case CORRUPT -> throw INVALID_FILE.failure();
                case ENCRYPTED -> throw ENCRYPTED_FILE.failure();
                case LIMIT -> throw STRUCTURE_LIMIT.failure();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    public static int exitCode(String type, Path path) {
        return 40 + inspect(type, path).ordinal();
    }

    static DocumentCheck inspect(String type, Path path) {
        try (var source = Files.newInputStream(path)) {
            var header = source.readNBytes(8);
            if (type.equals("PDF")) {
                if (!new String(header, StandardCharsets.US_ASCII).startsWith("%PDF-")) return TYPE;
                return pdf(path);
            }
            if (Arrays.equals(header, new byte[]{-48,-49,17,-32,-95,-79,26,-31})) {
                // Password-protected Office packages use an OLE container.
                var ole = new String(Files.readAllBytes(path), StandardCharsets.UTF_16LE);
                return ole.contains("EncryptedPackage") && ole.contains("EncryptionInfo") ? ENCRYPTED : TYPE;
            }
            if (header.length < 8 || header[0] != 'P' || header[1] != 'K'
                    || header[2] != 3 || header[3] != 4) return TYPE;
            if ((header[6] & 1) != 0) return ENCRYPTED;
            return DocxCheck.inspect(path);
        } catch (InvalidPasswordException password) {
            return ENCRYPTED;
        } catch (OutOfMemoryError | StackOverflowError tooComplex) {
            return LIMIT;
        } catch (Exception invalid) {
            return CORRUPT;
        }
    }

    private static DocumentCheck pdf(Path path) throws IOException {
        try (var input = new RandomAccessReadBufferedFile(path.toFile())) {
            var parser = new PDFParser(input);
            try (var doc = parser.parse(false)) {
                if (doc.isEncrypted()) return ENCRYPTED;
                int declared = doc.getNumberOfPages();
                if (declared > 30) return LIMIT;
                int pages = 0;
                long remaining = 20L << 20;
                byte[] buffer = new byte[8192];
                for (var page : doc.getPages()) {
                    if (++pages > 30) return LIMIT;
                    try (var stream = page.getContents()) {
                        for (int n; (n = stream.read(buffer)) != -1;) {
                            remaining -= n;
                            if (remaining < 0) return LIMIT;
                        }
                    }
                }
                return pages == declared && pages > 0 ? OK : CORRUPT;
            }
        }
    }
}

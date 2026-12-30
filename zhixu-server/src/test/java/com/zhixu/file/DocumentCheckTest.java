package com.zhixu.file;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.encryption.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.zhixu.file.DocumentCheck.*;
import static org.junit.jupiter.api.Assertions.*;

class DocumentCheckTest {
    @TempDir Path dir;
    private static final Path SAMPLES = Path.of("../experiments/exam-parser/samples");

    @Test
    void acceptsSyntheticDocumentsInIsolatedProcess() throws IOException {
        isolated(SAMPLES.resolve("standard.pdf"), "PDF");
        isolated(SAMPLES.resolve("standard.docx"), "DOCX");
        assertEquals(TYPE, inspect("PDF", SAMPLES.resolve("standard.docx")));
        assertEquals(TYPE, inspect("DOCX", SAMPLES.resolve("standard.pdf")));
    }

    private Path pdf(int pages, String password) throws IOException {
        var path = dir.resolve(UUID.randomUUID() + ".pdf");
        try (var doc = new PDDocument()) {
            for (int i = 0; i < pages; i++) doc.addPage(new PDPage());
            if (password != null) doc.protect(new StandardProtectionPolicy("owner", password, new AccessPermission()));
            doc.save(path.toFile());
        }
        return path;
    }

    @Test
    void checksPageBoundaryPasswordsAndCorruption() throws IOException {
        assertEquals(OK, inspect("PDF", pdf(30, null)));
        assertEquals(LIMIT, inspect("PDF", pdf(31, null)));
        assertEquals(ENCRYPTED, inspect("PDF", pdf(1, "private")));
        assertEquals(ENCRYPTED, inspect("PDF", pdf(1, "")));
        assertEquals(CORRUPT, inspect("PDF", Files.writeString(dir.resolve("bad"), "%PDF-1.7\n%%EOF")));
    }

    private Path archive(String name, byte[] contents) throws IOException {
        var path = dir.resolve("test.docx");
        try (var out = new ZipOutputStream(Files.newOutputStream(path))) {
            out.putNextEntry(new ZipEntry(name));
            out.write(contents);
        }
        return path;
    }

    @Test
    void rejectsTruncationInvalidPartsTraversalXmlEntitiesAndDecompressionOverflow() throws IOException {
        var path = archive("word/document.xml", "<document/>".getBytes());
        assertEquals(CORRUPT, inspect("DOCX", path));
        var data = Files.readAllBytes(path);
        assertEquals(CORRUPT, inspect("DOCX", Files.write(path, Arrays.copyOf(data, data.length - 12))));
        data[6] |= 1;
        assertEquals(ENCRYPTED, inspect("DOCX", Files.write(path, data)));
        assertEquals(CORRUPT, inspect("DOCX", archive("../evil", new byte[1])));
        var xml = "<!DOCTYPE x [<!ENTITY p 'text'>]><x>&p;</x>";
        assertEquals(CORRUPT, inspect("DOCX", archive("word/document.xml", xml.getBytes())));
        assertEquals(LIMIT, inspect("DOCX", archive("word/media/huge", new byte[(20 << 20) + 1])));
        assertTrue(Files.size(path) < FileService.MAX_SIZE);
    }

    @Test
    void sweepsOnlyAbandonedMultipartParts() throws IOException {
        var root = dir.resolve("private");
        var store = new LocalPrivateStorage(root.toString());
        var abandoned = Files.createFile(root.resolve("incoming/upload_abandoned.tmp"));
        var active = Files.createFile(root.resolve("incoming/upload_active.tmp"));
        var unrelated = Files.createFile(root.resolve("incoming/other.tmp"));
        for (var path : List.of(abandoned, unrelated)) {
            Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(1));
        }
        store.sweepParts();
        assertFalse(Files.exists(abandoned));
        assertTrue(Files.exists(active));
        assertTrue(Files.exists(unrelated));
    }

    @Test
    void localStoreCannotOverwriteOrAcceptAnUnboundedStream() throws IOException {
        var storage = new LocalPrivateStorage(dir.resolve("private").toString());
        var key = UUID.randomUUID();
        storage.write(key, new ByteArrayInputStream(new byte[]{1}), 1);
        assertThrows(FileAlreadyExistsException.class, () -> storage.write(key, InputStream.nullInputStream(), 0));
        try (var input = storage.open(key)) { assertEquals(1, input.read()); }
        storage.delete(key);
        storage.delete(key);
        assertThrows(IOException.class, () -> storage.open(key));
        assertThrows(com.zhixu.common.web.ApiError.Failure.class,
                () -> storage.write(key, new ByteArrayInputStream(new byte[(5 << 20) + 1]), 1));
    }
}

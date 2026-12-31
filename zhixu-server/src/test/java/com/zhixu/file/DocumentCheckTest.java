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

    @Test
    void preservesMixedPagesWithoutGuessingAndRejectsScanAndExcessPages() throws Exception {
        var mixed = DocumentParser.parse("PDF", SAMPLES.resolve("mixed-scan.pdf"));
        assertEquals(2, mixed.candidates().size());
        var row = mixed.candidates().get(0);
        assertEquals("REVIEW", row.get("status"));
        assertTrue(row.get("issues").toString().contains("第 2 页"));
        assertNull(((com.zhixu.parser.TextParser.Input) row.get("question")).referenceAnswer());
        assertEquals("SCAN_UNSUPPORTED", DocumentParser.parse("PDF", SAMPLES.resolve("scan.pdf")).failure());
        assertEquals("STRUCTURE_LIMIT", DocumentParser.parse("PDF", pdf(31, null)).failure());
        var standard = DocumentParser.parse("PDF", SAMPLES.resolve("standard.pdf"));
        assertEquals(2, standard.candidates().size());
        assertEquals("READY", standard.candidates().get(0).get("status"));
    }

    @Test
    void readsTablesInBodyOrderAndWarnsAboutMath() throws Exception {
        var file = dir.resolve("table.docx");
        try (var doc = new org.apache.poi.xwpf.usermodel.XWPFDocument(); var out = Files.newOutputStream(file)) {
            doc.createParagraph().createRun().setText("1. 哪个数是偶数？");
            var row = doc.createTable(1, 2).getRow(0);
            row.getCell(0).setText("A. 11");
            row.getCell(1).setText("B. 12");
            doc.createParagraph().createRun().setText("答案");
            doc.createParagraph().createRun().setText("1. B");
            doc.write(out);
        }
        var parsed = DocumentParser.parse("DOCX", file);
        assertEquals("1. 哪个数是偶数？\nA. 11\nB. 12\n答案\n1. B", parsed.text());
        var row = parsed.candidates().get(0);
        assertEquals("REVIEW", row.get("status"));
        assertEquals(3, ((Map<?, ?>) row.get("source")).get("lastParagraph"));
        assertTrue(row.get("issues").toString().contains("表格"));
        assertTrue(DocumentParser.parse("DOCX", SAMPLES.resolve("formula.docx"))
                .candidates().get(0).get("issues").toString().contains("公式"));
    }

    @Test
    void timeoutAndCancellationReapTheChild() throws Exception {
        var command = command("--parse-upload", "DOCX", SAMPLES.resolve("standard.docx"));
        assertEquals("TIMEOUT", ParseProcess.run(command, () -> true, java.time.Duration.ofMillis(1)).failure());
        assertEquals("CANCELLED", ParseProcess.run(command, () -> false, java.time.Duration.ofSeconds(20)).failure());
        assertTrue(ProcessHandle.current().children().noneMatch(ProcessHandle::isAlive));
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

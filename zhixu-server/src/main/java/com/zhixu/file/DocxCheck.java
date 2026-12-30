package com.zhixu.file;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.stream.*;

import static com.zhixu.file.DocumentCheck.*;

final class DocxCheck {
    private static final String WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String PACKAGE = "http://schemas.openxmlformats.org/package/2006/";
    private static final String MAIN = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml";
    private static final String OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument";

    private DocxCheck() {}

    static DocumentCheck inspect(Path path) throws IOException, XMLStreamException {
        // Compare local headers with the central directory and count actual inflated bytes.
        var seen = new HashSet<String>();
        long remaining = 20L << 20;
        byte[] buffer = new byte[8192];
        try (var zip = new ZipFile(path.toFile());
             var in = new ZipInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            if (zip.size() > 512) return LIMIT;
            for (ZipEntry entry; (entry = in.getNextEntry()) != null;) {
                String name = entry.getName();
                if (name.length() > 512 || name.startsWith("/") || name.contains("\\") || name.contains(":")
                        || Arrays.asList(name.split("/")).contains("..") || !seen.add(name)) return CORRUPT;
                var central = zip.getEntry(name);
                if (central == null || central.getMethod() != entry.getMethod()) return CORRUPT;
                if (central.getSize() > remaining) return LIMIT;
                if (name.toLowerCase(Locale.ROOT).endsWith("vbaproject.bin")) return TYPE;
                boolean xml = name.endsWith(".xml") || name.endsWith(".rels");
                var contents = new ByteArrayOutputStream();
                long size = 0;
                for (int n; (n = in.read(buffer)) != -1;) {
                    remaining -= n;
                    if (remaining < 0) return LIMIT;
                    size += n;
                    if (xml) contents.write(buffer, 0, n);
                }
                if (size != central.getSize() || entry.getCrc() != central.getCrc()
                        || entry.getCompressedSize() != central.getCompressedSize()) return CORRUPT;
                if (xml) {
                    var result = checkXml(name, contents.toByteArray());
                    if (result != OK) return result;
                }
            }
            if (seen.size() != zip.size()) return CORRUPT;
        } catch (ZipException malformed) {
            if (String.valueOf(malformed.getMessage()).contains("encrypted")) return ENCRYPTED;
            return CORRUPT;
        }
        return seen.containsAll(List.of("[Content_Types].xml", "_rels/.rels", "word/document.xml")) ? OK : CORRUPT;
    }

    private static DocumentCheck checkXml(String part, byte[] bytes) throws XMLStreamException {
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var xml = factory.createXMLStreamReader(new ByteArrayInputStream(bytes));
        try {
            int depth = 0;
            boolean root = false;
            boolean match = false;
            while (xml.hasNext()) {
                int event = xml.next();
                if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE) return CORRUPT;
                if (event == XMLStreamConstants.END_ELEMENT) depth--;
                if (event != XMLStreamConstants.START_ELEMENT) continue;
                if (++depth > 128 || xml.getAttributeCount() > 256) return LIMIT;
                String tag = xml.getLocalName();
                String ns = xml.getNamespaceURI();
                switch (part) {
                    case "[Content_Types].xml" -> {
                        if (!(PACKAGE + "content-types").equals(ns)) continue;
                        root |= depth == 1 && tag.equals("Types");
                        if (depth == 2 && tag.equals("Override")
                                && "/word/document.xml".equals(xml.getAttributeValue(null, "PartName"))) {
                            if (!MAIN.equals(xml.getAttributeValue(null, "ContentType"))) return TYPE;
                            match = true;
                        }
                    }
                    case "_rels/.rels" -> {
                        if (!(PACKAGE + "relationships").equals(ns)) continue;
                        root |= depth == 1 && tag.equals("Relationships");
                        if (depth == 2 && tag.equals("Relationship") && OFFICE.equals(xml.getAttributeValue(null, "Type"))) {
                            String target = xml.getAttributeValue(null, "Target");
                            if (!"word/document.xml".equals(target) && !"/word/document.xml".equals(target)
                                    || "External".equals(xml.getAttributeValue(null, "TargetMode"))) return CORRUPT;
                            match = true;
                        }
                    }
                    case "word/document.xml" -> {
                        if (!WORD.equals(ns)) continue;
                        root |= depth == 1 && tag.equals("document");
                        match |= depth == 2 && tag.equals("body");
                    }
                    default -> { root = true; match = true; }
                }
            }
            return root && match ? OK : CORRUPT;
        } finally {
            xml.close();
        }
    }
}

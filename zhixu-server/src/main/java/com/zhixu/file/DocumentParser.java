package com.zhixu.file;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

import com.zhixu.parser.TextParser;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.*;
import tools.jackson.databind.json.JsonMapper;

/** Only executed in the disposable JVM. The private stdout pipe carries one bounded JSON result. */
public final class DocumentParser {
    static final int MAX_OUTPUT = 2 << 20;
    private static final Pattern COMPLEX = Pattern.compile("<(?:\\w+:)?(?:oMath(?:Para)?|drawing|object|pict|sym|fldChar)\\b");
    private final StringBuilder text = new StringBuilder();
    private final List<Integer> positions = new ArrayList<>();
    private final Set<String> warnings = new LinkedHashSet<>();
    private int paragraph;

    public record Result(String text, List<Map<String, Object>> candidates, String failure) {
        static Result failed(String code) { return new Result(null, List.of(), code); }
    }

    private DocumentParser() {}

    public static void run(String type, Path file) {
        var out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        ProcessHandle.current().parent().ifPresent(parent ->
                parent.onExit().thenRun(() -> Runtime.getRuntime().halt(2)));
        try {
            var json = JsonMapper.shared();
            var data = json.writeValueAsBytes(parse(type, file));
            if (data.length > MAX_OUTPUT) data = json.writeValueAsBytes(Result.failed("STRUCTURE_LIMIT"));
            out.write(data);
            out.flush();
        } catch (Exception failure) {
            System.exit(2);
        }
    }

    static Result parse(String type, Path file) {
        try {
            var check = DocumentCheck.inspect(type, file);
            if (check != DocumentCheck.OK) return Result.failed(switch (check) {
                case LIMIT -> "STRUCTURE_LIMIT";
                case ENCRYPTED -> "ENCRYPTED_FILE";
                default -> "INVALID_FILE";
            });
            var parser = new DocumentParser();
            if ("PDF".equals(type)) parser.pdf(file);
            else parser.docx(file);
            return parser.result(type);
        } catch (Limit | StackOverflowError | OutOfMemoryError limit) {
            return Result.failed("STRUCTURE_LIMIT");
        } catch (Exception invalid) {
            return Result.failed("INVALID_FILE");
        }
    }

    private static final class Limit extends RuntimeException {}

    private void add(String value, int position) {
        if (value.indexOf('\uFFFD') >= 0 || value.indexOf('\0') >= 0) warnings.add("含无法识别的字符，请核对公式与符号");
        for (String line : value.split("\\R")) {
            if (line.isBlank()) continue;
            if (!positions.isEmpty()) text.append('\n');
            text.append(line.replace('\0', '\uFFFD'));
            if (text.length() > 200000) throw new Limit();
            positions.add(position);
        }
    }

    private void pdf(Path file) throws IOException {
        try (var doc = Loader.loadPDF(file.toFile())) {
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            int number = 0;
            for (var page : doc.getPages()) {
                stripper.setStartPage(++number);
                stripper.setEndPage(number);
                String value = stripper.getText(doc);
                if (value.isBlank()) warnings.add("第 " + number + " 页无可提取文字，可能是扫描页或空白页");
                else if (page.getResources() != null && page.getResources().getXObjectNames().iterator().hasNext())
                    warnings.add("第 " + number + " 页含图形或图片，请核对缺失内容");
                add(value, number);
            }
        }
    }

    private void docx(Path file) throws IOException {
        try (var input = Files.newInputStream(file); var doc = new XWPFDocument(input)) {
            if (!doc.getAllPictures().isEmpty()) warnings.add("含图片，请核对缺失内容");
            body(doc.getBodyElements());
        }
    }

    private void body(List<IBodyElement> elements) {
        for (var item : elements) {
            if (item instanceof XWPFParagraph p) {
                if (COMPLEX.matcher(p.getCTP().xmlText()).find()) warnings.add("含公式、图片或域，请对照原件补全");
                add(p.getText(), ++paragraph);
            } else if (item instanceof XWPFTable table) {
                warnings.add("表格已按行逐格展开，请核对阅读顺序");
                for (var row : table.getRows())
                    for (var cell : row.getTableCells()) body(cell.getBodyElements());
            } else warnings.add("含不支持的文档元素，请对照原件补全");
        }
    }

    private Map<String, Object> location(String type, TextParser.Location source) {
        if (source == null) return null;
        var result = new LinkedHashMap<String, Object>();
        result.put("kind", type);
        result.put("section", source.section());
        result.put("originalNumber", source.originalNumber());
        result.put("firstLine", source.firstLine());
        result.put("lastLine", source.lastLine());
        String unit = type.equals("PDF") ? "Page" : "Paragraph";
        result.put("first" + unit, positions.get(source.firstLine() - 1));
        result.put("last" + unit, positions.get(source.lastLine() - 1));
        return result;
    }

    private Result result(String type) {
        if (positions.isEmpty()) return Result.failed("SCAN_UNSUPPORTED");
        var rows = new ArrayList<Map<String, Object>>();
        for (var row : TextParser.parse(text.toString())) {
            var item = new LinkedHashMap<String, Object>();
            item.put("key", row.key());
            var q = row.question();
            if (!warnings.isEmpty() && q != null)
                q = new TextParser.Input(q.type(), q.stem(), q.maxScore(), q.options(), null, null, q.explanation());
            item.put("question", q);
            item.put("source", location(type, row.source()));
            item.put("answerSource", location(type, row.answerSource()));
            item.put("status", warnings.isEmpty() ? row.status() : "REVIEW");
            var issues = new ArrayList<>(warnings);
            issues.addAll(row.issues());
            item.put("issues", issues);
            rows.add(item);
        }
        return new Result(text.toString(), rows, null);
    }
}

package com.zhixu.experiment;

import static com.zhixu.experiment.ExamParser.*;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.w3c.dom.Node;

final class ExamSources {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_PDF_PAGES = 30;
    private static final String WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String MATH = "http://schemas.openxmlformats.org/officeDocument/2006/math";

    private ExamSources() {}

    static Source text(Path path) throws IOException {
        checkSize(path);
        List<Line> lines = new ArrayList<>();
        appendLines(lines, Files.readString(path).replaceFirst("^\\uFEFF", ""), "line:");
        return new Source(lines, List.of());
    }

    static Source pdf(Path path) throws IOException {
        checkSize(path);
        List<Line> lines = new ArrayList<>();
        List<Issue> issues = new ArrayList<>();
        try (var document = Loader.loadPDF(path.toFile())) {
            if (document.isEncrypted()) {
                throw new IOException("Encrypted PDF requires a new unencrypted copy");
            }
            if (document.getNumberOfPages() > MAX_PDF_PAGES) {
                throw new IOException("PDF exceeds the 30-page experiment limit");
            }
            for (int index = 1; index <= document.getNumberOfPages(); index++) {
                PDPage page = document.getPage(index - 1);
                String at = "page:" + index;
                var layout = new PageText();
                layout.setStartPage(index);
                layout.setEndPage(index);
                String text = layout.getText(document).stripTrailing();
                var graphics = new PageGraphics(page);
                graphics.processPage(page);
                if (text.isBlank() || (graphics.image && layout.hiddenText)) {
                    if (graphics.image) {
                        issues.add(new Issue("PDF_SCAN_PAGE", at,
                                "此页疑似扫描图，没有可安全使用的文字层。请换用文字版或手录。"));
                    } else {
                        issues.add(new Issue("PDF_NO_TEXT", at, "此页无可提取文本，请查看原页是否为空白或图形。"));
                    }
                } else if (layout.uncertain || layout.hiddenText || page.getRotation() != 0) {
                    issues.add(new Issue("PDF_READING_ORDER", at,
                            "检测到疑似双栏、旋转或异常文字层，请按原页人工确定阅读顺序。"));
                } else {
                    appendLines(lines, text, at + ":line:");
                    if (graphics.image || graphics.vector || !page.getAnnotations().isEmpty()) {
                        issues.add(new Issue("PDF_VISUAL_CONTENT", at,
                                "此页含图片、矢量图形或批注，请对照原页补录公式、图形和文字。"));
                    }
                }
            }
        }
        return new Source(lines, issues);
    }

    static Source docx(Path path) throws IOException {
        checkSize(path);
        List<Line> lines = new ArrayList<>();
        List<Issue> issues = new ArrayList<>();
        try (var input = Files.newInputStream(path); var document = new XWPFDocument(input)) {
            int paragraph = 0;
            int block = 0;
            for (var element : document.getBodyElements()) {
                block++;
                if (!(element instanceof XWPFParagraph p)) {
                    issues.add(new Issue("DOCX_COMPLEX_BLOCK", "body:" + block,
                            "表格或内容控件需要按原文人工确定题序与单元格归属。"));
                    continue;
                }
                String at = "paragraph:" + ++paragraph;
                if (needsReview(p.getCTP().getDomNode())) {
                    issues.add(new Issue("DOCX_COMPLEX_PARAGRAPH", at,
                            "此段含图片、公式、自动编号或其他复杂内容，请对照原段补录。"));
                }
                appendLines(lines, p.getText(), at + ":line:");
            }
            if (!document.getHeaderList().isEmpty() || !document.getFooterList().isEmpty()) {
                issues.add(new Issue("DOCX_HEADER_FOOTER", "document", "请核对页眉页脚是否含题目或答案。"));
            }
        }
        return new Source(lines, issues);
    }

    private static boolean needsReview(Node node) {
        if (MATH.equals(node.getNamespaceURI())) {
            return true;
        }
        if (WORD.equals(node.getNamespaceURI()) && switch (node.getLocalName()) {
            case "drawing", "pict", "object", "numPr", "footnoteReference", "endnoteReference",
                    "sdt", "ins", "del", "moveFrom", "moveTo", "fldSimple", "fldChar", "instrText" -> true;
            default -> false;
        }) {
            return true;
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (needsReview(child)) {
                return true;
            }
        }
        return false;
    }

    private static void checkSize(Path path) throws IOException {
        if (Files.size(path) > MAX_BYTES) {
            throw new IOException("File exceeds the 5 MiB experiment limit");
        }
    }

    private static void appendLines(List<Line> lines, String text, String prefix) {
        String[] parts = text.split("\\R", -1);
        for (int index = 0; index < parts.length; index++) {
            lines.add(new Line(parts[index], prefix + (index + 1)));
        }
    }

    private static final class PageText extends PDFTextStripper {
        private boolean uncertain;
        private boolean hiddenText;
        private TextPosition previous;

        PageText() throws IOException {
            setSortByPosition(true);
            setLineSeparator("\n");
        }

        @Override
        protected void processTextPosition(TextPosition position) {
            if (getGraphicsState().getTextState().getRenderingMode() == RenderingMode.NEITHER) {
                hiddenText = true;
            }
            uncertain |= position.getDir() != 0 || position.getUnicode().contains("\uFFFD");
            super.processTextPosition(position);
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            for (TextPosition position : positions) {
                if (previous != null) {
                    float gap = position.getXDirAdj() - previous.getXDirAdj() - previous.getWidthDirAdj();
                    float space = previous.getWidthOfSpace();
                    uncertain |= gap > Math.max(48, Float.isFinite(space) ? 6 * space : 0);
                }
                previous = position;
            }
            super.writeString(text, positions);
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            previous = null;
            super.writeLineSeparator();
        }
    }

    private static final class PageGraphics extends PDFGraphicsStreamEngine {
        private Point2D current;
        private Point2D pathStart;
        private boolean image;
        private boolean vector;

        PageGraphics(PDPage page) {
            super(page);
        }

        @Override
        public void drawImage(PDImage ignored) {
            image = true;
        }

        @Override
        public void appendRectangle(Point2D first, Point2D second, Point2D third, Point2D fourth) {
            moveTo((float) first.getX(), (float) first.getY());
        }

        @Override
        public void moveTo(float x, float y) {
            current = new Point2D.Float(x, y);
            pathStart = current;
        }

        @Override
        public void lineTo(float x, float y) {
            current = new Point2D.Float(x, y);
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            lineTo(x3, y3);
        }

        @Override
        public Point2D getCurrentPoint() {
            return current;
        }

        @Override
        public void closePath() {
            current = pathStart;
        }

        @Override
        public void endPath() {
            current = null;
            pathStart = null;
        }

        @Override
        public void clip(int windingRule) {}

        @Override
        public void strokePath() {
            vector = true;
            endPath();
        }

        @Override
        public void fillPath(int windingRule) {
            strokePath();
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
            strokePath();
        }

        @Override
        public void shadingFill(org.apache.pdfbox.cos.COSName name) {
            vector = true;
        }
    }
}

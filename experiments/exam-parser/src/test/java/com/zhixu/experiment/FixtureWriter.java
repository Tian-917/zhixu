package com.zhixu.experiment;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

/** Writes only the binary fixtures. The expected JSON is specified independently. */
public final class FixtureWriter {
    private static final PDType1Font FONT = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    private FixtureWriter() {}

    public static void main(String[] args) throws Exception {
        Path samples = Path.of("samples");
        List<String> standard = Files.readAllLines(samples.resolve("standard.txt"));
        writePdf(samples, "standard.pdf", document -> addTextPage(document, standard));
        writePdf(samples, "cross-page.pdf", document -> {
            addTextPage(document, standard.subList(0, 4));
            addTextPage(document, List.of(standard.get(4), standard.get(5), "Answers", "1. B"));
        });
        writePdf(samples, "two-columns.pdf", FixtureWriter::addColumns);
        writePdf(samples, "scan.pdf", FixtureWriter::addScan);
        writePdf(samples, "mixed-scan.pdf", document -> {
            addTextPage(document, standard);
            addScan(document);
        });
        writePdf(samples, "blank-page.pdf", document -> {
            addTextPage(document, standard);
            document.addPage(new PDPage());
        });
        writePdf(samples, "graphics.pdf", FixtureWriter::addGraphics);
        writeDocx(samples, "standard.docx", standard, false);
        writeDocx(samples, "formula.docx",
                List.of("1. Use the formula below to compare the two values.", "A. Equal", "B. Different",
                        "Answers", "1. B"), true);
    }

    @FunctionalInterface
    private interface PdfPages {
        void add(PDDocument document) throws IOException;
    }

    private static void writePdf(Path samples, String name, PdfPages pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            pages.add(document);
            document.save(samples.resolve(name).toFile());
        }
    }

    private static void addTextPage(PDDocument document, List<String> lines) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);
        try (var canvas = new PDPageContentStream(document, page)) {
            text(canvas, 54, 735, lines);
        }
    }

    private static void addColumns(PDDocument document) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);
        try (var canvas = new PDPageContentStream(document, page)) {
            text(canvas, 54, 735, List.of("1. Calculate 2 + 1.", "A. 2", "B. 3"));
            text(canvas, 330, 735, List.of("2. Calculate 4 - 2.", "A. 2", "B. 3"));
            text(canvas, 54, 650, List.of("Answers", "1. B", "2. A"));
        }
    }

    private static void addScan(PDDocument document) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);
        try (var canvas = new PDPageContentStream(document, page)) {
            BufferedImage image = raster(List.of("1. Which number equals 6 - 1?", "A. 5", "B. 4", "Answers", "1. A"));
            canvas.drawImage(LosslessFactory.createFromImage(document, image), 54, 585, 350, 150);
        }
    }

    private static void addGraphics(PDDocument document) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);
        try (var canvas = new PDPageContentStream(document, page)) {
            text(canvas, 54, 735, List.of("1. Which shape is drawn below?"));
            canvas.moveTo(66, 696);
            canvas.lineTo(98, 696);
            canvas.lineTo(82, 720);
            canvas.closePath();
            canvas.stroke();
            text(canvas, 54, 674, List.of("A. Triangle", "B. Square", "Answers", "1. A"));
        }
    }

    private static void text(PDPageContentStream canvas, int x, int y, List<String> lines) throws IOException {
        canvas.beginText();
        canvas.setFont(FONT, 12);
        canvas.setLeading(17);
        canvas.newLineAtOffset(x, y);
        for (String line : lines) {
            canvas.showText(line);
            canvas.newLine();
        }
        canvas.endText();
    }

    private static void writeDocx(Path samples, String name, List<String> lines, boolean formula) throws Exception {
        try (var document = new XWPFDocument(); var output = Files.newOutputStream(samples.resolve(name))) {
            for (int index = 0; index < lines.size(); index++) {
                var paragraph = document.createParagraph();
                paragraph.createRun().setText(lines.get(index));
                if (index == 0 && formula) {
                    paragraph.getCTP().addNewOMath().addNewR().addNewT().setStringValue("2 + 1 vs 4");
                    var image = new ByteArrayOutputStream();
                    ImageIO.write(raster(List.of("2 + 1     4")), "png", image);
                    paragraph.createRun().addPicture(new ByteArrayInputStream(image.toByteArray()),
                            PictureType.PNG, "comparison.png", Units.toEMU(180), Units.toEMU(77));
                }
            }
            document.write(output);
        }
    }

    private static BufferedImage raster(List<String> lines) {
        BufferedImage image = new BufferedImage(700, 300, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.setColor(Color.BLACK);
            graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 24));
            for (int i = 0; i < lines.size(); i++) {
                graphics.drawString(lines.get(i), 20, 40 + i * 38);
            }
        } finally {
            graphics.dispose();
        }
        return image;
    }
}

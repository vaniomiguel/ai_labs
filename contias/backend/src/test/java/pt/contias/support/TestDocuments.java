package pt.contias.support;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

public final class TestDocuments {
    private TestDocuments() {}

    public static BufferedImage scan() {
        var image = new BufferedImage(1000, 400, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 1000, 400);
        graphics.setColor(Color.BLACK);
        graphics.setFont(new Font("SansSerif", Font.PLAIN, 60));
        graphics.drawString("Fatura 12345", 60, 120);
        graphics.drawString("Invoice 67890", 60, 250);
        graphics.dispose();
        return image;
    }

    public static byte[] pdf(boolean includeScans) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var pdf = new PDDocument()) {
            addPage(pdf, "Primeira", false);
            if (includeScans) {
                pdf.addPage(new PDPage());
                addPage(pdf, "", true);
                addPage(pdf, "Cabecalho da fatura", true);
            }
            addPage(pdf, "Ultima", false);
            pdf.save(output);
        }
        return output.toByteArray();
    }

    public static byte[] scannedPdf() throws IOException {
        var output = new ByteArrayOutputStream();
        try (var pdf = new PDDocument()) {
            addPage(pdf, "", true);
            pdf.save(output);
        }
        return output.toByteArray();
    }

    private static void addPage(PDDocument pdf, String text, boolean scanned) throws IOException {
        var page = new PDPage();
        pdf.addPage(page);
        try (var stream = new PDPageContentStream(pdf, page)) {
            stream.beginText();
            stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 16);
            stream.newLineAtOffset(40, 750);
            stream.showText(text);
            stream.endText();
            if (scanned) stream.drawImage(LosslessFactory.createFromImage(pdf, scan()), 40, 400, 530, 212);
        }
    }
}

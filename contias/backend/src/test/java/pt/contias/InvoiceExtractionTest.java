package pt.contias;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

class InvoiceExtractionTest {
    static BufferedImage scan() {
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

    static byte[] pdf(boolean includeScans) throws IOException {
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

    @Test
    void preservesPageOrderAndRecognizesScansEvenWithHeaders() throws Exception {
        var reader = new PdfExtraction(image -> "Scan");
        assertEquals("Primeira\n\nScan\n\nScan\n\nUltima", reader.read(pdf(true)));
    }

    @Test
    void rejectsIncompleteResults() throws Exception {
        var file = new Document("test.pdf", "application/pdf", pdf(true));
        assertThrows(ExtractionFailed.class, () -> new InvoiceExtraction(image -> "").extract(file));
        ImageOcr failed = image -> { throw new IOException("unavailable"); };
        assertThrows(ExtractionFailed.class, () -> new InvoiceExtraction(failed).extract(file));
    }

    @Test
    void deadlineInterruptsOcrAndDiscardsIncompleteText() throws Exception {
        var stopped = new CountDownLatch(1);
        ImageOcr slow = image -> {
            try {
                Thread.sleep(Duration.ofSeconds(10));
                return "Late";
            } finally {
                stopped.countDown();
            }
        };
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(scan(), "png", bytes);
        var file = new Document("test.png", "image/png", bytes.toByteArray());
        var service = new InvoiceExtraction(slow);
        var failure = assertThrows(ExtractionFailed.class, () -> service.extract(file, Duration.ofSeconds(1)));
        assertInstanceOf(TimeoutException.class, failure.getCause());
        assertTrue(stopped.await(2, TimeUnit.SECONDS));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "TEST_LOCAL_OCR", matches = "true")
    void localComposeReadsBothLanguages() throws Exception {
        var engine = new InvoiceExtraction(new Tesseract("docker", ""));
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(scan(), "png", bytes);
        String result = engine.extract(new Document("test.png", "image/png", bytes.toByteArray()));
        assertTrue(result.contains("Fatura 12345") && result.contains("Invoice 67890"), result);
        String pages = engine.extract(new Document("test.pdf", "application/pdf", pdf(true)));
        assertTrue(pages.startsWith("Primeira") && pages.endsWith("Ultima"), pages);
        assertEquals(2, pages.split("12345").length - 1, pages);
    }
}

package pt.contias;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

class InvoiceExtractionTest {
    @RegisterExtension
    final FlowCapture logs = new FlowCapture();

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
    void logsOneOcrSummaryPerMixedDocument() throws Exception {
        var file = new Document("private.pdf", "application/pdf", pdf(true));
        var extraction = new InvoiceExtraction(image -> "private text");
        extraction.extract(file, FlowCapture.development().invoice(2));
        assertEquals(List.of("EXTRACTION_STARTED", "OCR_STARTED", "OCR_FINISHED", "EXTRACTION_FINISHED"), logs.events(2));
        assertTrue(logs.messages().get(2).contains("pages=2 durationMs="));
        assertFalse(logs.messages().toString().contains("private"));
    }

    @Test
    void concurrentDocumentsKeepSeparateTraces() throws Exception {
        var bothStarted = new CountDownLatch(2);
        var service = new InvoiceExtraction(image -> {
            bothStarted.countDown();
            if (!bothStarted.await(5, TimeUnit.SECONDS)) throw new IOException("Missing second document");
            return "recognized";
        });
        var flow = FlowCapture.development();
        var mixed = new Document("test.pdf", "application/pdf", pdf(true));
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(scan(), "png", bytes);
        var single = new Document("test.png", "image/png", bytes.toByteArray());
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> service.extract(mixed, flow.invoice(7)));
            var second = pool.submit(() -> service.extract(single, flow.invoice(8)));
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertTrue(logs.messages().stream().anyMatch(line -> line.startsWith("invoice=7 OCR_FINISHED pages=2 ")));
        assertTrue(logs.messages().stream().anyMatch(line -> line.startsWith("invoice=8 OCR_FINISHED pages=1 ")));
    }

    @Test
    void rejectsIncompleteResults() throws Exception {
        var file = new Document("test.pdf", "application/pdf", pdf(true));
        var trace = FlowCapture.development().invoice(4);
        assertThrows(ExtractionFailed.class, () -> new InvoiceExtraction(image -> "").extract(file, trace));
        ImageOcr failed = image -> { throw new IOException("unavailable"); };
        assertThrows(ExtractionFailed.class, () -> new InvoiceExtraction(failed).extract(file, trace));
        assertEquals(2, logs.events(4).stream().filter("OCR_FAILED"::equals).count());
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
        var trace = FlowCapture.development().invoice(3);
        var failure = assertThrows(ExtractionFailed.class, () -> service.extract(file, Duration.ofSeconds(1), trace));
        assertInstanceOf(TimeoutException.class, failure.getCause());
        assertTrue(stopped.await(2, TimeUnit.SECONDS));
        assertEquals(List.of("EXTRACTION_STARTED", "OCR_STARTED", "OCR_FAILED", "EXTRACTION_FAILED"), logs.events(3));
        assertTrue(logs.messages().get(2).contains("reason=TIMEOUT pages=1"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "TEST_LOCAL_OCR", matches = "true")
    void localComposeReadsBothLanguages() throws Exception {
        var engine = new InvoiceExtraction(new Tesseract("docker", ""));
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(scan(), "png", bytes);
        var flow = FlowCapture.development();
        String result = engine.extract(new Document("test.png", "image/png", bytes.toByteArray()), flow.invoice(5));
        assertTrue(result.contains("Fatura 12345") && result.contains("Invoice 67890"), result);
        String pages = engine.extract(new Document("test.pdf", "application/pdf", pdf(true)), flow.invoice(6));
        assertTrue(pages.startsWith("Primeira") && pages.endsWith("Ultima"), pages);
        assertEquals(2, pages.split("12345").length - 1, pages);
        assertTrue(logs.messages().stream().anyMatch(line -> line.startsWith("invoice=5 OCR_FINISHED pages=1 ")));
        assertTrue(logs.messages().stream().anyMatch(line -> line.startsWith("invoice=6 OCR_FINISHED pages=2 ")));
    }
}

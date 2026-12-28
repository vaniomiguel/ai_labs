package pt.contias.service.extraction;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Service;
import pt.contias.domain.Document;
import pt.contias.exception.ExtractionFailed;
import pt.contias.logging.InvoiceFlowLog;

@Service
public class InvoiceExtraction {
    private static final int MAX_IMAGE_EDGE = 4096;
    private static final Duration DOCUMENT_TIMEOUT = Duration.ofSeconds(90);
    private static final int MAX_CONCURRENT_DOCUMENTS = 2;
    private final Semaphore slots = new Semaphore(MAX_CONCURRENT_DOCUMENTS);
    private final ImageOcr ocr;

    public InvoiceExtraction(ImageOcr ocr) {
        this.ocr = ocr;
    }

    public String extract(Document file, InvoiceFlowLog.Trace trace) {
        String text = extractForUpload(file, trace);
        if (text.isBlank()) throw new ExtractionFailed("No text");
        return text;
    }

    public String extractForUpload(Document file, InvoiceFlowLog.Trace trace) {
        return extract(file, DOCUMENT_TIMEOUT, trace);
    }

    String extract(Document file, Duration timeout, InvoiceFlowLog.Trace trace) {
        if (trace == InvoiceFlowLog.Trace.OFF) return run(file, timeout, ocr);
        var document = new DocumentOcrLog(trace, ocr);
        trace.event("EXTRACTION_STARTED");
        try {
            String text = run(file, timeout, document);
            document.finish(null);
            trace.event("EXTRACTION_FINISHED");
            return text;
        } catch (RuntimeException failure) {
            document.finish(failure);
            trace.event("EXTRACTION_FAILED reason=" + InvoiceFlowLog.Trace.reason(failure));
            throw failure;
        }
    }

    private String run(Document file, Duration timeout, ImageOcr engine) {
        var task = new FutureTask<>(() -> process(file, engine));
        Thread.startVirtualThread(task);
        try {
            return task.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ExtractionFailed(ex);
        } catch (TimeoutException | ExecutionException ex) {
            throw new ExtractionFailed(ex);
        } finally {
            task.cancel(true);
        }
    }

    private String process(Document file, ImageOcr engine) throws IOException, InterruptedException {
        if (!slots.tryAcquire()) throw new ExtractionFailed("OCR busy");
        try {
            String text = file.mediaType().equals("application/pdf")
                    ? new PdfExtraction(engine).read(file.content())
                    : engine.recognize(readImage(file.content()));
            return text == null || text.isBlank() ? "" : text;
        } finally {
            slots.release();
        }
    }

    private BufferedImage readImage(byte[] bytes) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var reader = ImageIO.getImageReaders(input).next();
            try {
                reader.setInput(input);
                int edge = Math.max(reader.getWidth(0), reader.getHeight(0));
                int step = Math.ceilDiv(edge, MAX_IMAGE_EDGE);
                var options = reader.getDefaultReadParam();
                options.setSourceSubsampling(step, step, 0, 0);
                return reader.read(0, options);
            } finally {
                reader.dispose();
            }
        }
    }
}

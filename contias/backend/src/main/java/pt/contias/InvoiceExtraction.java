package pt.contias;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Service;

class ExtractionFailed extends RuntimeException {
    ExtractionFailed(String message) { super(message); }
    ExtractionFailed(Throwable cause) { super(cause); }
}

@Service
class InvoiceExtraction {
    private static final int MAX_IMAGE_EDGE = 4096;
    private static final Duration DOCUMENT_TIMEOUT = Duration.ofSeconds(90);
    private static final int MAX_CONCURRENT_DOCUMENTS = 2;
    private final Semaphore slots = new Semaphore(MAX_CONCURRENT_DOCUMENTS);
    private final ImageOcr ocr;

    InvoiceExtraction(ImageOcr ocr) {
        this.ocr = ocr;
    }

    String extract(Document file) {
        return extract(file, DOCUMENT_TIMEOUT);
    }

    String extract(Document file, Duration timeout) {
        var task = new FutureTask<>(() -> process(file));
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

    private String process(Document file) throws IOException, InterruptedException {
        if (!slots.tryAcquire()) throw new ExtractionFailed("OCR busy");
        try {
            String text = file.mediaType().equals("application/pdf")
                    ? new PdfExtraction(ocr).read(file.content())
                    : ocr.recognize(readImage(file.content()));
            if (text.isBlank()) throw new ExtractionFailed("No text");
            return text;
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

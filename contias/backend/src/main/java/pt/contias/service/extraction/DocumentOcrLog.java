package pt.contias.service.extraction;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import pt.contias.logging.InvoiceFlowLog;

// One document can use OCR on several nonconsecutive pages. The caller owns the deadline.
final class DocumentOcrLog implements ImageOcr {
    private final InvoiceFlowLog.Trace trace;
    private final ImageOcr engine;
    private int pages;
    private long elapsed;
    private long started;
    private boolean running;
    private boolean closed;

    DocumentOcrLog(InvoiceFlowLog.Trace trace, ImageOcr engine) {
        this.trace = trace;
        this.engine = engine;
    }

    @Override
    public String recognize(BufferedImage image) throws IOException, InterruptedException {
        synchronized (this) {
            if (closed) throw new InterruptedException();
            if (++pages == 1) trace.event("OCR_STARTED");
            running = true;
            started = System.nanoTime();
        }
        try {
            return engine.recognize(image);
        } finally {
            synchronized (this) {
                elapsed += System.nanoTime() - started;
                running = false;
            }
        }
    }

    synchronized void finish(Throwable failure) {
        closed = true;
        if (pages == 0) {
            trace.event(failure == null ? "OCR_SKIPPED reason=EMBEDDED_TEXT" : "OCR_SKIPPED reason=EXTRACTION_FAILED");
            return;
        }
        long nanos = elapsed + (running ? System.nanoTime() - started : 0);
        String result = failure == null ? "OCR_FINISHED" : "OCR_FAILED reason=" + InvoiceFlowLog.Trace.reason(failure);
        trace.event(result + " pages=" + pages + " durationMs=" + TimeUnit.NANOSECONDS.toMillis(nanos));
    }
}

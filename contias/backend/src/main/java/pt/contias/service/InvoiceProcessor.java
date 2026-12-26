package pt.contias.service;

import java.util.Map;
import java.util.concurrent.*;
import org.springframework.stereotype.Service;
import pt.contias.entity.Invoice;
import pt.contias.exception.ExtractionFailed;
import pt.contias.logging.InvoiceFlowLog;
import pt.contias.repository.InvoiceJob;
import pt.contias.service.autofill.InvoiceAutofill;
import pt.contias.service.extraction.InvoiceExtraction;

@Service
public class InvoiceProcessor {
    private static final int AI_TIMEOUT_MINUTES = 5;
    private final InvoiceExtraction extraction;
    private final InvoiceAutofill autofill;
    private final InvoiceFlowLog flow;

    public InvoiceProcessor(InvoiceExtraction extraction, InvoiceAutofill autofill, InvoiceFlowLog flow) {
        this.flow = flow;
        this.extraction = extraction;
        this.autofill = autofill;
    }

    public void process(InvoiceJob job) {
        var trace = flow.invoice(job.id());
        trace.event(job.retry() ? "RETRY status=PROCESSING" : "PROCESSING status=PROCESSING");
        try {
            prepareReview(job, trace);
        } catch (RuntimeException failure) {
            trace.event("PROCESSING_FAILED reason=ERROR");
            if (Thread.currentThread().isInterrupted()) throw failure;
            job.markFailed();
            trace.event("TO_REVIEW status=TO_REVIEW");
        }
    }

    private void prepareReview(InvoiceJob job, InvoiceFlowLog.Trace trace) {
        String text = job.text();
        Invoice.ProcessingError error = null;
        Map<String, String> fields = Map.of();
        try {
            if (text == null || text.isBlank()) {
                var file = job.file();
                text = extraction.extract(file, trace).replace("\0", "");
            }
            fields = trace.ai(text, this::suggest);
        } catch (ExtractionFailed failure) {
            boolean noText = text == null || text.isBlank();
            error = noText ? Invoice.ProcessingError.OCR : Invoice.ProcessingError.AI;
            if (noText) trace.event("AI_SKIPPED reason=EXTRACTION_FAILED");
        }
        if (Thread.currentThread().isInterrupted()) {
            trace.event("PROCESSING_INTERRUPTED status=PROCESSING");
            return;
        }
        int updated = job.saveReview(text, fields, error);
        trace.event(updated == 1 ? "TO_REVIEW status=TO_REVIEW" : "REVIEW_SKIPPED reason=STATUS_CHANGED");
    }

    private Map<String, String> suggest(String text) {
        var task = new FutureTask<>(() -> autofill.suggest(text));
        Thread.startVirtualThread(task);
        try {
            return task.get(AI_TIMEOUT_MINUTES, TimeUnit.MINUTES);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ExtractionFailed(ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new ExtractionFailed(ex);
        } finally {
            task.cancel(true);
        }
    }
}

package pt.contias.service;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pt.contias.domain.AutofillResult;
import pt.contias.entity.Invoice;
import pt.contias.exception.ExtractionFailed;
import pt.contias.logging.InvoiceFlowLog;
import pt.contias.repository.InvoiceJob;
import pt.contias.service.autofill.InvoiceAutofill;
import pt.contias.service.autofill.TimedAutofill;
import pt.contias.service.extraction.InvoiceExtraction;

@Service
public class InvoiceProcessor {
    private final InvoiceExtraction extraction;
    private final InvoiceAutofill autofill;
    private final InvoiceFlowLog flow;
    private final Duration aiTimeout;

    public InvoiceProcessor(InvoiceExtraction extraction, InvoiceAutofill autofill, InvoiceFlowLog flow,
                            @Value("${contias.ai.invoice-timeout}") Duration aiTimeout) {
        if (!aiTimeout.isPositive()) {
            throw new IllegalArgumentException("contias.ai.invoice-timeout must be positive");
        }
        this.flow = flow;
        this.extraction = extraction;
        this.autofill = autofill;
        this.aiTimeout = aiTimeout;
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
        String filename;
        if (text == null || text.isBlank()) {
            var file = job.file();
            filename = file.filename();
            try {
                String extracted = extraction.extractForUpload(file, trace);
                text = extracted == null ? "" : extracted.replace("\0", "");
            } catch (ExtractionFailed failure) {
                trace.event("AI_SKIPPED reason=EXTRACTION_FAILED");
                saveReview(job, trace, "", AutofillResult.EMPTY, Invoice.ProcessingError.OCR);
                return;
            }
        } else {
            filename = job.filename();
        }
        if (Thread.currentThread().isInterrupted()) {
            trace.event("PROCESSING_INTERRUPTED status=PROCESSING");
            return;
        }
        review(job, trace, text, filename);
    }

    private void review(InvoiceJob job, InvoiceFlowLog.Trace trace, String text, String filename) {
        Invoice.ProcessingError error = null;
        AutofillResult result = AutofillResult.EMPTY;
        try {
            result = trace.ai(() -> TimedAutofill.run(aiTimeout, () -> autofill.review(text, filename, trace)));
        } catch (ExtractionFailed failure) {
            error = Invoice.ProcessingError.AI;
        }
        saveReview(job, trace, text, result, error);
    }

    private void saveReview(InvoiceJob job, InvoiceFlowLog.Trace trace, String text,
                            AutofillResult result, Invoice.ProcessingError error) {
        if (Thread.currentThread().isInterrupted()) {
            trace.event("PROCESSING_INTERRUPTED status=PROCESSING");
            return;
        }
        int updated = job.saveReview(text, result, error);
        trace.event(updated == 1 ? "TO_REVIEW status=TO_REVIEW" : "REVIEW_SKIPPED reason=STATUS_CHANGED");
    }
}

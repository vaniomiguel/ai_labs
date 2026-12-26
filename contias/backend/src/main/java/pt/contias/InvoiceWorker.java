package pt.contias;

import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "invoice.worker.enabled", matchIfMissing = true)
class InvoiceWorker {
    private static final int AI_TIMEOUT_MINUTES = 5;
    private final DataSource source;
    private final InvoiceExtraction extraction;
    private final InvoiceAutofill autofill;
    private final InvoiceFlowLog flow;

    InvoiceWorker(DataSource source, InvoiceExtraction extraction, InvoiceAutofill autofill, InvoiceFlowLog flow) {
        this.flow = flow;
        this.source = source;
        this.extraction = extraction;
        this.autofill = autofill;
    }

    @Scheduled(fixedDelay = 1000)
    void processNext() throws SQLException {
        // A session lock spans independent commits and disappears on disconnect.
        try (var connection = source.getConnection()) {
            var db = JdbcClient.create(new SingleConnectionDataSource(connection, true));
            if (!db.sql("select pg_try_advisory_lock('invoice'::regclass::bigint)").query(Boolean.class).single()) {
                return;
            }
            try {
                claim(db).ifPresent(job -> process(db, job));
            } finally {
                releaseLock(db);
            }
        }
    }

    private void releaseLock(JdbcClient db) {
        // An interrupted JDBC write can close the socket before the unlock completes.
        boolean interrupted = Thread.interrupted();
        try {
            db.sql("select pg_advisory_unlock('invoice'::regclass::bigint)").query(Boolean.class).single();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private record Claim(long id, boolean retry, String text) {}

    private Optional<Claim> claim(JdbcClient db) {
        return db.sql("""
                update invoice i set status = 'PROCESSING'
                from (select id, status from invoice where status in ('PROCESSING', 'WAITING')
                      order by (status = 'PROCESSING') desc, created_at, id limit 1) candidate
                where i.id = candidate.id
                returning i.id, candidate.status = 'PROCESSING' as retry, i.extract_text
                """).query((row, index) -> new Claim(row.getLong("id"), row.getBoolean("retry"),
                        row.getString("extract_text"))).optional();
    }

    private void process(JdbcClient db, Claim job) {
        var trace = flow.invoice(job.id());
        trace.event(job.retry() ? "RETRY status=PROCESSING" : "PROCESSING status=PROCESSING");
        try {
            prepareReview(db, job, trace);
        } catch (RuntimeException failure) {
            trace.event("PROCESSING_FAILED reason=ERROR");
            if (Thread.currentThread().isInterrupted()) throw failure;
            db.sql("""
                    update invoice set status = 'TO_REVIEW', processing_error = 'PROCESSING'
                    where id = ? and status = 'PROCESSING'
                    """).param(job.id()).update();
            trace.event("TO_REVIEW status=TO_REVIEW");
        }
    }

    private void prepareReview(JdbcClient db, Claim job, InvoiceFlowLog.Trace trace) {
        String text = job.text();
        Invoice.ProcessingError error = null;
        Map<String, String> fields = Map.of();
        try {
            if (text == null || text.isBlank()) {
                var file = new InvoiceQueries(db).file(job.id());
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
        int updated = saveReview(db, job.id(), text, fields, error);
        trace.event(updated == 1 ? "TO_REVIEW status=TO_REVIEW" : "REVIEW_SKIPPED reason=STATUS_CHANGED");
    }

    private int saveReview(JdbcClient db, long id, String text, Map<String, String> fields,
                           Invoice.ProcessingError error) {
        return db.sql("""
                update invoice set status = 'TO_REVIEW', processing_error = ?, extract_text = ?,
                    issuer = coalesce(nullif(issuer, ''), ?), tax_id = coalesce(nullif(tax_id, ''), ?),
                    number = coalesce(nullif(number, ''), ?), issue_date = coalesce(issue_date, cast(? as date)),
                    total = coalesce(total, cast(? as numeric)), description = coalesce(nullif(description, ''), ?)
                where id = ? and status = 'PROCESSING'
                """).params(error == null ? null : error.name(), text,
                        fields.get("issuer"), fields.get("taxId"), fields.get("number"),
                        fields.get("issueDate"), fields.get("total"), fields.get("description"), id).update();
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

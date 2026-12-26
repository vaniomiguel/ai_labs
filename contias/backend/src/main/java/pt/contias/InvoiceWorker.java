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

    InvoiceWorker(DataSource source, InvoiceExtraction extraction, InvoiceAutofill autofill) {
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
                claim(db).ifPresent(id -> process(db, id));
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

    private Optional<Long> claim(JdbcClient db) {
        return db.sql("""
                update invoice set status = 'PROCESSING'
                where id = (select id from invoice where status in ('PROCESSING', 'WAITING')
                            order by (status = 'PROCESSING') desc, created_at, id limit 1)
                returning id
                """).query(Long.class).optional();
    }

    private void process(JdbcClient db, long id) {
        var file = new InvoiceQueries(db).file(id);
        String text = null;
        Map<String, String> fields = Map.of();
        try {
            text = extraction.extract(file).replace("\0", "");
            if (!text.isBlank()) fields = suggest(text);
        } catch (ExtractionFailed failure) {
            // Keep any OCR text for manual review. Shutdown leaves the job for recovery.
        }
        if (Thread.currentThread().isInterrupted()) return;
        db.sql("""
                update invoice set status = 'TO_REVIEW', extract_text = ?, issuer = ?, tax_id = ?,
                    number = ?, issue_date = cast(? as date), total = cast(? as numeric), description = ?
                where id = ? and status = 'PROCESSING'
                """).params(text, fields.get("issuer"), fields.get("taxId"), fields.get("number"),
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

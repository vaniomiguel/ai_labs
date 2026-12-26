package pt.contias.repository;

import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.contias.domain.Document;
import pt.contias.entity.Invoice;

/** A claimed invoice bound to the queue's locked connection for the duration of the callback. */
public final class InvoiceJob {
    private final JdbcClient db;
    private final long id;
    private final boolean retry;
    private final String text;

    InvoiceJob(JdbcClient db, long id, boolean retry, String text) {
        this.db = db;
        this.id = id;
        this.retry = retry;
        this.text = text;
    }

    public long id() { return id; }
    public boolean retry() { return retry; }
    public String text() { return text; }

    public Document file() {
        return new InvoiceQueries(db).file(id);
    }

    public void markFailed() {
        db.sql("""
                update invoice set status = 'TO_REVIEW', processing_error = 'PROCESSING'
                where id = ? and status = 'PROCESSING'
                """).param(id).update();
    }

    public int saveReview(String text, Map<String, String> fields,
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
}

package pt.contias.repository;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.contias.domain.AutofillResult;
import pt.contias.domain.Document;
import pt.contias.entity.Invoice;

/** A claimed invoice bound to the queue's locked connection for the duration of the callback. */
public final class InvoiceJob {
    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final long id;
    private final boolean retry;
    private final String text;

    InvoiceJob(JdbcClient db, TransactionTemplate transaction, long id, boolean retry, String text) {
        this.db = db;
        this.transaction = transaction;
        this.id = id;
        this.retry = retry;
        this.text = text;
    }

    public long id() { return id; }
    public boolean retry() { return retry; }
    public String text() { return text; }

    public String filename() {
        return db.sql("select filename from attachment where invoice_id = ?")
                .param(id).query(String.class).optional().orElse("");
    }

    public Document file() {
        return new InvoiceQueries(db).file(id);
    }

    public void markFailed() {
        db.sql("""
                update invoice set status = 'TO_REVIEW', processing_error = 'PROCESSING'
                where id = ? and status = 'PROCESSING'
                """).param(id).update();
    }

    public int saveReview(String text, AutofillResult result, Invoice.ProcessingError error) {
        return transaction.execute(status -> {
            int updated = updateReview(text, result.fields(), error);
            if (updated == 1) saveCategories(result);
            return updated;
        });
    }

    private void saveCategories(AutofillResult result) {
        db.sql("delete from invoice_category_suggestion where invoice_id = ?").param(id).update();
        var pending = new LinkedHashMap<>(result.alternatives());
        var selected = db.sql("select code from invoice_category where invoice_id = ?")
                .param(id).query(String.class).list();
        if (selected.isEmpty()) {
            for (String code : result.matches().keySet()) {
                db.sql("insert into invoice_category (invoice_id, code) values (?, ?)").params(id, code).update();
            }
        } else {
            pending.putAll(result.matches());
            selected.forEach(pending::remove);
        }
        pending.forEach((code, evidence) -> db.sql("""
                insert into invoice_category_suggestion (invoice_id, code, evidence) values (?, ?, ?)
                """).params(id, code, evidence).update());
    }

    private int updateReview(String text, Map<String, String> fields,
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

package pt.contias;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class InvoiceQueries {
    private static final int PAGE_SIZE = 25;
    private final JdbcClient db;

    InvoiceQueries(JdbcClient db) {
        this.db = db;
    }

    record Category(String code, String label, String parent) {}
    record Summary(long id, LocalDate issueDate, String total, String issuer, String number,
                   List<String> categories, String filename, Invoice.Status status, Instant lastSavedAt,
                   Invoice.ProcessingError processingError) {
        public boolean isAttached() { return filename != null; }
    }
    record Page(List<Summary> items, boolean more) {}
    record FileInfo(String filename, String mediaType, int sizeBytes) {}
    record Details(long id, LocalDate issueDate, String total, String issuer, String taxId,
                   String number, String description, Set<String> categories, String extractText, FileInfo file,
                   Invoice.Status status, Instant lastSavedAt,
                   Invoice.ProcessingError processingError) {}

    List<Category> categories() {
        return db.sql("select code, label, parent from category order by code").query(Category.class).list();
    }

    Page list(int page, boolean pending) {
        var items = db.sql("""
                select i.id, issue_date, total, issuer, number, a.filename, i.status, i.last_saved_at, i.processing_error,
                       array(select code from invoice_category where invoice_id = i.id order by code) as codes
                from invoice i left join attachment a on a.invoice_id = i.id
                where not ? or i.status in ('WAITING', 'PROCESSING')
                   or (i.status = 'TO_REVIEW' and i.processing_error is not null)
                order by created_at desc, i.id desc limit ? offset ?
                """).params(pending, PAGE_SIZE + 1, (long) page * PAGE_SIZE)
                .query(this::summary).list();
        return new Page(items.stream().limit(PAGE_SIZE).toList(), items.size() > PAGE_SIZE);
    }

    private Summary summary(ResultSet rs, int row) throws SQLException {
        var saved = rs.getTimestamp("last_saved_at");
        var categories = List.of((String[]) rs.getArray("codes").getArray());
        String error = rs.getString("processing_error");
        return new Summary(rs.getLong("id"), rs.getObject("issue_date", LocalDate.class),
                rs.getString("total"), rs.getString("issuer"), rs.getString("number"),
                categories, rs.getString("filename"), Invoice.Status.valueOf(rs.getString("status")),
                saved == null ? null : saved.toInstant(),
                error == null ? null : Invoice.ProcessingError.valueOf(error));
    }

    Details details(Invoice invoice) {
        var file = db.sql("select filename, media_type, size_bytes from attachment where invoice_id = ?")
                .param(invoice.id).query(FileInfo.class).optional().orElse(null);
        String total = invoice.total == null ? null : invoice.total.toPlainString();
        return new Details(invoice.id, invoice.issueDate, total, invoice.issuer,
                invoice.taxId, invoice.number, invoice.description, Set.copyOf(invoice.categories),
                invoice.extractText, file, invoice.status, invoice.lastSavedAt, invoice.processingError);
    }

    Document file(long id) {
        return db.sql("select filename, media_type, content from attachment where invoice_id = ?")
                .param(id).query(Document.class).optional().orElseThrow(MissingInvoice::new);
    }

    void replaceFile(long id, Document file) {
        db.sql("delete from attachment where invoice_id = ?").param(id).update();
        if (file != null) {
            db.sql("insert into attachment(invoice_id, filename, media_type, content) values (?, ?, ?, ?)")
                    .params(id, file.filename(), file.mediaType(), file.content()).update();
        }
    }
}

package pt.contias.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.contias.domain.Document;
import pt.contias.dto.Details;
import pt.contias.dto.FileInfo;
import pt.contias.dto.Page;
import pt.contias.dto.Summary;
import pt.contias.entity.Invoice;
import pt.contias.exception.MissingInvoice;

@Repository
public class InvoiceQueries {
    private static final int PAGE_SIZE = 25;
    private final JdbcClient db;

    InvoiceQueries(JdbcClient db) {
        this.db = db;
    }

    public Page list(int page, boolean pending) {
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

    public Details details(Invoice invoice) {
        var file = db.sql("select filename, media_type, size_bytes from attachment where invoice_id = ?")
                .param(invoice.id()).query(FileInfo.class).optional().orElse(null);
        String total = invoice.total() == null ? null : invoice.total().toPlainString();
        return new Details(invoice.id(), invoice.issueDate(), total, invoice.issuer(),
                invoice.taxId(), invoice.number(), invoice.description(), invoice.categories(),
                invoice.extractText(), file, invoice.status(), invoice.lastSavedAt(), invoice.processingError(),
                invoice.suggestions());
    }

    public Document file(long id) {
        return db.sql("select filename, media_type, content from attachment where invoice_id = ?")
                .param(id).query(Document.class).optional().orElseThrow(MissingInvoice::new);
    }

    public void replaceFile(long id, Document file) {
        db.sql("delete from attachment where invoice_id = ?").param(id).update();
        if (file != null) {
            db.sql("insert into attachment(invoice_id, filename, media_type, content) values (?, ?, ?, ?)")
                    .params(id, file.filename(), file.mediaType(), file.content()).update();
        }
    }
}

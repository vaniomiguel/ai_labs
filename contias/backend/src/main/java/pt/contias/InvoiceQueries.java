package pt.contias;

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
                   List<String> categories, boolean attached) {}
    record Page(List<Summary> items, boolean more) {}
    record FileInfo(String filename, String mediaType, int sizeBytes) {}
    record Details(long id, LocalDate issueDate, String total, String issuer, String taxId,
                   String number, String description, Set<String> categories, String extractText, FileInfo file) {}

    List<Category> categories() {
        return db.sql("select code, label, parent from category order by code").query(Category.class).list();
    }

    Page list(int page) {
        var items = db.sql("""
                select i.id, issue_date, total, issuer, number, a.invoice_id is not null as attached,
                       array(select code from invoice_category where invoice_id = i.id order by code) as codes
                from invoice i left join attachment a on a.invoice_id = i.id
                order by created_at desc, i.id desc limit ? offset ?
                """).params(PAGE_SIZE + 1, (long) page * PAGE_SIZE)
                .query((rs, row) -> new Summary(rs.getLong("id"), rs.getObject("issue_date", LocalDate.class),
                        rs.getString("total"), rs.getString("issuer"), rs.getString("number"),
                        List.of((String[]) rs.getArray("codes").getArray()), rs.getBoolean("attached")))
                .list();
        return new Page(items.stream().limit(PAGE_SIZE).toList(), items.size() > PAGE_SIZE);
    }

    Details details(Invoice invoice) {
        var file = db.sql("select filename, media_type, size_bytes from attachment where invoice_id = ?")
                .param(invoice.id).query(FileInfo.class).optional().orElse(null);
        return new Details(invoice.id, invoice.issueDate, invoice.total.toPlainString(), invoice.issuer,
                invoice.taxId, invoice.number, invoice.description, Set.copyOf(invoice.categories),
                invoice.extractText, file);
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

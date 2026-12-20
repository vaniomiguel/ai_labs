package pt.conta.ai;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pt.conta.document.SourceDocument;
import pt.conta.invoice.Invoice;

/** Active automatic work that can overlap an invoice correction. */
@Service
public class InvoiceAiActivity {
  private static final String ACTIVE_WORK = """
      select j.state from job j
      where j.state in ('QUEUED','RUNNING','WAITING') and (
        j.kind = 'REVIEW_INVOICE' and exists (
          select 1 from invoice i where i.id = j.target_id and i.version = j.target_version
            and not i.deleted and (i.id = ? or (? and i.document_id = ?))
        ) or j.kind in ('AI_EXTRACT_DOCUMENT','REVIEW_DOCUMENT') and exists (
          select 1 from source_document d where d.id = ? and d.id = j.target_id
            and d.version = j.target_version and d.kind = 'INVOICE' and not d.deleted
        )
      )
      order by case j.state when 'RUNNING' then 1 when 'QUEUED' then 2 else 3 end
      limit 1
      """;

  private final JdbcTemplate jdbc;

  public InvoiceAiActivity(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public String forInvoice(Invoice invoice) {
    return activeState(invoice.id, invoice.documentId, false);
  }

  public String forDocument(SourceDocument document) {
    return "INVOICE".equals(document.kind) ? activeState(null, document.id, true) : null;
  }

  private String activeState(UUID invoiceId, UUID documentId, boolean includeDocumentInvoices) {
    return jdbc.queryForList(ACTIVE_WORK, String.class, invoiceId, includeDocumentInvoices, documentId, documentId)
        .stream().findFirst().orElse(null);
  }
}

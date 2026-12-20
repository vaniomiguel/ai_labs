package pt.conta.document;

import static pt.conta.document.SourceDocument.INVOICE_ARCHIVE;

import java.io.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.conta.ai.InvoiceAiActivity;
import pt.conta.audit.AuditService;
import pt.conta.bank.BankAccount;
import pt.conta.jobs.JobQueue;
import pt.conta.shared.*;

/** Archives uploads and atomically schedules their durable processing. */
@Service
public class DocumentService {
  private final Store store;
  private final DocumentStorage storage;
  private final AccountingProperties properties;
  private final JobQueue jobs;
  private final AuditService audit;
  private final DocumentRepository repository;
  private final SourceDeletion deletion;
  private final InvoiceAiActivity invoiceAi;

  public DocumentService(
      Store store,
      DocumentStorage storage,
      AccountingProperties properties,
      JobQueue jobs,
      AuditService audit,
      DocumentRepository repository, SourceDeletion deletion, InvoiceAiActivity invoiceAi) {
    this.store = store;
    this.storage = storage;
    this.properties = properties;
    this.jobs = jobs;
    this.audit = audit;
    this.repository = repository;
    this.deletion = deletion;
    this.invoiceAi = invoiceAi;
  }

  public SourceDocument active(UUID id) {
    return store.find(SourceDocument.class, id).filter(doc -> !doc.deleted).orElseThrow(DomainException::missing);
  }

  public SourceDocument reprocessable(UUID id) {
    var doc = active(id);
    if (INVOICE_ARCHIVE.equals(doc.kind))
      throw DomainException.invalid("O arquivo ZIP não tem um rascunho de extração.");
    if (!deletion.canExtract(doc))
      throw DomainException.invalid("Esta extração já não tem itens ativos para reprocessar.");
    return doc;
  }

  public List<ExtractionAttempt> attempts(UUID documentId) {
    active(documentId);
    return repository.attempts(documentId);
  }

  /** Archives a document, reuses exact duplicates and never trusts a filename as a storage path. */
  @Transactional
  public Map<String, Object> upload(
      InputStream input, String filename, String kind, UUID account, UUID batch, String sourcePath)
      throws IOException {
    String lower = filename.toLowerCase(Locale.ROOT);
    boolean archive = kind.equals("ARCHIVE") || kind.equals(INVOICE_ARCHIVE);
    validateUpload(lower, kind, archive, account);
    if (account != null) store.get(BankAccount.class, account);
    var file = storage.put(input, properties.maxDocumentBytes());
    store.lockFinancialWrites();
    var duplicate = repository.findFirstBySha256AndKindAndAccountId(file.sha256(), kind, account);
    if (duplicate.isPresent()) {
      storage.discard(file.key());
      return view(duplicate.get());
    }
    var doc = new SourceDocument();
    doc.filename = filename.replaceAll("[\\r\\n]", "");
    doc.kind = kind;
    doc.sha256 = file.sha256();
    doc.storageKey = file.key();
    doc.size = file.size();
    doc.accountId = account;
    doc.batchId = batch;
    doc.sourcePath = sourcePath;
    doc.mediaType =
        lower.endsWith(".pdf")
            ? "application/pdf"
            : lower.endsWith(".zip")
                ? "application/zip"
                : lower.endsWith(".xlsx")
                    ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    : "application/vnd.ms-excel";
    store.add(doc);
    store.flush();
    if (!kind.equals("SUPPORT"))
      jobs.enqueue(archive ? "IMPORT_ZIP" : "EXTRACT", doc.id, doc.version, "{}");
    else doc.status = "DONE";
    audit.record("UPLOAD", "document", doc.id, null, view(doc));
    return view(doc);
  }

  private static void validateUpload(String filename, String kind, boolean archive, UUID account) {
    if (!Set.of("INVOICE", "STATEMENT", "HISTORY", "ARCHIVE", INVOICE_ARCHIVE, "SUPPORT").contains(kind))
      throw DomainException.invalid("Tipo de documento desconhecido");
    if (!filename.matches(".*\\.(pdf|xlsx|xls|zip)$"))
      throw DomainException.invalid("Usa PDF, XLSX, XLS ou ZIP");
    if (kind.equals("INVOICE") && !filename.endsWith(".pdf"))
      throw DomainException.invalid("As faturas importadas devem estar em PDF");
    if (kind.equals("HISTORY") && !filename.matches(".*\\.(xlsx|xls)$"))
      throw DomainException.invalid("O histórico deve ser um ficheiro Excel");
    if (archive != filename.endsWith(".zip"))
      throw DomainException.invalid("Um arquivo deve ser ZIP");
    if (Set.of("STATEMENT", "ARCHIVE").contains(kind) && account == null)
      throw DomainException.invalid("Seleciona a conta bancária");
    if (kind.equals(INVOICE_ARCHIVE) && account != null)
      throw DomainException.invalid("Um ZIP de faturas não aceita uma conta bancária");
  }

  /** Returns public metadata and editable extracted content without exposing storage paths. */
  public Map<String, Object> view(SourceDocument d) {
    return Inputs.map(
        "id",
        d.id,
        "version",
        d.version,
        "filename",
        d.filename,
        "kind",
        d.kind,
        "mediaType",
        d.mediaType,
        "sha256",
        d.sha256,
        "size",
        d.size,
        "pages",
        d.pages,
        "status",
        d.status,
        "automaticAiState",
        invoiceAi.forDocument(d),
        "accountId",
        d.accountId,
        "batchId",
        d.batchId,
        "sourcePath",
        d.sourcePath,
        "createdAt",
        d.createdAt,
        "updatedAt",
        d.updatedAt,
        "text",
        d.text,
        "layout",
        Json.value(d.layout),
        "fieldProvenance",
        Json.value(d.fieldProvenance),
        "draft",
        Json.value(d.draft));
  }

  /** Lists upload metadata while keeping large extraction payloads out of the database result. */
  @Transactional(readOnly = true)
  public List<Map<String, Object>> list() {
    var orphanIds = deletion.orphanIds();
    return repository.metadata().stream()
        .map(
            d ->
                Inputs.map(
                    "id",
                    d.getId(),
                    "version",
                    d.getVersion(),
                    "filename",
                    d.getFilename(),
                    "kind",
                    d.getKind(),
                    "mediaType",
                    d.getMediaType(),
                    "sha256",
                    d.getSha256(),
                    "size",
                    d.getSize(),
                    "pages",
                    d.getPages(),
                    "status",
                    d.getStatus(),
                    "accountId",
                    d.getAccountId(),
                    "batchId",
                    d.getBatchId(),
                    "sourcePath",
                    d.getSourcePath(),
                    "createdAt",
                    d.getCreatedAt(),
                    "updatedAt",
                    d.getUpdatedAt(),
                    "cleanupAvailable", orphanIds.contains(d.getId())))
        .toList();
  }
}

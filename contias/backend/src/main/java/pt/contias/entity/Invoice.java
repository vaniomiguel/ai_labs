package pt.contias.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import pt.contias.domain.InvoiceFields;
import pt.contias.exception.InvalidInvoice;
import pt.contias.exception.PendingInvoice;

@Entity
public class Invoice {
    public enum Status { WAITING, PROCESSING, TO_REVIEW, ACCEPTED }
    public enum ProcessingError { OCR, AI, PROCESSING }


    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    private Status status = Status.WAITING;
    @Enumerated(EnumType.STRING)
    private ProcessingError processingError;
    private Instant lastSavedAt;
    private LocalDate issueDate;
    @Column(precision = 19, scale = 2)
    private BigDecimal total;
    private String issuer;
    private String taxId;
    private String number;
    private String description;
    private String extractText;

    @ElementCollection
    @CollectionTable(name = "invoice_category", joinColumns = @JoinColumn(name = "invoice_id"))
    @Column(name = "code")
    private Set<String> categories = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "invoice_category_suggestion", joinColumns = @JoinColumn(name = "invoice_id"))
    @MapKeyColumn(name = "code")
    @Column(name = "evidence")
    private Map<String, String> suggestions = new HashMap<>();

    public Map<String, String> suggestions() { return Map.copyOf(suggestions); }
    public Long id() { return id; }
    public Status status() { return status; }
    public ProcessingError processingError() { return processingError; }
    public Instant lastSavedAt() { return lastSavedAt; }
    public LocalDate issueDate() { return issueDate; }
    public BigDecimal total() { return total; }
    public String issuer() { return issuer; }
    public String taxId() { return taxId; }
    public String number() { return number; }
    public String description() { return description; }
    public String extractText() { return extractText; }
    public Set<String> categories() { return Set.copyOf(categories); }

    public void requestRetry() {
        if (status != Status.TO_REVIEW || processingError == null) {
            throw new InvalidInvoice("status");
        }
        status = Status.WAITING;
    }

    public Invoice accessible() {
        if (status == Status.WAITING || status == Status.PROCESSING) throw new PendingInvoice();
        return this;
    }

    public void accept() {
        if (status != Status.TO_REVIEW) throw new InvalidInvoice("status");
        lastSavedAt = Instant.now();
        status = Status.ACCEPTED;
        processingError = null;
        suggestions.clear();
    }

    public static Invoice manual() {
        var invoice = new Invoice();
        invoice.status = Status.TO_REVIEW;
        return invoice;
    }

    public void update(InvoiceFields fields, boolean fileChanged) {
        accessible();
        if (fileChanged || !Objects.equals(extractText, fields.extractText())) {
            suggestions.clear();
        }
        if (fileChanged) processingError = null;
        lastSavedAt = Instant.now();
        issueDate = fields.issueDate();
        total = fields.total();
        issuer = fields.issuer().strip();
        taxId = fields.taxId();
        number = fields.number();
        description = fields.description();
        extractText = fields.extractText();
        categories.clear();
        categories.addAll(fields.categories());
    }
}

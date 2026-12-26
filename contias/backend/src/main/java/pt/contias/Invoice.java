package pt.contias;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

@Entity
class Invoice {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    enum Status { WAITING, PROCESSING, TO_REVIEW, SAVED }
    @Enumerated(EnumType.STRING)
    Status status = Status.WAITING;
    enum ProcessingError { OCR, AI, PROCESSING }
    @Enumerated(EnumType.STRING)
    ProcessingError processingError;
    Instant lastSavedAt;
    LocalDate issueDate;
    @Column(precision = 19, scale = 2)
    BigDecimal total;
    String issuer;
    String taxId;
    String number;
    String description;
    String extractText;

    @ElementCollection
    @CollectionTable(name = "invoice_category", joinColumns = @JoinColumn(name = "invoice_id"))
    @Column(name = "code")
    Set<String> categories = new HashSet<>();

    Invoice accessible() {
        if (status == Status.WAITING || status == Status.PROCESSING) throw new PendingInvoice();
        return this;
    }

    void update(InvoiceInput input) {
        status = Status.SAVED;
        processingError = null;
        lastSavedAt = Instant.now();
        issueDate = input.issueDate();
        total = new BigDecimal(input.total());
        issuer = input.issuer().strip();
        taxId = input.taxId();
        number = input.number();
        description = input.description().strip();
        extractText = input.extractText();
        categories.clear();
        categories.addAll(input.categories());
    }
}

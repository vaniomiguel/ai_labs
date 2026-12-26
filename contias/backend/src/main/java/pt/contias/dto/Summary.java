package pt.contias.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import pt.contias.entity.Invoice;

public record Summary(long id, LocalDate issueDate, String total, String issuer, String number,
                      List<String> categories, String filename, Invoice.Status status, Instant lastSavedAt,
                      Invoice.ProcessingError processingError) {
    public boolean isAttached() { return filename != null; }
}

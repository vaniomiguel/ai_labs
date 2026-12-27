package pt.contias.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import pt.contias.entity.Invoice;

public record Details(long id, LocalDate issueDate, String total, String issuer, String taxId,
                      String number, String description, Set<String> categories, String extractText, FileInfo file,
                      Invoice.Status status, Instant lastSavedAt,
                      Invoice.ProcessingError processingError, Map<String, String> suggestions) {}

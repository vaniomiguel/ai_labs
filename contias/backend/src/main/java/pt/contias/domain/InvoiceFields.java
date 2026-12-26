package pt.contias.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

public record InvoiceFields(
        LocalDate issueDate,
        BigDecimal total,
        String issuer,
        String taxId,
        String number,
        String description,
        Set<String> categories,
        String extractText
) {}

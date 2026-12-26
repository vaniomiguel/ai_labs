package pt.contias.service.autofill;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;

final class InvoiceFieldValues {
    private static final List<DateTimeFormatter> DATES = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("d-M-uuuu").withResolverStyle(ResolverStyle.STRICT));

    static String normalize(String field, String value) {
        if (value.indexOf('\0') >= 0) return "";
        return switch (field) {
            case "issueDate" -> date(value);
            case "total" -> total(value);
            case "taxId" -> value.matches("[\\p{L}\\p{N}]+") ? value : "";
            default -> value;
        };
    }

    private static String date(String value) {
        for (var format : DATES) {
            try {
                var date = LocalDate.parse(value, format);
                return date.getYear() > 0 && date.getYear() <= 9999 ? date.toString() : "";
            } catch (DateTimeParseException ignored) {
                // Try the next invoice date format.
            }
        }
        return "";
    }

    private static String total(String value) {
        String amount = value.replaceAll("(?i)^(?:EUR|€)|(?:EUR|€)$", "").strip();
        if (amount.matches("\\d{1,3}(?:[. \\u00a0]\\d{3})+,\\d{1,2}")) {
            amount = amount.replaceAll("[. \\u00a0]", "");
        } else if (amount.matches("\\d{1,3}(?:,\\d{3})+\\.\\d{1,2}")) {
            amount = amount.replace(",", "");
        }
        amount = amount.replace(',', '.');
        if (!amount.matches("[0-9]{1,17}(\\.[0-9]{1,2})?")) return "";
        return new BigDecimal(amount).signum() > 0 ? amount : "";
    }
}

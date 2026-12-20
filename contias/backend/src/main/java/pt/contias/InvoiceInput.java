package pt.contias;

import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.Set;

record InvoiceInput(
        @NotNull LocalDate issueDate,
        @NotNull @Pattern(regexp = "[0-9]{1,17}(\\.[0-9]{1,2})?") @DecimalMin("0.01") String total,
        @NotBlank String issuer,
        @Pattern(regexp = "[\\p{L}\\p{N}]*") String taxId,
        String number,
        @NotBlank String description,
        @NotEmpty Set<@NotBlank String> categories,
        String extractText,
        FileAction fileAction
) {
    enum FileAction { KEEP, REPLACE, REMOVE }
}

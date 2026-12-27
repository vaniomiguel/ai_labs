package pt.contias.dto;

import jakarta.validation.constraints.*;
import jakarta.validation.groups.Default;
import java.time.LocalDate;
import java.util.Set;

public record InvoiceInput(
        @NotNull(groups = Complete.class) LocalDate issueDate,
        @NotNull(groups = Complete.class)
        @Pattern(regexp = "[0-9]{1,17}(\\.[0-9]{1,2})?") @DecimalMin("0.01") String total,
        @NotBlank String issuer,
        @Pattern(regexp = "[\\p{L}\\p{N}]*") String taxId,
        String number,
        @NotBlank(groups = Complete.class) String description,
        @NotEmpty(groups = Complete.class) Set<@NotBlank String> categories,
        String extractText,
        FileAction fileAction,
        @NotNull Action action
) {
    public interface Complete extends Default {}
    public enum Action { SAVE, ACCEPT }
    public enum FileAction { KEEP, REPLACE, REMOVE }
}

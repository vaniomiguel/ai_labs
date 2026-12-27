package pt.contias.domain;

import java.util.Map;

public record AutofillResult(Map<String, String> fields, Map<String, String> matches,
                             Map<String, String> alternatives) {
    public static final AutofillResult EMPTY = new AutofillResult(Map.of(), Map.of(), Map.of());

    public AutofillResult {
        fields = Map.copyOf(fields);
        matches = Map.copyOf(matches);
        alternatives = Map.copyOf(alternatives);
    }
}

package pt.contias.service.autofill;

import java.util.*;
import java.util.stream.Collectors;
import pt.contias.domain.AutofillResult;
import pt.contias.dto.Category;
import tools.jackson.databind.JsonNode;

final class CategoryMatches {
    private static final int MAX_EVIDENCE_LENGTH = 180;
    private final Map<String, Category> catalog = new LinkedHashMap<>();

    CategoryMatches(List<Category> categories) {
        categories.forEach(category -> catalog.put(category.code(), category));
    }

    String choices() {
        return catalog.values().stream().filter(c -> c.parent() != null)
                .map(c -> c.code() + " " + c.label() + " (" + catalog.get(c.parent()).label() + ")")
                .collect(Collectors.joining("\n"));
    }

    AutofillResult parse(JsonNode root, String text, Map<String, String> fields) {
        var matches = supported(root.path("matches"), text);
        var alternatives = supported(root.path("alternatives"), text);
        // Conflicting confidence signals require a human choice.
        matches.keySet().removeAll(alternatives.keySet());
        for (String code : List.copyOf(matches.keySet())) {
            var category = catalog.get(code);
            while (category.parent() != null) {
                matches.remove(category.parent());
                alternatives.remove(category.parent());
                category = catalog.get(category.parent());
            }
        }
        return new AutofillResult(fields, matches, alternatives);
    }

    private Map<String, String> supported(JsonNode items, String text) {
        Map<String, String> result = new LinkedHashMap<>();
        if (!items.isArray()) return result;
        for (var item : items) {
            var code = item.path("code");
            var phrase = item.path("evidence");
            if (!code.isString() || !phrase.isString()) continue;
            var category = catalog.get(code.asString());
            if (category == null || category.parent() == null) continue;
            String evidence = phrase.asString().strip();
            if (!evidence.isBlank() && evidence.length() <= MAX_EVIDENCE_LENGTH && text.contains(evidence)) {
                result.putIfAbsent(category.code(), evidence);
            }
        }
        return result;
    }
}

package pt.contias.service.autofill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import pt.contias.domain.AutofillResult;
import pt.contias.exception.ExtractionFailed;
import pt.contias.service.CategoryService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class InvoiceAutofill {
    private static final String MODEL_DRAFT_END = "</think>\n";
    private static final String SYSTEM_INSTRUCTIONS = "prompts/invoice-autofill-system.txt";
    private static final String TEXT_TEMPLATE = "prompts/invoice-autofill-user.txt";
    private static final String FILENAME_TEMPLATE = "prompts/invoice-filename-user.txt";
    private static final Pattern PARAMETER = Pattern.compile("\\{[a-z ]+}");
    private static final List<String> FILENAME_FIELDS = List.of("issueDate", "description");
    private static final List<String> FIELDS = List.of("issuer", "taxId", "number", "issueDate", "total", "description");
    private static final List<String> CATEGORY_FIELDS = List.of("matches", "alternatives");

    private final CategoryService categories;
    private final ChatModel model;
    private final ObjectMapper json;
    private final String instructions;
    private final String textTemplate;
    private final String filenameTemplate;
    private final String fieldsOnlyTemplate;

    InvoiceAutofill(ChatModel model, ObjectMapper json, CategoryService categories) throws IOException {
        this.categories = categories;
        this.model = model;
        this.json = json;
        instructions = resource(SYSTEM_INSTRUCTIONS);
        textTemplate = resource(TEXT_TEMPLATE);
        filenameTemplate = resource(FILENAME_TEMPLATE);
        // Keep the catalog and its introduction together in a separate paragraph.
        fieldsOnlyTemplate = Arrays.stream(textTemplate.split("\\R\\R"))
                .filter(paragraph -> !paragraph.contains("{catalog}"))
                .collect(Collectors.joining("\n\n"));
    }

    private static String resource(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    public Map<String, String> suggest(String text) {
        if (text == null || text.isBlank()) return Map.of();
        return request(text, null, FIELDS, null).fields();
    }

    public AutofillResult review(String text, String filename) {
        if (text == null || text.isBlank()) {
            if (filename == null || filename.isBlank()) return AutofillResult.EMPTY;
            return request("", filename, FILENAME_FIELDS, null);
        }
        return request(text, filename, FIELDS, categoryChoices());
    }

    public AutofillResult categoriesOnly(String text) {
        if (text == null || text.isBlank()) return AutofillResult.EMPTY;
        return request(text, null, List.of(), categoryChoices());
    }

    private CategoryMatches categoryChoices() {
        return new CategoryMatches(categories.categories(""));
    }

    private String userMessage(String text, String filename, List<String> fields, CategoryMatches choices) {
        String name = json.writeValueAsString(filename);
        if (text.isEmpty()) return filenameTemplate.replace("{filename}", name);

        var requested = new ArrayList<>(fields);
        if (choices != null) requested.addAll(CATEGORY_FIELDS);
        String template = choices == null ? fieldsOnlyTemplate : textTemplate;
        var parameters = Map.of(
                "{list of fields separated by comma}", String.join(", ", requested),
                "{filename}", name,
                "{text extract}", json.writeValueAsString(text),
                "{catalog}", choices == null ? "" : choices.choices());
        return PARAMETER.matcher(template).replaceAll(match -> Matcher.quoteReplacement(parameters.get(match.group())));
    }

    private AutofillResult request(String text, String filename, List<String> requested, CategoryMatches choices) {
        try {
            var user = new UserMessage(userMessage(text, filename, requested, choices));
            var root = readResponse(model.call(new SystemMessage(instructions), user));
            var fields = readFields(root, requested);
            boolean hasCategories = choices != null &&
                    (root.path("matches").isArray() || root.path("alternatives").isArray());
            if (!text.isEmpty() && fields.isEmpty() && !root.isEmpty() && !hasCategories) {
                throw new IllegalArgumentException("No usable invoice fields");
            }
            return choices == null ? new AutofillResult(fields, Map.of(), Map.of())
                    : choices.parse(root, text, fields);
        } catch (RuntimeException failure) {
            throw new ExtractionFailed(failure);
        }
    }

    private JsonNode readResponse(String response) {
        String content = response.strip();
        // Some local models include a draft before the final JSON answer.
        int endOfDraft = content.lastIndexOf(MODEL_DRAFT_END);
        if (endOfDraft >= 0) content = content.substring(endOfDraft + MODEL_DRAFT_END.length()).strip();
        if (content.startsWith("```") && content.endsWith("```")) {
            content = content.substring(3, content.length() - 3).replaceFirst("(?i)^json", "").strip();
        }
        var root = json.readTree(content);
        if (!root.isObject()) throw new IllegalArgumentException("Expected invoice fields");
        return root;
    }

    private Map<String, String> readFields(JsonNode root, List<String> allowedFields) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String field : allowedFields) {
            var node = root.path(field);
            if (!node.isString() && !node.isNumber()) continue;
            String value = InvoiceFieldValues.normalize(field, node.asString().strip());
            if (!value.isBlank()) result.put(field, value);
        }
        return result;
    }
}

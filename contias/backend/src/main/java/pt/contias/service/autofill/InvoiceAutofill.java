package pt.contias.service.autofill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private static final String SYSTEM_INSTRUCTIONS = "prompts/invoice-autofill-system.txt";
    private static final String USER_TEMPLATE = "prompts/invoice-autofill-user.txt";
    private static final List<String> FIELDS = List.of("issuer", "taxId", "number", "issueDate", "total", "description");

    private static final String CATEGORY_INSTRUCTIONS = "prompts/invoice-categories.txt";
    private static final String CATEGORY_TEMPLATE = "prompts/invoice-categories-user.txt";
    private final CategoryService categories;
    private final String categoryInstructions;
    private final String categoryTemplate;
    private final ChatModel model;
    private final ObjectMapper json;
    private final String instructions;
    private final String template;

    InvoiceAutofill(ChatModel model, ObjectMapper json, CategoryService categories) throws IOException {
        this.categories = categories;
        categoryInstructions = resource(CATEGORY_INSTRUCTIONS);
        categoryTemplate = resource(CATEGORY_TEMPLATE);
        this.model = model;
        this.json = json;
        instructions = resource(SYSTEM_INSTRUCTIONS);
        template = resource(USER_TEMPLATE)
                .replace("{list of fields separated by comma}", String.join(", ", FIELDS));
    }

    private static String resource(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    public Map<String, String> suggest(String text) {
        if (text == null || text.isBlank()) return Map.of();
        return request(text, instructions, template, null).fields();
    }

    public AutofillResult review(String text) {
        return classify(text, template);
    }

    public AutofillResult categoriesOnly(String text) {
        return classify(text, categoryTemplate);
    }

    private AutofillResult classify(String text, String userTemplate) {
        if (text == null || text.isBlank()) return AutofillResult.EMPTY;
        var choices = new CategoryMatches(categories.categories(""));
        String system = instructions + "\n" + categoryInstructions.replace("{catalog}", choices.choices());
        return request(text, system, userTemplate, choices);
    }

    private AutofillResult request(String text, String system, String userTemplate, CategoryMatches choices) {
        var user = new UserMessage(userTemplate.replace("{text extract}", text));
        try {
            var root = readResponse(model.call(new SystemMessage(system), user));
            var fields = readFields(root);
            boolean hasCategories = choices != null &&
                    (root.path("matches").isArray() || root.path("alternatives").isArray());
            if (fields.isEmpty() && !root.isEmpty() && !hasCategories) {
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
        if (content.startsWith("```") && content.endsWith("```")) {
            content = content.substring(3, content.length() - 3).replaceFirst("(?i)^json", "").strip();
        }
        var root = json.readTree(content);
        if (!root.isObject()) throw new IllegalArgumentException("Expected invoice fields");
        return root;
    }

    private Map<String, String> readFields(JsonNode root) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String field : FIELDS) {
            var node = root.path(field);
            if (!node.isString() && !node.isNumber()) continue;
            String value = InvoiceFieldValues.normalize(field, node.asString().strip());
            if (!value.isBlank()) result.put(field, value);
        }
        return result;
    }
}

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
import pt.contias.exception.ExtractionFailed;
import tools.jackson.databind.ObjectMapper;

@Service
public class InvoiceAutofill {
    private static final String SYSTEM_INSTRUCTIONS = "prompts/invoice-autofill-system.txt";
    private static final String USER_TEMPLATE = "prompts/invoice-autofill-user.txt";
    private static final List<String> FIELDS = List.of("issuer", "taxId", "number", "issueDate", "total", "description");

    private final ChatModel model;
    private final ObjectMapper json;
    private final String instructions;
    private final String template;

    InvoiceAutofill(ChatModel model, ObjectMapper json) throws IOException {
        this.model = model;
        this.json = json;
        instructions = new ClassPathResource(SYSTEM_INSTRUCTIONS).getContentAsString(StandardCharsets.UTF_8);
        template = new ClassPathResource(USER_TEMPLATE).getContentAsString(StandardCharsets.UTF_8)
                .replace("{list of fields separated by comma}", String.join(", ", FIELDS));
    }

    public Map<String, String> suggest(String text) {
        if (text == null || text.isBlank()) return Map.of();
        var user = new UserMessage(template.replace("{text extract}", text));
        try {
            String response = model.call(new SystemMessage(instructions), user);
            return readFields(response);
        } catch (RuntimeException failure) {
            throw new ExtractionFailed(failure);
        }
    }

    private Map<String, String> readFields(String response) {
        String content = response.strip();
        if (content.startsWith("```") && content.endsWith("```")) {
            content = content.substring(3, content.length() - 3).replaceFirst("(?i)^json", "").strip();
        }
        var root = json.readTree(content);
        if (!root.isObject()) throw new IllegalArgumentException("Expected invoice fields");
        Map<String, String> result = new LinkedHashMap<>();
        for (String field : FIELDS) {
            var node = root.path(field);
            if (!node.isString() && !node.isNumber()) continue;
            String value = InvoiceFieldValues.normalize(field, node.asString().strip());
            if (!value.isBlank()) result.put(field, value);
        }
        if (result.isEmpty() && !root.isEmpty()) throw new IllegalArgumentException("No usable invoice fields");
        return result;
    }
}

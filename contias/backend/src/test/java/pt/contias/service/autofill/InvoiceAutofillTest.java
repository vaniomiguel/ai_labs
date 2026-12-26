package pt.contias.service.autofill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.core.io.ClassPathResource;
import pt.contias.exception.ExtractionFailed;
import pt.contias.support.FlowCapture;
import static org.junit.jupiter.api.Assertions.*;
import tools.jackson.databind.json.JsonMapper;

class InvoiceAutofillTest {
    @RegisterExtension
    final FlowCapture logs = new FlowCapture();

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void skipsMissingAndBlankText() throws IOException {
        var service = new InvoiceAutofill(prompt -> fail("Unexpected model call"), json);
        assertTrue(service.suggest(null).isEmpty());
        assertTrue(service.suggest(" \n\t").isEmpty());
    }

    @Test
    void sendsBothMessagesWithLiteralOcrAndOnlyTheSixRequestedFields() throws IOException {
        String text = "Fatura {FT} $123\nTotal 1.234,56 EUR";
        String system = resource("invoice-autofill-system.txt");
        String user = resource("invoice-autofill-user.txt")
                .replace("{list of fields separated by comma}", "issuer, taxId, number, issueDate, total, description")
                .replace("{text extract}", text);
        var service = new InvoiceAutofill(prompt -> {
            assertEquals(2, prompt.getInstructions().size());
            assertEquals(system, prompt.getSystemMessage().getText());
            assertTrue(system.contains("exercise judgement"));
            assertEquals(user, prompt.getUserMessage().getText());
            assertFalse(user.contains("{list of fields separated by comma}"));
            assertFalse(user.contains("{text extract}"));
            assertTrue(user.endsWith(text));
            return response("""
                    ```json
                    {"issuer":"Loja","taxId":501234567,"number":"FT 123","issueDate":"19/02/2026",
                    "total":"1.234,56 EUR","description":"Luz","categories":["62"],"extractText":"discard"}
                    ```
                    """);
        }, json);
        assertEquals(Map.of("issuer", "Loja", "taxId", "501234567", "number", "FT 123",
                "issueDate", "2026-02-19", "total", "1234.56", "description", "Luz"), service.suggest(text));
    }

    @Test
    void keepsUsableFieldsWhenOthersAreAbsentOrInvalid() throws IOException {
        var service = new InvoiceAutofill(prompt -> response("""
                {"taxId":"??","issueDate":"31/02/2026","description":null,"number":[],"total":42.55}
                """), json);
        var trace = FlowCapture.development().request();
        var fields = trace.ai("Total 42.55", service::suggest);
        assertEquals(Map.of("total", "42.55"), fields);
        assertEquals(2, logs.messages().size());
        assertTrue(logs.messages().getLast().startsWith(trace.key() + " AI_FINISHED durationMs="));
        assertFalse(logs.messages().toString().contains("42.55"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"broken", "[]", "null", "{\"total\":\"invalid\"}"})
    void rejectsUnusableResponses(String output) throws IOException {
        var service = new InvoiceAutofill(prompt -> response(output), json);
        assertThrows(ExtractionFailed.class, () -> service.suggest("Invoice"));
    }

    @Test
    void reportsModelFailure() throws IOException {
        var service = new InvoiceAutofill(prompt -> { throw new IllegalStateException(); }, json);
        assertThrows(ExtractionFailed.class, () -> service.suggest("Invoice"));
    }

    private static ChatResponse response(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }

    private static String resource(String filename) throws IOException {
        return new ClassPathResource("prompts/" + filename).getContentAsString(StandardCharsets.UTF_8);
    }
}

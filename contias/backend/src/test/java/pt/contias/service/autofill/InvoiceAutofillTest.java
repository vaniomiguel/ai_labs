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
import pt.contias.dto.Category;
import pt.contias.exception.ExtractionFailed;
import pt.contias.service.CategoryService;
import pt.contias.support.FlowCapture;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvoiceAutofillTest {
    @RegisterExtension
    final FlowCapture logs = new FlowCapture();

    private final CategoryService categories = mock(CategoryService.class);
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void skipsMissingAndBlankText() throws IOException {
        var service = new InvoiceAutofill(prompt -> fail("Unexpected model call"), json, categories);
        assertTrue(service.suggest(null).isEmpty());
        assertTrue(service.suggest(" \n\t").isEmpty());
        assertTrue(service.review(null, " ").fields().isEmpty());
        assertTrue(service.categoriesOnly("").fields().isEmpty());
    }

    @Test
    void sendsLiteralInputsTogetherAndChecksCategoriesAgainstTextAlone() throws IOException {
        String text = "Água\n{filename} 14/12/2026";
        String filename = "20261215_\"Eletricidade\"_{text extract}_%s.pdf";
        when(categories.categories("")).thenReturn(List.of(new Category("624", "Energia", null),
                new Category("6241", "Eletricidade", "624")));
        String expected = resource("invoice-upload-user.txt")
                .replace("{list of fields separated by comma}", "issuer, taxId, number, issueDate, total, description")
                .formatted(json.writeValueAsString(text), json.writeValueAsString(filename));
        var service = new InvoiceAutofill(prompt -> {
            assertEquals(expected, prompt.getUserMessage().getText());
            assertTrue(expected.indexOf("YYYYMMDD") >= 0);
            assertTrue(expected.indexOf("DDMMYYYY") > expected.indexOf("YYYYMMDD"));
            return response("""
                    {"issueDate":"2026-12-14","description":"Água",
                     "matches":[{"code":"6241","evidence":"Eletricidade"}]}
                    """);
        }, json, categories);
        var result = service.review(text, filename);
        assertEquals("2026-12-14", result.fields().get("issueDate"));
        assertTrue(result.matches().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"20261215", "15122026"})
    void filenameOnlyAllowsJustDateAndDescription(String date) throws IOException {
        var service = new InvoiceAutofill(prompt -> {
            assertTrue(prompt.getUserMessage().getText().contains(date + "_EDP_Eletricidade.pdf"));
            return response("""
                    {"issueDate":"2026-12-15","description":"Eletricidade","issuer":"EDP","total":12,
                     "taxId":"123","number":"FT 1","matches":[{"code":"6241","evidence":"Eletricidade"}]}
                    """);
        }, json, categories);
        var result = service.review("  ", date + "_EDP_Eletricidade.pdf");
        assertEquals(Map.of("issueDate", "2026-12-15", "description", "Eletricidade"), result.fields());
        assertTrue(result.matches().isEmpty());
        assertTrue(result.alternatives().isEmpty());
        verifyNoInteractions(categories);
    }

    @Test
    void readsOnlyTheFinalAnswerAfterAModelDraft() throws IOException {
        var service = new InvoiceAutofill(prompt -> response("""
                {"issuer":"EDP"}
                Draft
                </think>

                {"issueDate":"2026-12-15","description":"Eletricidade","matches":[],"alternatives":[]}
                """), json, categories);
        var result = service.review("FT 32", "15122026_EDP_Eletricidade.pdf");
        assertEquals(Map.of("issueDate", "2026-12-15", "description", "Eletricidade"), result.fields());
    }

    @Test
    void discardsInvalidFilenameDateAndUnrelatedFields() throws IOException {
        var service = new InvoiceAutofill(prompt -> response("""
                {"issueDate":"2026-02-30","issuer":"EDP"}
                """), json, categories);
        assertTrue(service.review(null, "20260230_EDP.pdf").fields().isEmpty());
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
        }, json, categories);
        assertEquals(Map.of("issuer", "Loja", "taxId", "501234567", "number", "FT 123",
                "issueDate", "2026-02-19", "total", "1234.56", "description", "Luz"), service.suggest(text));
    }

    @Test
    void keepsUsableFieldsWhenOthersAreAbsentOrInvalid() throws IOException {
        var service = new InvoiceAutofill(prompt -> response("""
                {"taxId":"??","issueDate":"31/02/2026","description":null,"number":[],"total":42.55}
                """), json, categories);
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
        var service = new InvoiceAutofill(prompt -> response(output), json, categories);
        assertThrows(ExtractionFailed.class, () -> service.suggest("Invoice"));
    }

    @Test
    void reportsModelFailure() throws IOException {
        var service = new InvoiceAutofill(prompt -> { throw new IllegalStateException(); }, json, categories);
        assertThrows(ExtractionFailed.class, () -> service.suggest("Invoice"));
    }

    @Test
    void keepsSpecificSupportedMatchesAndSeparatesAlternatives() throws IOException {
        when(categories.categories("")).thenReturn(List.of(new Category("62", "Serviços", null),
                new Category("624", "Energia", "62"), new Category("6241", "Eletricidade", "624"),
                new Category("6243", "Água", "624"), new Category("6233", "Material", "62")));
        var service = new InvoiceAutofill(prompt -> {
            assertTrue(prompt.getSystemMessage().getText().contains("6241 Eletricidade (Energia)"));
            assertTrue(prompt.getUserMessage().getText().stripTrailing().endsWith("Electricity, water, paper"));
            return response("""
                    {"matches":[{"code":"624","evidence":"Electricity"},{"code":"6241","evidence":"Electricity"},
                    {"code":"6243","evidence":"water"},{"code":"6243","evidence":"water"},
                    {"code":"62","evidence":"paper"},{"code":"999","evidence":"paper"},
                    {"code":"6233","evidence":"invented"},null],
                    "alternatives":[{"code":"6233","evidence":"paper"}]}
                    """);
        }, json, categories);
        var result = service.categoriesOnly("Electricity, water, paper");
        assertEquals(Map.of("6241", "Electricity", "6243", "water"), result.matches());
        assertEquals(Map.of("6233", "paper"), result.alternatives());
    }

    @Test
    void malformedCategoriesDoNotDiscardFields() throws IOException {
        var service = new InvoiceAutofill(prompt -> response("""
                {"issuer":"Loja","matches":false,"alternatives":[{"code":123}]}
                """), json, categories);
        var result = service.review("Loja", "a.pdf");
        assertEquals(Map.of("issuer", "Loja"), result.fields());
        assertTrue(result.matches().isEmpty());
        assertTrue(result.alternatives().isEmpty());
    }

    private static ChatResponse response(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }

    private static String resource(String filename) throws IOException {
        return new ClassPathResource("prompts/" + filename).getContentAsString(StandardCharsets.UTF_8);
    }
}

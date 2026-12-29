package pt.contias;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.ollama.autoconfigure.OllamaApiAutoConfiguration;
import org.springframework.ai.model.ollama.autoconfigure.OllamaChatAutoConfiguration;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class OllamaChatConfigurationTest {
    private static final String TEST_OLLAMA_URL = "http://localhost:11434";

    @Test
    void sendsDefaultContextAndDisablesThinking() {
        assertRequest(4096, false);
    }

    @Test
    void sendsConfiguredContextAndEnablesThinking() {
        assertRequest(8192, true,
                "spring.ai.ollama.chat.num-ctx=8192",
                "spring.ai.ollama.chat.think=true");
    }

    private void assertRequest(int contextTokens, boolean think, String... overrides) {
        var client = RestClient.builder();
        var server = MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo(TEST_OLLAMA_URL + "/api/chat"))
                .andExpect(jsonPath("$.options.num_ctx").value(contextTokens))
                .andExpect(jsonPath("$.think").value(think))
                .andRespond(withSuccess("""
                        {"model":"qwen3.5:9b","done":true,"message":{"role":"assistant","content":"{}"}}
                        """, MediaType.APPLICATION_JSON));

        new ApplicationContextRunner()
                .withInitializer(context -> ConfigDataEnvironmentPostProcessor.applyTo(context.getEnvironment()))
                .withConfiguration(AutoConfigurations.of(OllamaApiAutoConfiguration.class,
                        OllamaChatAutoConfiguration.class))
                .withBean(RestClient.Builder.class, () -> client)
                .withBean(ToolCallingManager.class, () -> ToolCallingManager.builder().build())
                .withPropertyValues("spring.ai.ollama.base-url=" + TEST_OLLAMA_URL,
                        "spring.ai.ollama.init.pull-model-strategy=never")
                .withPropertyValues(overrides)
                .run(context -> assertEquals("{}", context.getBean(ChatModel.class).call("Test invoice")));
        server.verify();
    }
}

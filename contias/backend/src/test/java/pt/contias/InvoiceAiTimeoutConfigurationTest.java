package pt.contias;

import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.assertEquals;

class InvoiceAiTimeoutConfigurationTest {
    @ParameterizedTest
    @CsvSource({"dev,5m", "prod,5m", "local,15m"})
    void setsProfileDefaultsAndAcceptsEnvironmentOverride(String profile, String defaultTimeout) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        ConfigDataEnvironmentPostProcessor.applyTo(environment);

        assertEquals(defaultTimeout, environment.getRequiredProperty("contias.ai.invoice-timeout"));

        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("testEnvironment",
                Map.of("CONTIAS_AI_INVOICE_TIMEOUT", "20m")));

        assertEquals("20m", environment.getRequiredProperty("contias.ai.invoice-timeout"));
    }
}

package pt.contias.logging;

import java.util.List;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.mock.env.MockEnvironment;
import pt.contias.exception.ExtractionFailed;
import pt.contias.support.FlowCapture;
import static org.junit.jupiter.api.Assertions.*;

class InvoiceFlowLogTest {
    @RegisterExtension
    final FlowCapture logs = new FlowCapture();

    @Test
    void restrictsEventsToDevelopmentProfiles() {
        var env = new MockEnvironment();
        env.setDefaultProfiles("local");
        new InvoiceFlowLog(env).invoice(1).event("DEFAULT");
        for (String profile : List.of("local", "dev", "test", "prod", "staging")) {
            env.setActiveProfiles(profile);
            new InvoiceFlowLog(env).invoice(1).event(profile);
        }
        env.setActiveProfiles("prod", "dev");
        new InvoiceFlowLog(env).request().event("MIXED");
        assertEquals(List.of("invoice=1 DEFAULT", "invoice=1 local", "invoice=1 dev"), logs.messages());
    }

    @Test
    void limitsDebugOptInToDevelopmentProfiles() {
        var env = new MockEnvironment().withProperty("contias.ai.debug-logs", "true");
        env.setDefaultProfiles("local");
        assertTrue(new InvoiceFlowLog(env).invoice(1).aiDebug());
        env.setActiveProfiles("dev");
        assertTrue(new InvoiceFlowLog(env).request().aiDebug());
        env.setActiveProfiles("dev", "prod");
        assertFalse(new InvoiceFlowLog(env).request().aiDebug());
    }

    @Test
    void logsOnlySafeMetadataForSkippedAndTimedOutAi() {
        var trace = FlowCapture.development().invoice(1);
        trace.ai(" ", ignored -> fail("Blank input"));
        assertThrows(ExtractionFailed.class, () -> trace.ai("private text", ignored -> {
            throw new ExtractionFailed(new TimeoutException("private exception"));
        }));
        assertEquals(List.of("AI_SKIPPED", "AI_STARTED", "AI_FAILED"), logs.events(1));
        assertTrue(logs.messages().getLast().contains("reason=TIMEOUT durationMs="));
        assertFalse(logs.messages().toString().contains("private"));
    }
}

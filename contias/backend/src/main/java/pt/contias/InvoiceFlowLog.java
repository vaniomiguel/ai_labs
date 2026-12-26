package pt.contias;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class InvoiceFlowLog {
    private static final Logger LOG = LoggerFactory.getLogger(InvoiceFlowLog.class);
    private static final Set<String> DEVELOPMENT = Set.of("local", "dev");
    private final boolean enabled;

    InvoiceFlowLog(Environment environment) {
        var profiles = environment.getActiveProfiles();
        if (profiles.length == 0) profiles = environment.getDefaultProfiles();
        enabled = profiles.length > 0 && Arrays.stream(profiles).allMatch(DEVELOPMENT::contains);
    }

    boolean enabled() { return enabled; }

    Trace invoice(long id) {
        return enabled ? new Trace("invoice=" + id) : Trace.OFF;
    }

    Trace request() {
        return enabled ? new Trace("request=" + UUID.randomUUID()) : Trace.OFF;
    }

    void afterCommit(Invoice invoice, String event) {
        if (!enabled) return;
        var trace = invoice(invoice.id);
        var status = invoice.status;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                trace.event(event + " status=" + status);
            }
        });
    }

    record Trace(String key) {
        static final Trace OFF = new Trace(null);

        void event(String message) {
            if (key != null) LOG.info("{} {}", key, message);
        }

        Map<String, String> ai(String text, Function<String, Map<String, String>> operation) {
            if (text == null || text.isBlank()) {
                event("AI_SKIPPED reason=NO_TEXT");
                return Map.of();
            }
            if (key == null) return operation.apply(text);
            event("AI_STARTED");
            long start = System.nanoTime();
            try {
                var fields = operation.apply(text);
                event("AI_FINISHED" + elapsed(start));
                return fields;
            } catch (RuntimeException failure) {
                event("AI_FAILED reason=" + reason(failure) + elapsed(start));
                throw failure;
            }
        }

        private String elapsed(long start) {
            return " durationMs=" + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        }

        static String reason(Throwable failure) {
            if (failure.getCause() instanceof TimeoutException) return "TIMEOUT";
            if (failure.getCause() instanceof InterruptedException) return "INTERRUPTED";
            return "ERROR";
        }
    }
}

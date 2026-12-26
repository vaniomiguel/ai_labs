package pt.contias.scheduling;

import java.sql.SQLException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.contias.repository.InvoiceQueue;
import pt.contias.service.InvoiceProcessor;

@Component
@ConditionalOnProperty(name = "invoice.worker.enabled", matchIfMissing = true)
public class InvoiceWorker {
    private final InvoiceQueue queue;
    private final InvoiceProcessor processor;

    public InvoiceWorker(InvoiceQueue queue, InvoiceProcessor processor) {
        this.queue = queue;
        this.processor = processor;
    }

    @Scheduled(fixedDelay = 1000)
    public void processNext() throws SQLException {
        queue.withNextJob(processor::process);
    }
}

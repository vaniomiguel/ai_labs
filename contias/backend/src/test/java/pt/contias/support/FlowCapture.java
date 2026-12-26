package pt.contias.support;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;
import pt.contias.logging.InvoiceFlowLog;

public class FlowCapture implements BeforeEachCallback, AfterEachCallback {
    private final Logger logger = (Logger) LoggerFactory.getLogger(InvoiceFlowLog.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();

    public static InvoiceFlowLog development() {
        var env = new MockEnvironment();
        env.setActiveProfiles("dev");
        return new InvoiceFlowLog(env);
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        events.start();
        logger.addAppender(events);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        logger.detachAppender(events);
        events.stop();
    }

    public List<String> messages() {
        return events.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    public List<String> events(long id) {
        String prefix = "invoice=" + id + " ";
        return messages().stream().filter(line -> line.startsWith(prefix))
                .map(line -> line.substring(prefix.length()).split(" ")[0]).toList();
    }
}

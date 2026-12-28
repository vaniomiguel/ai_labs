package pt.contias.service.autofill;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import pt.contias.domain.AutofillResult;
import pt.contias.exception.ExtractionFailed;

public final class TimedAutofill {
    private static final Duration INTERACTIVE_TIMEOUT = Duration.ofMinutes(5);

    private TimedAutofill() {}

    public static AutofillResult run(Callable<AutofillResult> operation) {
        return run(INTERACTIVE_TIMEOUT, operation);
    }

    public static AutofillResult run(Duration timeout, Callable<AutofillResult> operation) {
        var task = new FutureTask<>(operation);
        Thread.startVirtualThread(task);
        try {
            return task.get(TimeUnit.NANOSECONDS.convert(timeout), TimeUnit.NANOSECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ExtractionFailed(ex);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof ExtractionFailed failure) throw failure;
            throw new ExtractionFailed(ex);
        } catch (TimeoutException ex) {
            throw new ExtractionFailed(ex);
        } finally {
            task.cancel(true);
        }
    }
}

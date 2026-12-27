package pt.contias.service.autofill;

import java.util.concurrent.*;
import pt.contias.domain.AutofillResult;
import pt.contias.exception.ExtractionFailed;

public final class TimedAutofill {
    private static final int AI_TIMEOUT_MINUTES = 5;

    private TimedAutofill() {}

    public static AutofillResult run(Callable<AutofillResult> operation) {
        var task = new FutureTask<>(operation);
        Thread.startVirtualThread(task);
        try {
            return task.get(AI_TIMEOUT_MINUTES, TimeUnit.MINUTES);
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

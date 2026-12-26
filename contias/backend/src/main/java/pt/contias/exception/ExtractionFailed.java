package pt.contias.exception;

public class ExtractionFailed extends RuntimeException {
    public ExtractionFailed(String message) { super(message); }
    public ExtractionFailed(Throwable cause) { super(cause); }
}

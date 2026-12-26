package pt.contias.exception;

public class UnsupportedDocument extends RuntimeException {
    public UnsupportedDocument() {}
    public UnsupportedDocument(Throwable cause) {
        super(cause);
    }
}

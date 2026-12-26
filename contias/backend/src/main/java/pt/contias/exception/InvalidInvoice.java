package pt.contias.exception;

public class InvalidInvoice extends RuntimeException {
    public InvalidInvoice(String field) {
        super(field);
    }
}

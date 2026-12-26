package pt.contias.controller;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import pt.contias.exception.ExtractionFailed;
import pt.contias.exception.InvalidInvoice;
import pt.contias.exception.MissingInvoice;
import pt.contias.exception.PendingInvoice;
import pt.contias.exception.UnsupportedDocument;
import static org.springframework.http.HttpStatus.*;

@RestControllerAdvice
class InvoiceErrors {
    record Problem(String field) {}

    @ExceptionHandler(PendingInvoice.class)
    @ResponseStatus(CONFLICT)
    Problem pending() {
        return new Problem("status");
    }

    @ExceptionHandler(ExtractionFailed.class)
    @ResponseStatus(SERVICE_UNAVAILABLE)
    Problem extractionFailed() {
        return new Problem("extractText");
    }

    @ExceptionHandler
    @ResponseStatus(BAD_REQUEST)
    Problem invalid(InvalidInvoice ex) {
        return new Problem(ex.getMessage());
    }

    @ExceptionHandler
    @ResponseStatus(BAD_REQUEST)
    Problem invalidInput(MethodArgumentNotValidException ex) {
        var field = ex.getBindingResult().getFieldError();
        return new Problem(field == null ? "invoice" : field.getField());
    }

    @ExceptionHandler(UnsupportedDocument.class)
    @ResponseStatus(UNSUPPORTED_MEDIA_TYPE)
    Problem unsupported() {
        return new Problem("file");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(CONTENT_TOO_LARGE)
    Problem oversized() {
        return new Problem("file");
    }

    @ExceptionHandler(MissingInvoice.class)
    @ResponseStatus(NOT_FOUND)
    Problem missing() {
        return new Problem("invoice");
    }
}

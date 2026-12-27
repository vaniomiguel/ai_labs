package pt.contias.controller;

import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import pt.contias.dto.Details;
import pt.contias.dto.InvoiceInput;
import pt.contias.dto.Page;
import pt.contias.exception.InvalidInvoice;
import pt.contias.service.InvoiceService;
import static pt.contias.controller.InvoiceDocuments.document;

@RestController
@RequestMapping("/api")
class InvoiceController {
    private final InvoiceService service;

    InvoiceController(InvoiceService service) {
        this.service = service;
    }

    record Created(long id) {}

    @GetMapping("/invoices")
    Page list(@RequestParam(defaultValue = "0") int page,
              @RequestParam(defaultValue = "false") boolean pending) {
        return service.list(page, pending);
    }

    @GetMapping("/invoices/{id}")
    Details details(@PathVariable long id) {
        return service.details(id);
    }

    @PostMapping("/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    Created manual(@Valid @RequestPart InvoiceInput invoice, MultipartHttpServletRequest request) throws IOException {
        return new Created(service.create(invoice, document(request)));
    }

    @PostMapping("/invoices/upload")
    @ResponseStatus(HttpStatus.CREATED)
    Created upload(MultipartHttpServletRequest request) throws IOException {
        if (request.getMultiFileMap().containsKey("invoice")) throw new InvalidInvoice("invoice");
        return new Created(service.enqueue(document(request)));
    }

    @PostMapping("/invoices/{id}/accept")
    Details accept(@PathVariable long id) {
        return service.accept(id);
    }

    @PostMapping("/invoices/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void retry(@PathVariable long id) {
        service.retry(id);
    }

    @PutMapping("/invoices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void edit(@PathVariable long id, @Valid @RequestPart InvoiceInput invoice,
              MultipartHttpServletRequest request) throws IOException {
        service.edit(id, invoice, document(request));
    }

    @GetMapping("/invoices/{id}/file")
    ResponseEntity<byte[]> download(@PathVariable long id) {
        var file = service.file(id);
        var disposition = ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore()).body(file.content());
    }

    @DeleteMapping("/invoices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        service.delete(id);
    }
}

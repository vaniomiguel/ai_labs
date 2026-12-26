package pt.contias;

import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import static pt.contias.InvoiceQueries.*;

@RestController
@RequestMapping("/api")
class InvoiceController {
    private final InvoiceService service;
    private final InvoiceExtraction extraction;
    private final InvoiceAutofill autofill;
    private final DataSize maxFileSize;
    private final InvoiceFlowLog flow;

    InvoiceController(InvoiceService service, InvoiceExtraction extraction, InvoiceAutofill autofill, InvoiceFlowLog flow,
                      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxFileSize) {
        this.service = service;
        this.flow = flow;
        this.extraction = extraction;
        this.autofill = autofill;
        this.maxFileSize = maxFileSize;
    }

    record Created(long id) {}
    record Catalog(List<Category> categories, long maxFileBytes) {}
    record Extracted(String text) {}

    @PostMapping("/invoices/autofill")
    Map<String, String> autofill(@RequestBody Extracted extracted) {
        return flow.request().ai(extracted.text(), autofill::suggest);
    }

    @PostMapping("/invoices/extract")
    Extracted extract(MultipartHttpServletRequest request) throws IOException {
        var file = document(request);
        if (file == null) throw new InvalidInvoice("file");
        return new Extracted(extraction.extract(file, flow.request()));
    }

    @PostMapping("/invoices/{id}/extract")
    Extracted extractSaved(@PathVariable long id) {
        return new Extracted(extraction.extract(service.file(id), flow.invoice(id)));
    }

    @GetMapping("/categories")
    Catalog categories(@RequestParam(defaultValue = "") String q) {
        return new Catalog(service.categories(q), maxFileSize.toBytes());
    }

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

    private Document document(MultipartHttpServletRequest request) throws IOException {
        var parts = request.getMultiFileMap();
        if (parts.keySet().stream().anyMatch(key -> !key.equals("file") && !key.equals("invoice"))
                || parts.getOrDefault("invoice", List.of()).size() > 1) {
            throw new InvalidInvoice("file");
        }
        List<MultipartFile> files = request.getFiles("file");
        if (files.isEmpty()) return null;
        if (files.size() != 1) throw new InvalidInvoice("file");
        var file = files.getFirst();
        return Document.verified(file.getOriginalFilename(), file.getBytes());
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

package pt.contias.controller;

import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import pt.contias.domain.AutofillResult;
import pt.contias.exception.InvalidInvoice;
import pt.contias.logging.InvoiceFlowLog;
import pt.contias.service.InvoiceService;
import pt.contias.service.autofill.InvoiceAutofill;
import pt.contias.service.autofill.TimedAutofill;
import pt.contias.service.extraction.InvoiceExtraction;
import static pt.contias.controller.InvoiceDocuments.document;

@RestController
@RequestMapping("/api")
class ExtractionController {
    private final InvoiceService service;
    private final InvoiceExtraction extraction;
    private final InvoiceAutofill autofill;
    private final InvoiceFlowLog flow;

    ExtractionController(InvoiceService service, InvoiceExtraction extraction,
                         InvoiceAutofill autofill, InvoiceFlowLog flow) {
        this.service = service;
        this.flow = flow;
        this.extraction = extraction;
        this.autofill = autofill;
    }

    record Extracted(String text) {}

    @PostMapping("/invoices/autofill")
    Map<String, String> autofill(@RequestBody Extracted extracted) {
        var trace = flow.request();
        return trace.ai(extracted.text(), input -> autofill.suggest(input, trace));
    }

    record Suggestions(Map<String, String> matches, Map<String, String> alternatives) {}

    @PostMapping("/invoices/category-suggestions")
    Suggestions categories(@RequestBody Extracted extracted) {
        var trace = flow.request();
        var result = trace.ai(extracted.text(),
                input -> TimedAutofill.run(() -> autofill.categoriesOnly(input, trace)), AutofillResult.EMPTY);
        return new Suggestions(result.matches(), result.alternatives());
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
}

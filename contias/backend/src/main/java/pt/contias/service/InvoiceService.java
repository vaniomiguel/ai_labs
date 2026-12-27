package pt.contias.service;

import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.contias.domain.Document;
import pt.contias.domain.InvoiceFields;
import pt.contias.dto.Details;
import pt.contias.dto.InvoiceInput;
import pt.contias.dto.Page;
import pt.contias.entity.Invoice;
import pt.contias.exception.InvalidInvoice;
import pt.contias.exception.MissingInvoice;
import pt.contias.logging.InvoiceFlowLog;
import pt.contias.repository.InvoiceQueries;
import pt.contias.repository.Invoices;
import static pt.contias.dto.InvoiceInput.FileAction.*;

@Service
@Transactional(readOnly = true)
public class InvoiceService {
    private final Invoices invoices;
    private final InvoiceQueries queries;
    private final InvoiceFlowLog flow;
    private final CategoryService categories;
    private final Validator validator;

    InvoiceService(CategoryService categories, Invoices invoices, InvoiceQueries queries,
                   InvoiceFlowLog flow, Validator validator) {
        this.validator = validator;
        this.categories = categories;
        this.invoices = invoices;
        this.queries = queries;
        this.flow = flow;
    }

    public Page list(int page, boolean pending) {
        if (page < 0) throw new InvalidInvoice("page");
        return queries.list(page, pending);
    }

    public Details details(long id) {
        return queries.details(accessible(id));
    }

    private Invoice accessible(long id) {
        return invoices.findById(id).orElseThrow(MissingInvoice::new).accessible();
    }

    public Document file(long id) {
        return queries.file(accessible(id).id());
    }

    @Transactional
    public long enqueue(Document file) {
        if (file == null) throw new InvalidInvoice("file");
        var invoice = invoices.save(new Invoice());
        queries.replaceFile(invoice.id(), file);
        flow.afterCommit(invoice, "UPLOADED");
        return invoice.id();
    }

    @Transactional
    public Details accept(long id) {
        var invoice = locked(id);
        String total = invoice.total() == null ? null : invoice.total().toPlainString();
        var input = new InvoiceInput(invoice.issueDate(), total, invoice.issuer(), invoice.taxId(),
                invoice.number(), invoice.description(), invoice.categories(), invoice.extractText(), KEEP);
        var violations = validator.validate(input);
        if (!violations.isEmpty()) {
            throw new InvalidInvoice(violations.iterator().next().getPropertyPath().toString());
        }
        categories.validateSelection(input.categories());
        invoice.accept();
        flow.afterCommit(invoice, "SAVED");
        return queries.details(invoice);
    }

    @Transactional
    public void retry(long id) {
        var invoice = locked(id);
        invoice.requestRetry();
        flow.afterCommit(invoice, "RETRY_REQUESTED");
    }

    @Transactional
    public long create(InvoiceInput input, Document file) {
        if (input.fileAction() != null) throw new InvalidInvoice("fileAction");
        categories.validateSelection(input.categories());
        var invoice = new Invoice();
        invoice.update(invoiceFields(input));
        invoices.save(invoice);
        if (file != null) queries.replaceFile(invoice.id(), file);
        flow.afterCommit(invoice, "SAVED");
        return invoice.id();
    }

    @Transactional
    public void edit(long id, InvoiceInput input, Document file) {
        var action = input.fileAction();
        if (action == null || (action == REPLACE) != (file != null)) {
            throw new InvalidInvoice("fileAction");
        }
        var invoice = locked(id);
        boolean firstSave = invoice.status() == Invoice.Status.TO_REVIEW;
        categories.validateSelection(input.categories());
        invoice.update(invoiceFields(input));
        if (action != KEEP) queries.replaceFile(id, file);
        flow.afterCommit(invoice, firstSave ? "SAVED" : "EDITED");
    }

    private static InvoiceFields invoiceFields(InvoiceInput input) {
        return new InvoiceFields(
                input.issueDate(), new BigDecimal(input.total()), input.issuer(), input.taxId(),
                input.number(), input.description(), Set.copyOf(input.categories()), input.extractText());
    }

    private Invoice locked(long id) {
        return invoices.findForUpdateById(id).orElseThrow(MissingInvoice::new).accessible();
    }

    @Transactional
    public void delete(long id) {
        invoices.delete(locked(id));
    }
}

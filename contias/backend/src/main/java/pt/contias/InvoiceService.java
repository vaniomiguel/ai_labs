package pt.contias;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static pt.contias.InvoiceInput.FileAction.*;
import static pt.contias.InvoiceQueries.*;

class MissingInvoice extends RuntimeException {}
class InvalidInvoice extends RuntimeException {
    InvalidInvoice(String field) {
        super(field);
    }
}

@Service
@Transactional(readOnly = true)
class InvoiceService {
    private final Invoices invoices;
    private final InvoiceQueries queries;

    InvoiceService(Invoices invoices, InvoiceQueries queries) {
        this.invoices = invoices;
        this.queries = queries;
    }

    Page list(int page) {
        if (page < 0) throw new InvalidInvoice("page");
        return queries.list(page);
    }

    List<Category> categories(String query) {
        var catalog = queries.categories();
        String term = searchText(query.strip());
        if (term.isEmpty()) return catalog;
        return catalog.stream()
                .filter(category -> category.parent() != null)
                .filter(category -> category.code().contains(term) || searchText(category.label()).contains(term))
                .toList();
    }

    private static String searchText(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
    }

    Details details(long id) {
        return queries.details(invoices.findById(id).orElseThrow(MissingInvoice::new));
    }

    Document file(long id) {
        return queries.file(id);
    }

    @Transactional
    long create(InvoiceInput input, Document file, boolean upload) {
        if (input.fileAction() != null) throw new InvalidInvoice("fileAction");
        if (upload && file == null) throw new InvalidInvoice("file");
        checkCategories(input.categories());
        var invoice = new Invoice();
        invoice.update(input);
        invoices.save(invoice);
        if (file != null) queries.replaceFile(invoice.id, file);
        return invoice.id;
    }

    @Transactional
    void edit(long id, InvoiceInput input, Document file) {
        var action = input.fileAction();
        if (action == null || (action == REPLACE) != (file != null)) {
            throw new InvalidInvoice("fileAction");
        }
        var invoice = locked(id);
        checkCategories(input.categories());
        invoice.update(input);
        if (action != KEEP) queries.replaceFile(id, file);
    }

    private void checkCategories(Set<String> selected) {
        Map<String, Category> catalog = queries.categories().stream()
                .collect(Collectors.toMap(Category::code, Function.identity()));
        for (String code : selected) {
            var category = catalog.get(code);
            if (category == null || category.parent() == null) throw new InvalidInvoice("categories");
            while (category.parent() != null) {
                if (selected.contains(category.parent())) throw new InvalidInvoice("categories");
                category = catalog.get(category.parent());
            }
        }
    }

    private Invoice locked(long id) {
        return invoices.findForUpdateById(id).orElseThrow(MissingInvoice::new);
    }

    @Transactional
    void delete(long id) {
        invoices.delete(locked(id));
    }
}

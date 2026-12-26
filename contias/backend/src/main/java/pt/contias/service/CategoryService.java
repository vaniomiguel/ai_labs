package pt.contias.service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.contias.dto.Category;
import pt.contias.exception.InvalidInvoice;
import pt.contias.repository.CategoryRepository;

@Service
@Transactional(readOnly = true)
public class CategoryService {
    private final CategoryRepository queries;

    CategoryService(CategoryRepository queries) {
        this.queries = queries;
    }

    public List<Category> categories(String query) {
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

    public void validateSelection(Set<String> selected) {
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
}

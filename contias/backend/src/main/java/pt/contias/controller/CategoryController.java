package pt.contias.controller;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.*;
import pt.contias.dto.Category;
import pt.contias.service.CategoryService;

@RestController
@RequestMapping("/api")
class CategoryController {
    private final CategoryService service;
    private final DataSize maxFileSize;

    CategoryController(CategoryService service,
                       @Value("${spring.servlet.multipart.max-file-size}") DataSize maxFileSize) {
        this.service = service;
        this.maxFileSize = maxFileSize;
    }

    record Catalog(List<Category> categories, long maxFileBytes) {}

    @GetMapping("/categories")
    Catalog categories(@RequestParam(defaultValue = "") String q) {
        return new Catalog(service.categories(q), maxFileSize.toBytes());
    }
}

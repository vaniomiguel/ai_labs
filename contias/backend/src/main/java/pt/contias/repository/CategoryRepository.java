package pt.contias.repository;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.contias.dto.Category;

@Repository
public class CategoryRepository {
    private final JdbcClient db;

    CategoryRepository(JdbcClient db) {
        this.db = db;
    }

    public List<Category> categories() {
        return db.sql("select code, label, parent from category order by code").query(Category.class).list();
    }
}

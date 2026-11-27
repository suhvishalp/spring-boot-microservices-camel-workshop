package com.shopcentral.catalog.product.infrastructure;

import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.product.domain.Category;
import com.shopcentral.catalog.product.domain.CategoryRepository;
import com.shopcentral.shared.infrastructure.SeedFile;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Repository;

@Repository
public final class InMemoryCategoryRepository implements CategoryRepository {

    private final List<Category> categories;

    public InMemoryCategoryRepository(JsonMapper json) {
        this.categories = SeedFile.read(json, "categories.json", Category.class);
    }

    @Override
    public List<Category> findAll() {
        return categories;
    }

    @Override
    public Optional<Category> findByKey(String key) {
        return categories.stream().filter(category -> category.key().equals(key)).findFirst();
    }
}

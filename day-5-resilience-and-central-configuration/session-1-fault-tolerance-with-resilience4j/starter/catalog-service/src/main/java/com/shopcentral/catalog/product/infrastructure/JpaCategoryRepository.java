package com.shopcentral.catalog.product.infrastructure;

import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.product.domain.Category;
import com.shopcentral.catalog.product.domain.CategoryRepository;
import org.springframework.stereotype.Repository;

@Repository
public class JpaCategoryRepository implements CategoryRepository {

    private final CategoryJpaRepository jpa;

    public JpaCategoryRepository(CategoryJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<Category> findAll() {
        return jpa.findAllByOrderByIdAsc().stream().map(JpaCategoryRepository::toDomain).toList();
    }

    @Override
    public Optional<Category> findByKey(String key) {
        return jpa.findByCategoryKey(key).map(JpaCategoryRepository::toDomain);
    }

    private static Category toDomain(CategoryEntity entity) {
        return new Category(entity.getCategoryKey(), entity.getName(), entity.getParentKey());
    }
}

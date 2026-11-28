package com.shopcentral.catalog.product.infrastructure;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductQuery;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.product.domain.ProductSummary;
import com.shopcentral.catalog.product.domain.Variant;
import com.shopcentral.shared.domain.PageResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * The domain's {@link ProductRepository}, kept by JPA. It is the adapter between the two models: entities and
 * Spring Data on this side, the domain's records on the other. Nothing outside {@code infrastructure} sees an
 * entity or a {@code Pageable}.
 *
 * <p>Every method runs in a transaction, so that a product's variants (loaded lazily) can still be read while
 * the entity is turned into a domain object.
 */
@Repository
@Transactional
public class JpaProductRepository implements ProductRepository {

    private final ProductJpaRepository jpa;

    private final CategoryJpaRepository categories;

    public JpaProductRepository(ProductJpaRepository jpa, CategoryJpaRepository categories) {
        this.jpa = jpa;
        this.categories = categories;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<Product> find(ProductQuery query) {
        Set<String> keys = query.categoryKeys();
        Page<ProductEntity> page = jpa.search(query.status(), keys.isEmpty(), keys.isEmpty() ? Set.of("-") : keys,
                query.text(), PageRequest.of(query.page(), query.size(), Sort.by("id")));
        // Without these two lines, toDomain reads the variants and the categories of each product with a statement
        // of its own: 1 for the page and 2 for every product on it (the "N+1 problem"). With them the page costs
        // the same number of statements whether it holds two products or a hundred.
        if (!page.isEmpty()) {
            jpa.fetchVariantsOf(page.getContent());
            jpa.fetchCategoriesOf(page.getContent());
        }
        List<Product> products = page.getContent().stream().map(JpaProductRepository::toDomain).toList();
        return PageResult.of(products, query.page(), query.size(), page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductSummary> findSummaries(ProductStatus status) {
        return jpa.findSummariesByStatusOrderByNameAsc(status).stream()
                .map(view -> new ProductSummary(view.getProductKey(), view.getName(), view.getBrand()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countByStatus(ProductStatus status) {
        return jpa.countByStatus(status);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Product> findByKey(String key) {
        return jpa.findByProductKey(key).map(JpaProductRepository::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Product> findBySku(String sku) {
        return jpa.findBySku(sku).map(JpaProductRepository::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByKey(String key) {
        return jpa.existsByProductKey(key);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsBySku(String sku) {
        return jpa.existsBySku(sku);
    }

    /** Inserts the product or brings the stored one in line with it, variants included. */
    @Override
    public void save(Product product) {
        ProductEntity entity = jpa.findByProductKey(product.key()).orElse(null);
        if (entity == null) {
            entity = new ProductEntity(product.key(), product.name(), product.description(), product.brand(),
                    product.categoryKey(), product.status());
        } else {
            entity.change(product.name(), product.description(), product.brand(), product.categoryKey(),
                    product.status());
        }
        entity.listIn(categories.findByCategoryKeyIn(product.categoryKeys()));
        syncVariants(entity, product.variants());
        jpa.save(entity);
    }

    @Override
    public void deleteByKey(String key) {
        jpa.findByProductKey(key).ifPresent(jpa::delete);
    }

    private static void syncVariants(ProductEntity entity, List<Variant> wanted) {
        // Gone from the product: taken out of the list, and orphan removal deletes the row.
        List<VariantEntity> gone = entity.getVariants().stream()
                .filter(existing -> wanted.stream().noneMatch(variant -> variant.sku().equals(existing.getSku())))
                .toList();
        gone.forEach(entity::removeVariant);
        for (Variant variant : wanted) {
            Optional<VariantEntity> existing = entity.getVariants().stream()
                    .filter(candidate -> candidate.getSku().equals(variant.sku())).findFirst();
            if (existing.isPresent()) {
                existing.get().rename(variant.name());
            } else {
                entity.addVariant(variant.sku(), variant.name());     // new: the cascade inserts the row
            }
        }
    }

    private static Product toDomain(ProductEntity entity) {
        return new Product(entity.getProductKey(), entity.getName(), entity.getDescription(), entity.getBrand(),
                entity.getCategoryKey(), entity.getStatus(),
                entity.getVariants().stream().map(v -> new Variant(v.getSku(), v.getName())).toList(),
                entity.getCategories().stream().map(CategoryEntity::getCategoryKey)
                        .collect(Collectors.toCollection(java.util.TreeSet::new)));
    }
}

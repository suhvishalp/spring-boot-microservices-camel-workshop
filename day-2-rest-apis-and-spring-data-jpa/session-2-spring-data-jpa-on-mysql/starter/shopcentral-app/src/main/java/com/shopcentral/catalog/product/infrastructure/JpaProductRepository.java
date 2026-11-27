package com.shopcentral.catalog.product.infrastructure;

import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductQuery;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.product.domain.ProductSummary;
import com.shopcentral.catalog.product.domain.Variant;
import com.shopcentral.shared.domain.PageResult;

/**
 * The domain's {@link ProductRepository}, kept by JPA. It is the adapter between the two models: entities and
 * Spring Data on this side, the domain's records on the other. Nothing outside {@code infrastructure} sees an
 * entity or a {@code Pageable}.
 *
 * <p>Every method runs in a transaction, so that a product's variants (loaded lazily) can still be read while
 * the entity is turned into a domain object.
 */
// TODO(lab-4.2): make this adapter a bean with @Repository, and every method transactional with @Transactional
public class JpaProductRepository implements ProductRepository {

    private final ProductJpaRepository jpa;

    public JpaProductRepository(ProductJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public PageResult<Product> find(ProductQuery query) {
        // TODO(lab-4.3): one page from jpa.search(...), mapped to a PageResult of domain products
        throw new UnsupportedOperationException("TODO(lab-4.3)");
    }

    @Override
    public List<ProductSummary> findSummaries(ProductStatus status) {
        // TODO(lab-4.4): the projection, mapped to the domain's ProductSummary
        throw new UnsupportedOperationException("TODO(lab-4.4)");
    }

    @Override
    public Optional<Product> findByKey(String key) {
        // TODO(lab-4.5)
        throw new UnsupportedOperationException("TODO(lab-4.5)");
    }

    @Override
    public Optional<Product> findBySku(String sku) {
        // TODO(lab-5.5): through jpa.findBySku
        return Optional.empty();
    }

    @Override
    public boolean existsByKey(String key) {
        // TODO(lab-4.5)
        throw new UnsupportedOperationException("TODO(lab-4.5)");
    }

    @Override
    public boolean existsBySku(String sku) {
        // TODO(lab-5.5): through jpa.existsBySku
        return false;
    }

    /** Inserts the product or brings the stored one in line with it, variants included. */
    @Override
    public void save(Product product) {
        // TODO(lab-4.6): find the entity by key; create it or change it; syncVariants; jpa.save
        throw new UnsupportedOperationException("TODO(lab-4.6)");
    }

    @Override
    public void deleteByKey(String key) {
        // TODO(lab-4.5)
        throw new UnsupportedOperationException("TODO(lab-4.5)");
    }

    // Pre-built: the two directions of the mapping that have nothing to do with queries.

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
                entity.getVariants().stream().map(v -> new Variant(v.getSku(), v.getName())).toList());
    }
}

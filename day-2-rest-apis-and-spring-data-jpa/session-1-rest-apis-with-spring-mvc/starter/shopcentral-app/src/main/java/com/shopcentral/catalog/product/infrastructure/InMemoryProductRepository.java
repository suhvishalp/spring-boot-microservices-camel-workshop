package com.shopcentral.catalog.product.infrastructure;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductQuery;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.shared.domain.PageResult;
import com.shopcentral.shared.infrastructure.SeedFile;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Repository;

/**
 * The products, in a map. It is created empty; the container calls {@link #load()} after the constructor and
 * before it hands this bean to any other.
 */
@Repository
public class InMemoryProductRepository implements ProductRepository {

    private static final Logger log = LoggerFactory.getLogger(InMemoryProductRepository.class);

    private final JsonMapper json;
    private final Map<String, Product> products = Collections.synchronizedMap(new LinkedHashMap<>());

    public InMemoryProductRepository(JsonMapper json) {
        this.json = json;
    }

    @PostConstruct
    public void load() {
        SeedFile.read(json, "products.json", Product.class).forEach(this::save);
        log.info("Loaded {} products from seed/products.json", products.size());
    }

    @Override
    public PageResult<Product> find(ProductQuery query) {
        List<Product> matching = all().stream().filter(query::matches).toList();
        List<Product> onPage = matching.stream()
                .skip((long) query.page() * query.size()).limit(query.size()).toList();
        return PageResult.of(onPage, query.page(), query.size(), matching.size());
    }

    private List<Product> all() {
        synchronized (products) {
            return List.copyOf(products.values());
        }
    }

    @Override
    public Optional<Product> findByKey(String key) {
        return Optional.ofNullable(products.get(key));
    }

    @Override
    public Optional<Product> findBySku(String sku) {
        return all().stream().filter(product -> product.variant(sku).isPresent()).findFirst();
    }

    @Override
    public boolean existsByKey(String key) {
        return products.containsKey(key);
    }

    @Override
    public void save(Product product) {
        products.put(product.key(), product);
    }

    @Override
    public void deleteByKey(String key) {
        products.remove(key);
    }
}

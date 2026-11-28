package com.shopcentral.catalog.product.domain;

import java.util.List;
import java.util.Optional;

public interface CategoryRepository {

    List<Category> findAll();

    Optional<Category> findByKey(String key);
}

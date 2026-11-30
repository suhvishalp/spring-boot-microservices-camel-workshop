package com.shopcentral.catalog.product.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryJpaRepository extends JpaRepository<CategoryEntity, Long> {

    List<CategoryEntity> findAllByOrderByIdAsc();

    Optional<CategoryEntity> findByCategoryKey(String categoryKey);

    List<CategoryEntity> findByCategoryKeyIn(Collection<String> categoryKeys);
}

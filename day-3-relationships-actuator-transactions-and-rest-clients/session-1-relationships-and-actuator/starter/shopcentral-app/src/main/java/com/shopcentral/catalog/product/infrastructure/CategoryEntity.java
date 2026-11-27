package com.shopcentral.catalog.product.infrastructure;

import java.util.LinkedHashSet;
import java.util.Set;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/** A row of {@code categories}. Read-only in this application: categories come from the migrations. */
@Entity
@Table(name = "categories")
public class CategoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "category_key", nullable = false, unique = true, updatable = false, length = 64)
    private String categoryKey;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "parent_key", length = 64)
    private String parentKey;

    // TODO(lab-1.4): the products listed in this category: the inverse side, @ManyToMany with mappedBy.
    //  Until then the field is not mapped (@Transient) and stays empty.
    @Transient
    private Set<ProductEntity> products = new LinkedHashSet<>();

    protected CategoryEntity() {
    }

    public Long getId() {
        return id;
    }

    public String getCategoryKey() {
        return categoryKey;
    }

    public String getName() {
        return name;
    }

    public Set<ProductEntity> getProducts() {
        return products;
    }

    public String getParentKey() {
        return parentKey;
    }
}

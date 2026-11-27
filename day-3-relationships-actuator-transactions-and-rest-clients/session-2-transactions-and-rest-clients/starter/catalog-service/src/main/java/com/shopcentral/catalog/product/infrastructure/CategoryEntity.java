package com.shopcentral.catalog.product.infrastructure;

import java.util.LinkedHashSet;
import java.util.Set;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;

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

    /**
     * The inverse side of {@link ProductEntity#getCategories()}: {@code mappedBy} names the field over there that
     * owns the join table. Reading this set works; adding a product to it writes nothing.
     */
    @ManyToMany(mappedBy = "categories")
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

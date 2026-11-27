package com.shopcentral.catalog.product.infrastructure;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.shopcentral.catalog.product.domain.ProductStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * A row of {@code products}. This is the persistence model: it lives in {@code infrastructure}, and the
 * {@code Product} record of the domain knows nothing about it.
 *
 * <p>JPA needs a no-argument constructor and fields it can set; that is why this is a class and not a record.
 */
@Entity
@Table(name = "products")
public class ProductEntity {

    /** The primary key: a number the database hands out ({@code AUTO_INCREMENT}). Nobody outside sees it. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The business key, the one in URIs. {@code key} alone is a reserved word in MySQL. */
    @Column(name = "product_key", nullable = false, unique = true, updatable = false, length = 64)
    private String productKey;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false, length = 80)
    private String brand;

    @Column(name = "category_key", nullable = false, length = 64)
    private String categoryKey;

    /** Stored as the constant's name ({@code PUBLISHED}), not its position: positions change when one is added. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ProductStatus status;

    @Embedded
    private AuditStamp audit = new AuditStamp();

    /**
     * The other side of {@link VariantEntity#getProduct()}. {@code mappedBy} says the foreign key is over there,
     * in {@code variants.product_id}; this list is a view of it. Saving or deleting a product does the same to
     * its variants (cascade), and a variant taken out of the list is deleted (orphan removal).
     */
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<VariantEntity> variants = new ArrayList<>();

    // TODO(lab-1.2): the categories the product is listed in: @ManyToMany with @JoinTable, the owning side.
    //  Until then the field is not mapped (@Transient) and stays empty.
    @Transient
    private Set<CategoryEntity> categories = new LinkedHashSet<>();

    protected ProductEntity() {
    }

    public ProductEntity(String productKey, String name, String description, String brand, String categoryKey,
                         ProductStatus status) {
        this.productKey = productKey;
        change(name, description, brand, categoryKey, status);
    }

    public void change(String name, String description, String brand, String categoryKey, ProductStatus status) {
        this.name = name;
        this.description = description;
        this.brand = brand;
        this.categoryKey = categoryKey;
        this.status = status;
    }

    /** Adds a variant and sets both sides of the relationship: the list here, the product there. */
    public VariantEntity addVariant(String sku, String name) {
        VariantEntity variant = new VariantEntity(this, sku, name);
        variants.add(variant);
        return variant;
    }

    public void removeVariant(VariantEntity variant) {
        variants.remove(variant);
    }

    /** Lists the product in exactly these categories: rows of the join table are inserted and deleted to fit. */
    public void listIn(Collection<CategoryEntity> wanted) {
        // TODO(lab-1.3): make the set equal to "wanted" without replacing the set
    }

    @PrePersist
    @PreUpdate
    void stamp() {
        audit.touch(Instant.now());
    }

    public Long getId() {
        return id;
    }

    public String getProductKey() {
        return productKey;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getBrand() {
        return brand;
    }

    public String getCategoryKey() {
        return categoryKey;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public AuditStamp getAudit() {
        return audit;
    }

    public Set<CategoryEntity> getCategories() {
        return categories;
    }

    public List<VariantEntity> getVariants() {
        return variants;
    }
}

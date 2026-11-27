package com.shopcentral.catalog.product.infrastructure;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.product.domain.ProductStatus;
import jakarta.persistence.Transient;

/**
 * A row of {@code products}. This is the persistence model: it lives in {@code infrastructure}, and the
 * {@code Product} record of the domain knows nothing about it.
 *
 * <p>JPA needs a no-argument constructor and fields it can set; that is why this is a class and not a record.
 */
// TODO(lab-1.2): make this class an entity of the table products
public class ProductEntity {

    // TODO(lab-1.3): the primary key, a number the database hands out (AUTO_INCREMENT)
    private Long id;

    // TODO(lab-1.4): one @Column for each of the next five fields
    /** The business key, the one in URIs. {@code key} alone is a reserved word in MySQL. */
    private String productKey;

    private String name;

    private String description;

    private String brand;

    private String categoryKey;

    // TODO(lab-1.5): stored as the constant's name, in a column of 16 characters
    private ProductStatus status;

    // TODO(lab-1.6): embedded: its two columns are columns of products
    private AuditStamp audit = new AuditStamp();

    // TODO(lab-5.3): replace @Transient with the relationship to the variants
    @Transient
    private List<VariantEntity> variants = new ArrayList<>();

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

    // TODO(lab-1.7): a method stamp() that JPA calls before every INSERT and UPDATE of this row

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

    public List<VariantEntity> getVariants() {
        return variants;
    }
}

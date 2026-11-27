package com.shopcentral.catalog.product.infrastructure;

/** A row of {@code variants}: one SKU of a product. */
// TODO(lab-5.1): make this class an entity of the table variants, with a generated id and two mapped columns
public class VariantEntity {

    private Long id;

    // TODO(lab-5.2): many variants, one product: the foreign key variants.product_id, loaded lazily
    private ProductEntity product;

    private String sku;

    private String name;

    protected VariantEntity() {
    }

    VariantEntity(ProductEntity product, String sku, String name) {
        this.product = product;
        this.sku = sku;
        this.name = name;
    }

    public void rename(String name) {
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public ProductEntity getProduct() {
        return product;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }
}

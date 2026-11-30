package com.shopcentral.catalog.feed.infrastructure;

import java.util.List;

import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;

/**
 * The second supplier's feed, as that supplier writes it ({@code feeds/harbourline.xml}): XML, products with
 * their variants inside, and names of its own ({@code code}, {@code title}, {@code label}).
 *
 * <pre>
 * &lt;catalogue supplier="harbourline"&gt;
 *   &lt;product code="cast-iron-pan" title="Cast Iron Pan" brand="Harbourline" category="kitchen"&gt;
 *     &lt;variant sku="PAN-24" label="24 cm"/&gt;
 *   &lt;/product&gt;
 * &lt;/catalogue&gt;
 * </pre>
 *
 * These records are that file as Java beans and nothing more: Camel's XML data format (Jackson, as for JSON)
 * fills them, and {@link FeedTranslator} turns them into the importer's model. The annotations are Jackson 2's
 * ({@code com.fasterxml.jackson}), the library of Camel's data formats.
 */
@JacksonXmlRootElement(localName = "catalogue")
public record HarbourlineCatalogue(
        @JacksonXmlProperty(isAttribute = true) String supplier,
        // The <product> elements follow each other directly; there is no <products> around them.
        @JacksonXmlElementWrapper(useWrapping = false) @JacksonXmlProperty(localName = "product")
        List<Product> products) {

    public record Product(
            @JacksonXmlProperty(isAttribute = true) String code,
            @JacksonXmlProperty(isAttribute = true) String title,
            @JacksonXmlProperty(isAttribute = true) String brand,
            @JacksonXmlProperty(isAttribute = true) String category,
            @JacksonXmlElementWrapper(useWrapping = false) @JacksonXmlProperty(localName = "variant")
            List<Variant> variants) {
    }

    public record Variant(
            @JacksonXmlProperty(isAttribute = true) String sku,
            @JacksonXmlProperty(isAttribute = true) String label) {
    }
}

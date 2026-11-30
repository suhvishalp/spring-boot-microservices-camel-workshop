package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.domain.SupplierFeed;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.FeedTranslator;
import com.shopcentral.catalog.feed.infrastructure.HarbourlineCatalogue;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D7-S1 Lab 4 · Unmarshalling JSON and XML into Java beans, and transforming after unmarshalling. The first
 * four tests unmarshal the sample files of {@code feeds/} in two small routes of the test's own (added to the
 * application's CamelContext, removed afterwards); the last two drop an XML feed into the inbox.
 */
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class UnmarshallingTest {

    static final Path FEEDS = Path.of("../feeds");

    @Autowired
    CamelContext camel;
    @Autowired
    ProducerTemplate template;
    @Autowired
    ProductRepository products;
    final String unique = FeedFolders.unique();
    final List<String> created = new ArrayList<>();

    @BeforeEach
    void twoRoutesThatOnlyUnmarshal() throws Exception {
        camel.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:json-" + unique).routeId("json-" + unique)
                        .unmarshal().json(JsonLibrary.Jackson, SupplierFeed.class);
                from("direct:xml-" + unique).routeId("xml-" + unique)
                        .unmarshal().jacksonXml(HarbourlineCatalogue.class);
            }
        });
    }

    @AfterEach
    void removeThemAndTheTestProducts() throws Exception {
        for (String route : List.of("json-" + unique, "xml-" + unique)) {
            camel.getRouteController().stopRoute(route);
            camel.removeRoute(route);
        }
        created.forEach(products::deleteByKey);
    }

    @Test
    void aJsonFeedBecomesTheImportersModelDirectly() throws Exception {
        SupplierFeed feed = template.requestBody("direct:json-" + unique,
                Files.readString(FEEDS.resolve("northfield.json")), SupplierFeed.class);

        assertThat(feed.supplier()).isEqualTo("northfield");
        assertThat(feed.items()).hasSize(5).contains(
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-L", "Size L"));
    }

    @Test
    void anXmlFeedBecomesBeansInTheSuppliersOwnShape() throws Exception {
        HarbourlineCatalogue catalogue = template.requestBody("direct:xml-" + unique,
                Files.readString(FEEDS.resolve("harbourline.xml")), HarbourlineCatalogue.class);

        assertThat(catalogue.supplier()).isEqualTo("harbourline");
        assertThat(catalogue.products()).hasSize(4);
        HarbourlineCatalogue.Product pan = catalogue.products().get(0);
        assertThat(pan.code()).isEqualTo("cast-iron-pan");
        assertThat(pan.category()).isEqualTo("kitchen");
        assertThat(pan.variants()).containsExactly(new HarbourlineCatalogue.Variant("PAN-24", "24 cm"),
                new HarbourlineCatalogue.Variant("PAN-28", "28 cm"));
    }

    /** The transformation after unmarshalling: products with variants inside become one line per variant. */
    @Test
    void theTranslatorTurnsTheSuppliersShapeIntoOurs() throws Exception {
        HarbourlineCatalogue catalogue = template.requestBody("direct:xml-" + unique,
                Files.readString(FEEDS.resolve("harbourline.xml")), HarbourlineCatalogue.class);

        SupplierFeed feed = new FeedTranslator().fromHarbourline(catalogue);

        assertThat(feed.supplier()).isEqualTo("harbourline");
        assertThat(feed.items()).hasSize(5).startsWith(
                new SupplierFeedItem("cast-iron-pan", "Cast Iron Pan", "Harbourline", "kitchen", "PAN-24", "24 cm"),
                new SupplierFeedItem("cast-iron-pan", "Cast Iron Pan", "Harbourline", "kitchen", "PAN-28", "28 cm"));
    }

    @Test
    void whatCannotBeUnmarshalledIsAnExceptionInTheRoute() throws Exception {
        String cutOff = Files.readString(FEEDS.resolve("broken.json"));

        try {
            template.requestBody("direct:json-" + unique, cutOff);
            assertThat(false).as("the cut-off file was unmarshalled").isTrue();
        } catch (CamelExecutionException failure) {
            assertThat(failure.getCause()).hasMessageContaining("Unexpected end-of-input");
        }
    }

    @Disabled("enable in Lab 2")
    @Test
    void anXmlFileInTheInboxIsUnmarshalledTranslatedAndImported(CapturedOutput output) {
        String file = "harbourline-" + unique + ".xml";

        FeedFolders.drop(file, """
                <catalogue supplier="harbourline">
                  <product code="%s" title="Feed Test Kettle" brand="Harbourline" category="kitchen">
                    <variant sku="KETTLE-S-%s" label="1 litre"/>
                    <variant sku="KETTLE-L-%s" label="2 litres"/>
                  </product>
                </catalogue>""".formatted(product("kettle"), unique, unique));
        FeedFolders.awaitDone(file);

        Product kettle = products.findByKey(product("kettle")).orElseThrow();
        assertThat(kettle.name()).isEqualTo("Feed Test Kettle");
        assertThat(kettle.categoryKey()).isEqualTo("kitchen");
        assertThat(kettle.variants()).extracting("sku", "name").containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple("KETTLE-S-" + unique, "1 litre"),
                org.assertj.core.groups.Tuple.tuple("KETTLE-L-" + unique, "2 litres"));
        assertThat(output.getOut()).contains("Feed file " + file + " from harbourline: 2 item(s) routed");
    }

    /** A bad item is the importer's business, not the route's: it is in the report and the file is done. */
    @Disabled("enable in Lab 4")
    @Test
    void anItemTheImporterRejectsDoesNotFailTheFile(CapturedOutput output) {
        String file = "seaside-" + unique + ".xml";

        // A supplier without an agreement: the route lets every category pass, and the importer has no "garden".
        FeedFolders.drop(file, """
                <catalogue supplier="seaside">
                  <product code="%s" title="Feed Test Heater" brand="Seaside" category="garden">
                    <variant sku="HEATER-%s" label="Steel"/>
                  </product>
                </catalogue>""".formatted(product("heater"), unique));
        FeedFolders.awaitDone(file);

        assertThat(products.existsByKey(product("heater"))).isFalse();
        assertThat(output.getOut()).contains("Item HEATER-" + unique + " of seaside imported: 0 created, 0 updated, "
                + "0 unchanged, 1 rejected");
    }

    private String product(String name) {
        String key = "feedtest-" + name + "-" + unique;
        if (!created.contains(key)) {
            created.add(key);
        }
        return key;
    }
}

package com.shopcentral;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedFile;
import com.shopcentral.catalog.product.api.ProductRoutes;
import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.CategoryRepository;
import com.shopcentral.catalog.product.infrastructure.InMemoryCategoryRepository;
import com.shopcentral.catalog.product.infrastructure.InMemoryProductRepository;
import com.shopcentral.catalog.store.api.StoreRoutes;
import com.shopcentral.catalog.store.application.StoreService;
import com.shopcentral.catalog.store.infrastructure.InMemoryStoreRepository;
import com.shopcentral.order.order.api.OrderRoutes;
import com.shopcentral.order.order.application.OrderService;
import com.shopcentral.order.order.infrastructure.InMemoryOrderRepository;
import com.shopcentral.order.order.infrastructure.LoggingOrderEventPublisher;
import com.shopcentral.order.order.infrastructure.OutboxOrderEventPublisher;
import com.shopcentral.pricing.discount.api.PricingRoutes;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteCalculator;
import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.PromotionRule;
import com.shopcentral.pricing.discount.infrastructure.PromotionSeed;
import com.shopcentral.pricing.price.infrastructure.InMemoryPriceRepository;
import com.shopcentral.shared.config.AppConfig;
import com.shopcentral.shared.http.HttpApi;
import tools.jackson.databind.json.JsonMapper;

/**
 * ShopCentral, and its composition root: the one place where every object of the application is created and
 * handed to the objects that need it. Nothing here is a framework; it is all {@code new}, in the right order.
 *
 * <p>Run it: {@code ./mvnw -q compile exec:java}
 */
public final class ShopCentralApplication {

    private ShopCentralApplication() {
    }

    public static void main(String[] args) {
        HttpApi api = start(AppConfig.load());
        Runtime.getRuntime().addShutdownHook(new Thread(api::stop, "shutdown"));
    }

    // TODO(lab-2.5): replace the body of start(...) by an AnnotationConfigApplicationContext, and return it
    /** Builds the application, starts it and returns the running HTTP layer; {@code stop()} ends it. */
    public static HttpApi start(AppConfig config) {
        // What everything else needs.
        JsonMapper json = JsonMapper.builder().build();
        Clock clock = Clock.systemUTC();

        // Catalogue: adapters first, then the use cases that are given them.
        InMemoryStoreRepository storeRepository = new InMemoryStoreRepository(json);
        CategoryRepository categoryRepository = new InMemoryCategoryRepository(json);
        InMemoryProductRepository productRepository = new InMemoryProductRepository(json);
        productRepository.load();                                   // must happen before anyone reads a product
        StoreService storeService = new StoreService(storeRepository);
        ProductService productService = new ProductService(productRepository, categoryRepository);
        SupplierFeedImporter feedImporter = new SupplierFeedImporter(productRepository, categoryRepository);

        // Pricing: the discount chain is this list, and its order is the order of the chain.
        List<DiscountRule> discountChain = List.of(
                new PromotionRule(PromotionSeed.load(json)),
                new BulkQuantityRule(
                        config.getInt("shopcentral.pricing.bulk.minimum-quantity"),
                        config.getInt("shopcentral.pricing.bulk.percent")),
                new BasketThresholdRule(
                        Map.of("INR", config.getLong("shopcentral.pricing.basket.minimum.INR"),
                                "GBP", config.getLong("shopcentral.pricing.basket.minimum.GBP")),
                        config.getInt("shopcentral.pricing.basket.percent")));
        PricingService pricingService = new PricingService(
                new InMemoryPriceRepository(json),
                discountChain,
                QuoteCalculator::new);                              // a calculator remembers: a new one per quote

        // Orders: the outbox publisher keeps each event, then hands it to the logging publisher.
        OutboxOrderEventPublisher orderEvents = new OutboxOrderEventPublisher(new LoggingOrderEventPublisher());
        OrderService orderService = new OrderService(storeService, productService, pricingService,
                new InMemoryOrderRepository(), orderEvents, orderEvents, clock);

        // HTTP: every group of routes registers itself, then the port is opened.
        HttpApi api = new HttpApi(config.getInt("server.port"), json);
        new StoreRoutes(storeService).register(api);
        new ProductRoutes(productService).register(api);
        new PricingRoutes(pricingService).register(api);
        new OrderRoutes(orderService).register(api);

        // A supplier feed named in the configuration is imported once, before the first request.
        String feedFile = config.get("shopcentral.feed.file");
        if (!feedFile.isBlank()) {
            new SupplierFeedFile(json, feedImporter, config).importFile(Path.of(feedFile));
        }

        api.start();
        return api;
    }
}

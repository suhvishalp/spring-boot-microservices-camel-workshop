package com.shopcentral;

import java.time.Clock;
import java.util.List;

import com.shopcentral.catalog.product.infrastructure.InMemoryProductRepository;
import com.shopcentral.order.order.infrastructure.LoggingOrderEventPublisher;
import com.shopcentral.order.order.infrastructure.OutboxOrderEventPublisher;
import com.shopcentral.shared.config.AppConfig;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.http.Routes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * The description of the application, for the Spring container: where to look for components, and factory methods
 * for the objects that scanning cannot make.
 */
// TODO(lab-2.1): make this class a @Configuration that scans its package with @ComponentScan
//                (the imports you will need today are already in this file)
public class ShopCentralConfiguration {

    // TODO(lab-2.2): three @Bean methods: jsonMapper(), clock() and httpApi(AppConfig, JsonMapper, List<Routes>)

    // Parked here until Lab 5, which deletes this method again.
    // TODO(lab-2.3): @Bean(initMethod = "load")
    InMemoryProductRepository productRepository(JsonMapper json) {
        return new InMemoryProductRepository(json);
    }

    // Parked here until Lab 3, which deletes this method again.
    // TODO(lab-2.3): @Bean
    OutboxOrderEventPublisher orderEvents() {
        return new OutboxOrderEventPublisher(new LoggingOrderEventPublisher());
    }
}

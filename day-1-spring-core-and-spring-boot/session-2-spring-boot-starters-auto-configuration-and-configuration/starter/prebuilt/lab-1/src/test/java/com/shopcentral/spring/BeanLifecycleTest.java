package com.shopcentral.spring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.ShopCentralApplication;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.infrastructure.BeanInitializationLogger;
import com.shopcentral.testing.ShopCentralTest;
import com.shopcentral.testing.Slices;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** D1-S1 Lab 5 · the bean lifecycle: callbacks, post-processors and what runs when. */
@ShopCentralTest
class BeanLifecycleTest {

    @Autowired
    ApplicationContext context;

    static final List<String> EVENTS = new ArrayList<>();

    /** A bean that notes every moment of its life. */
    static class Probe implements SmartLifecycle {
        private boolean running;

        Probe() {
            EVENTS.add("constructor");
        }

        @PostConstruct
        void init() {
            EVENTS.add("@PostConstruct");
        }

        @Override
        public void start() {
            EVENTS.add("start");
            running = true;
        }

        @Override
        public void stop() {
            EVENTS.add("stop");
            running = false;
        }

        @Override
        public boolean isRunning() {
            return running;
        }

        @PreDestroy
        void destroy() {
            EVENTS.add("@PreDestroy");
        }
    }

    /** A post-processor that notes when it is shown the probe. */
    static class Watcher implements BeanPostProcessor {
        @Override
        public Object postProcessBeforeInitialization(Object bean, String beanName) {
            if (bean instanceof Probe) {
                EVENTS.add("post-processor before initialisation");
            }
            return bean;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof Probe) {
                EVENTS.add("post-processor after initialisation");
            }
            return bean;
        }
    }

    @Test
    void theCallbacksOfOneBeanRunInAFixedOrder() {
        EVENTS.clear();
        AnnotationConfigApplicationContext small = new AnnotationConfigApplicationContext(Watcher.class, Probe.class);
        assertThat(EVENTS).containsExactly("constructor", "post-processor before initialisation",
                "@PostConstruct", "post-processor after initialisation", "start");

        small.close();
        assertThat(EVENTS).endsWith("stop", "@PreDestroy");
    }

    @Test
    void aBeanIsInitialisedBeforeTheBeansThatDependOnIt() {
        List<String> order = context.getBean(BeanInitializationLogger.class).initialised();

        // The repository's @PostConstruct loaded the seed before the service was even created.
        assertThat(order.indexOf("inMemoryProductRepository")).isLessThan(order.indexOf("productService"));
        assertThat(order.indexOf("productService")).isLessThan(order.indexOf("orderService"));
        assertThat(order.indexOf("loggingOrderEventPublisher"))
                .isLessThan(order.indexOf("outboxOrderEventPublisher"));
    }

    @Test
    void theFeedFileIsImportedAtStartUpAfterTheSeedWasLoaded() {
        Slices.catalogFeed().withPropertyValues("shopcentral.feed.file=feeds/northfield.json").run(started -> {
            ProductRepository products = started.getBean(ProductRepository.class);

            assertThat(products.findAll()).hasSize(11);
            assertThat(products.findByKey("linen-shirt").orElseThrow().variants()).hasSize(3);
        });
    }

    @Test
    void thePortIsOpenWhileTheContainerRunsAndClosedWhenItCloses() {
        ConfigurableApplicationContext second = new SpringApplicationBuilder(ShopCentralApplication.class)
                .properties("server.port=0").run();
        HttpApi api = second.getBean(HttpApi.class);
        assertThat(api.isRunning()).isTrue();
        assertThat(api.port()).isPositive();

        second.close();

        assertThat(api.isRunning()).isFalse();
    }
}

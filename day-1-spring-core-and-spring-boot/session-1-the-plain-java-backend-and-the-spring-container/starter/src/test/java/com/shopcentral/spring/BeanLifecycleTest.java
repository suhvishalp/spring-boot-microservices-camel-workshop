package com.shopcentral.spring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.order.order.domain.OrderEventLog;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.infrastructure.BeanInitializationLogger;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** D1-S1 Lab 5 · the bean lifecycle: callbacks, post-processors and what runs when. */
@Disabled("enable in Lab 5")
class BeanLifecycleTest {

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
        try (AnnotationConfigApplicationContext context = TestContext.start()) {
            List<String> order = context.getBean(BeanInitializationLogger.class).initialised();

            // The repository's @PostConstruct loaded the seed before the service was even created.
            assertThat(order.indexOf("inMemoryProductRepository")).isLessThan(order.indexOf("productService"));
            assertThat(order.indexOf("productService")).isLessThan(order.indexOf("orderService"));
            assertThat(order.indexOf("loggingOrderEventPublisher"))
                    .isLessThan(order.indexOf("outboxOrderEventPublisher"));
            assertThat(context.getBean(ProductService.class).list(null)).hasSize(10);
        }
    }

    @Test
    void theFeedFileIsImportedAtStartUpAfterTheSeedWasLoaded() {
        try (AnnotationConfigApplicationContext context =
                     TestContext.start("shopcentral.feed.file", "feeds/northfield.json")) {
            ProductService products = context.getBean(ProductService.class);

            assertThat(products.list(null)).hasSize(11);
            assertThat(products.get("linen-shirt").variants()).hasSize(3);
        }
    }

    @Test
    void thePortIsOpenWhileTheContainerRunsAndClosedWhenItCloses() {
        AnnotationConfigApplicationContext context = TestContext.start();
        HttpApi api = context.getBean(HttpApi.class);
        OrderEventLog log = context.getBean(OrderEventLog.class);
        assertThat(api.isRunning()).isTrue();
        assertThat(api.port()).isPositive();

        context.close();

        assertThat(api.isRunning()).isFalse();
        assertThat(log.published()).isEmpty();
    }
}

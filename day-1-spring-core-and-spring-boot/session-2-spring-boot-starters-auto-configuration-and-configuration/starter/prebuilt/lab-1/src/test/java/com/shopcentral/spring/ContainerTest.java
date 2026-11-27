package com.shopcentral.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;

import com.shopcentral.ShopCentralConfiguration;
import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.store.application.StoreService;
import com.shopcentral.catalog.store.domain.StoreRepository;
import com.shopcentral.catalog.store.infrastructure.InMemoryStoreRepository;
import com.shopcentral.order.order.application.OrderService;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.UnsatisfiedDependencyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** D1-S1 Lab 2 · the container: {@code ApplicationContext}, {@code @Configuration} and {@code @Bean}, scanning. */
@ShopCentralTest
class ContainerTest {

    @Autowired
    ApplicationContext context;

    @Test
    void theContainerBuildsWhatTheCompositionRootBuilt() {
        assertThat(context.getBean(StoreService.class)).isNotNull();
        assertThat(context.getBean(ProductService.class).list(null)).hasSize(10);
        assertThat(context.getBean(OrderService.class)).isNotNull();
        assertThat(context.getBean(HttpApi.class).routes()).contains("GET /api/stores", "POST /api/orders");
    }

    @Test
    void aScannedClassIsABeanNamedAfterItsClass() {
        assertThat(context.getBeanNamesForType(StoreService.class)).containsExactly("storeService");
        // Asked for by the interface, the answer is the one class that implements it.
        assertThat(context.getBean(StoreRepository.class)).isInstanceOf(InMemoryStoreRepository.class);
    }

    @Test
    void aBeanMethodMakesABeanNamedAfterTheMethod() {
        assertThat(context.getBeanNamesForType(Clock.class)).containsExactly("clock");
        assertThat(context.getBeanNamesForType(HttpApi.class)).containsExactly("httpApi");
        // The configuration class is a bean too.
        assertThat(context.getBean(ShopCentralConfiguration.class)).isNotNull();
    }

    @Test
    void askingTwiceGivesTheSameObject() {
        assertThat(context.getBean(OrderService.class)).isSameAs(context.getBean(OrderService.class));
        assertThat(context.getBean("clock")).isSameAs(context.getBean(Clock.class));
    }

    @Test
    void aContainerThatCannotSatisfyADependencyDoesNotStart() {
        // StoreService needs a StoreRepository, and this container has none.
        assertThatThrownBy(() -> new AnnotationConfigApplicationContext(StoreService.class))
                .isInstanceOf(UnsatisfiedDependencyException.class)
                .hasMessageContaining("storeService")
                .hasMessageContaining("StoreRepository");
    }
}

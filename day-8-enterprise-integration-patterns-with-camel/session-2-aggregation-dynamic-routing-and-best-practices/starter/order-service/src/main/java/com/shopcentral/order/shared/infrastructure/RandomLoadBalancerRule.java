package com.shopcentral.order.shared.infrastructure;

import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.loadbalancer.core.RandomLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ReactorLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.cloud.loadbalancer.support.LoadBalancerClientFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * A load-balancing rule: which of a service's instances gets the next request. The default,
 * {@code RoundRobinLoadBalancer}, takes them in turn. This one picks at random, which spreads load just as well
 * and does not make every caller hit the same instance first.
 *
 * <p><strong>Not a {@code @Configuration}, on purpose.</strong> Spring Cloud creates a small application
 * context per service name and loads this class into the one it is named for
 * ({@code @LoadBalancerClient(name = "pricing-service", configuration = ...)}). Annotated and found by the
 * component scan, it would be in the main context and apply to every service.
 */
public class RandomLoadBalancerRule {

    @Bean
    ReactorLoadBalancer<ServiceInstance> randomLoadBalancer(Environment environment,
                                                            LoadBalancerClientFactory clients) {
        // The name of the service this child context was made for.
        String service = environment.getProperty(LoadBalancerClientFactory.PROPERTY_NAME);
        return new RandomLoadBalancer(clients.getLazyProvider(service, ServiceInstanceListSupplier.class), service);
    }
}

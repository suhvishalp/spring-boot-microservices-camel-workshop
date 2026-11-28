package com.shopcentral.order.shared.infrastructure;

import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.cloud.loadbalancer.annotation.LoadBalancerClient;
import org.springframework.cloud.loadbalancer.annotation.LoadBalancerClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.web.client.RestClient;

/**
 * Client-side load balancing. The registry knows every instance of a service; the <em>caller</em> picks one
 * for each request. No load balancer stands between two services: the choice is made here, in order-service,
 * from its own copy of the registry.
 *
 * <p>{@code @LoadBalancerClients} below configures the choice per service: pricing-service gets another rule
 * than the default.
 */
@Configuration
@LoadBalancerClients({
        @LoadBalancerClient(name = "pricing-service", configuration = RandomLoadBalancerRule.class)})
public class LoadBalancingConfiguration {

    /**
     * {@code @LoadBalanced} marks the builder: every {@code RestClient} built from it gets an interceptor that
     * reads the host of the URL as a service name, asks the load balancer for an instance, and puts that
     * instance's host and port in its place. {@code http://catalog-service/api/stores/in} becomes
     * {@code http://localhost:8081/api/stores/in}, or {@code :8091}.
     *
     * <p>Declaring a builder bean makes Spring Boot's own step back, and with it everything Boot put on it. The
     * configurer puts it back: the JSON mapper, the metrics, the request id of shopcentral-starter. Prototype,
     * like Boot's: each client that asks gets a builder of its own.
     */
    @Bean
    @LoadBalanced
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder loadBalancedRestClientBuilder(RestClientBuilderConfigurer configurer) {
        return configurer.configure(RestClient.builder());
    }
}

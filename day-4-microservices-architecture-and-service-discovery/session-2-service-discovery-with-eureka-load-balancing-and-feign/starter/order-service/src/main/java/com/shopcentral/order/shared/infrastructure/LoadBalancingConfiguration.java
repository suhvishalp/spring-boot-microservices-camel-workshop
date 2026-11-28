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
 * <p>The imports above are the ones the two steps need. Spring Cloud has two types called
 * {@code LoadBalancerClient}; the annotation, in {@code ...loadbalancer.annotation}, is the one meant here.
 */
@Configuration
// TODO(lab-3.7) @LoadBalancerClients: pricing-service gets another rule than the default
public class LoadBalancingConfiguration {

    // TODO(lab-3.1) a @LoadBalanced, prototype RestClient.Builder, made with RestClientBuilderConfigurer
}

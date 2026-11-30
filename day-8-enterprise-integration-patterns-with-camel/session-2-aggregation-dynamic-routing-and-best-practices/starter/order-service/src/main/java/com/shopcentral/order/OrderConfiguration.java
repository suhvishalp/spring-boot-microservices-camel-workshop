package com.shopcentral.order;

import java.time.Clock;

import com.shopcentral.order.checkout.application.CheckoutPreviewProperties;
import com.shopcentral.order.checkout.application.CheckoutProperties;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({ClientProperties.class, OrderProperties.class, CheckoutProperties.class,
        CheckoutPreviewProperties.class})
public class OrderConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}

package com.shopcentral;

import java.time.Clock;

import com.shopcentral.shared.config.AppConfig;
import com.shopcentral.shared.http.HttpApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * The description of the application. {@code @ComponentScan} finds every class under {@code com.shopcentral} that
 * carries a stereotype ({@code @Component}, {@code @Service}, {@code @Repository}) or is a {@code @Configuration}.
 * The {@code @Bean} methods are for the objects scanning cannot make: classes that are not ours, and objects that
 * need a value from the configuration.
 */
// TODO(lab-1.5): @ComponentScan goes (@SpringBootApplication scans); httpApi takes its port from the Environment.
// TODO(lab-2.1): delete the jsonMapper bean and see who provides one.
@Configuration
@ComponentScan
public class ShopCentralConfiguration {

    @Bean
    JsonMapper jsonMapper() {
        return JsonMapper.builder().build();
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** The HTTP layer, not started yet: {@code HttpApiLifecycle} opens the port when every bean exists. */
    @Bean
    HttpApi httpApi(AppConfig config, JsonMapper json) {
        return new HttpApi(config.getInt("server.port"), json);
    }
}

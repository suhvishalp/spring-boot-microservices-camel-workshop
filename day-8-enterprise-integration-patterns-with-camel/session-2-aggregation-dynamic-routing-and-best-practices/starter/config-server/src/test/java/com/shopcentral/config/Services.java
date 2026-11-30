package com.shopcentral.config;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.config.client.TinyService;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** Starts {@link TinyService} as a client of the config server on a port, under the name of a real service. */
final class Services {

    private Services() {
    }

    /** @param arguments more command-line arguments, as {@code --key=value} */
    static ConfigurableApplicationContext start(String name, int configPort, String... arguments) {
        List<String> all = new ArrayList<>(List.of(
                "--spring.config.name=client",
                "--spring.application.name=" + name,
                "--CONFIG_PORT=" + configPort,
                "--spring.main.banner-mode=off",
                // The shared file names health contributors a service has and this tiny one has not (db).
                "--management.endpoint.health.validate-group-membership=false"));
        all.addAll(List.of(arguments));
        if (all.stream().noneMatch(argument -> argument.startsWith("--spring.cloud.config.enabled="))) {
            // Only needed in this module: with the config SERVER on the classpath, the config client is
            // switched off unless somebody asks for it (a server does not ask a server). A real service has
            // only the client, and there it is on.
            all.add("--spring.cloud.config.enabled=true");
        }
        return new SpringApplicationBuilder(TinyService.class).web(WebApplicationType.NONE)
                .run(all.toArray(String[]::new));
    }
}

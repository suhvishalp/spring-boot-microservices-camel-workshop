package com.shopcentral.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The config server: one process that reads a Git repository of configuration files and serves them over HTTP.
 * A service asks {@code GET /{application}/{profile}} at start-up ("I am pricing-service, profile dev") and
 * gets the files that apply to it, most specific first.
 *
 * <p>It is the one process that cannot get its configuration from a config server: what it needs to start is
 * in its own {@code application.yml}. It starts first; nothing else can start without it.
 */
@SpringBootApplication
// TODO(lab-1.1): this is an ordinary web application that serves nothing. One annotation makes it a config
//  server: the endpoints, the Git client, the encryption endpoints.
public class ConfigServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConfigServerApplication.class, args);
    }
}

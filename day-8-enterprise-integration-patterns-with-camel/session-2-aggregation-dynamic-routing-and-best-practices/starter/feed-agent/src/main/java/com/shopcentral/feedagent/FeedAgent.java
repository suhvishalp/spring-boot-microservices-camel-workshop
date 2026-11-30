package com.shopcentral.feedagent;

import org.apache.camel.main.Main;

/**
 * Camel on its own (D8-S2 Lab 4): a program of one route that delivers supplier feed files to the catalogue's
 * HTTP API. It could run at the supplier's, or on a machine that has the files and nothing else.
 *
 * <p>The whole application is this {@code main}. {@link Main} creates the CamelContext, reads
 * {@code application.properties}, finds the {@code RouteBuilder} classes in this package, starts them and
 * blocks until the process is told to stop (Ctrl+C), then stops the routes in order.
 *
 * <p>Compare it with catalog-service, where the same kind of route lives inside Spring Boot:
 *
 * <pre>
 *                         inside Spring Boot (catalog-service)        stand-alone (this module)
 * who starts Camel        camel-spring-boot-starter                   Main, in main()
 * routes are found by     being Spring beans (@Component)             the package of the main class
 * configuration           Spring's Environment: the config server,    application.properties, system
 *                         application.yml, environment variables       properties, environment variables
 * what a route can call   every bean of the service: the importer,    what is in this JAR; the catalogue
 *                         in its transaction                          only through its HTTP API
 * operations              Actuator: health, routes, log levels        a log, and the process
 * start-up, memory        seconds, 200 MB and more                    under a second, a few dozen MB
 * </pre>
 */
public final class FeedAgent {

    private FeedAgent() {
    }

    public static void main(String[] args) throws Exception {
        Main main = new Main(FeedAgent.class);
        main.run(args);
    }
}

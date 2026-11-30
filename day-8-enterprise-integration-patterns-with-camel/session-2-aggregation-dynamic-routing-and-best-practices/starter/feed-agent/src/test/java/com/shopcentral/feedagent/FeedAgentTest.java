package com.shopcentral.feedagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.ServiceStatus;
import org.apache.camel.main.Main;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * D8-S2 Lab 4 · Stand-alone Camel. The agent is started the way {@code main} starts it, against a catalogue
 * played by the JDK's own little HTTP server. Nothing of Spring is on this module's classpath.
 */
@Disabled("enable in Lab 4")
class FeedAgentTest {

    @TempDir
    Path folders;
    HttpServer catalogue;
    final List<String> requests = new CopyOnWriteArrayList<>();
    volatile int status = 200;
    Main agent;

    @BeforeEach
    void startACatalogueAndTheAgent() throws Exception {
        catalogue = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        catalogue.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("X-Request-Id") + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = "{\"supplier\":\"northfield\",\"received\":5,\"created\":1}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        catalogue.start();

        Files.createDirectories(folders.resolve("outbox"));
        agent = new Main(FeedAgent.class);
        // What -Dagent.outbox=... on the command line would do: above application.properties.
        agent.addOverrideProperty("agent.outbox", folders.resolve("outbox").toString());
        agent.addOverrideProperty("agent.catalog-url", "http://localhost:" + catalogue.getAddress().getPort());
        agent.start();
    }

    @AfterEach
    void stopBoth() {
        agent.stop();
        catalogue.stop(0);
    }

    @Test
    void camelMainStartsAContextWithTheOneRouteAndNoSpringAnywhere() {
        CamelContext camel = agent.getCamelContext();

        assertThat(camel.getName()).isEqualTo("feed-agent");
        assertThat(camel.getRoutes()).hasSize(1);
        assertThat(camel.getRouteController().getRouteStatus(FeedDeliveryRoute.ROUTE_ID))
                .isEqualTo(ServiceStatus.Started);
        assertThat(camel.getClass().getName()).doesNotContain("Spring");
        assertThatThrownBy(() -> Class.forName("org.springframework.context.ApplicationContext"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("org.springframework.boot.SpringApplication"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void aFeedFileInTheOutboxIsPostedToTheCataloguesApiAndMovedToSent() throws Exception {
        Files.copy(Path.of("../feeds/northfield.json"), folders.resolve("outbox/northfield.json"));

        await().atMost(Duration.ofSeconds(15)).until(() -> Files.exists(folders.resolve("sent/northfield.json")));

        assertThat(requests).hasSize(1);
        assertThat(requests.get(0)).startsWith("POST /api/supplier-feeds/northfield agent-northfield-")
                // The body is the bare array of items: what the API takes.
                .contains(" [{").contains("\"sku\":\"JUMPER-L\"").doesNotContain("\"supplier\"");
        assertThat(folders.resolve("outbox/northfield.json")).doesNotExist();
    }

    /** The catalogue answers with an error: tried again, and in the end the file is kept, in "unsent". */
    @Test
    void aFileTheCatalogueDoesNotTakeIsRetriedAndThenPutIntoUnsent() throws Exception {
        status = 503;
        agent.getCamelContext().getRouteController().stopRoute(FeedDeliveryRoute.ROUTE_ID);
        // Shorter waits than the route's own, for the test: the error handler of this one route, replaced.
        org.apache.camel.builder.AdviceWith.adviceWith(agent.getCamelContext(), FeedDeliveryRoute.ROUTE_ID,
                route -> route.getOriginalRoute().errorHandler(route.defaultErrorHandler()
                        .maximumRedeliveries(2).redeliveryDelay(20).logStackTrace(false)
                        .logExhaustedMessageHistory(false)));
        agent.getCamelContext().getRouteController().startRoute(FeedDeliveryRoute.ROUTE_ID);

        Files.copy(Path.of("../feeds/northfield.json"), folders.resolve("outbox/northfield.json"));

        await().atMost(Duration.ofSeconds(15)).until(() -> Files.exists(folders.resolve("unsent/northfield.json")));
        assertThat(requests).hasSize(3);
        assertThat(folders.resolve("sent/northfield.json")).doesNotExist();
    }
}

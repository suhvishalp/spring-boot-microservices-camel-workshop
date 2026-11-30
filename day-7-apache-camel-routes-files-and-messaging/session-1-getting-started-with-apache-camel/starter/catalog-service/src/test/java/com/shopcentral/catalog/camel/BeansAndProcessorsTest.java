package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import com.shopcentral.catalog.FeedProperties;
import com.shopcentral.catalog.feed.infrastructure.FeedInbox;
import com.shopcentral.catalog.feed.infrastructure.OnlyWhenChanged;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * D7-S1 Lab 2 · Spring beans for transformation, and processors. No Spring here and no application: a
 * CamelContext of the test's own with the two steps of the route {@code feed-inbox-status} between
 * {@code direct:check} (the test sends) and {@code mock:log} (the test looks). A CamelContext is an object
 * like any other; it starts in milliseconds.
 */
@Disabled("enable in Lab 2")
class BeansAndProcessorsTest {

    @TempDir
    Path feeds;
    CamelContext camel;
    ProducerTemplate template;
    MockEndpoint log;

    @BeforeEach
    void aContextWithTheTwoSteps() throws Exception {
        FeedInbox inbox = new FeedInbox(new FeedProperties(feeds.resolve("inbox").toString(),
                Duration.ofSeconds(30), Duration.ofSeconds(1)));
        Files.createDirectories(inbox.inbox());
        camel = new DefaultCamelContext();
        camel.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:check")
                        .bean(inbox, "status")
                        .process(new OnlyWhenChanged())
                        .to("mock:log");
            }
        });
        camel.start();
        template = camel.createProducerTemplate();
        log = camel.getEndpoint("mock:log", MockEndpoint.class);
    }

    @AfterEach
    void stop() {
        camel.stop();
    }

    /** The message arrives with one body and leaves the bean with another: what the method returned. */
    @Test
    void whatTheBeanMethodReturnsIsTheNewBody() throws Exception {
        Files.writeString(feeds.resolve("inbox/northfield.json"), "{}");
        Files.writeString(feeds.resolve("inbox/notes.txt"), "not a feed");

        template.sendBody("direct:check", "whatever was here before");

        FeedInbox.Status status = log.getExchanges().get(0).getMessage().getBody(FeedInbox.Status.class);
        assertThat(status.waiting()).isEqualTo(1);
        assertThat(status).hasToString(feeds.resolve("inbox").toString().replace('\\', '/')
                + ": 1 waiting, 0 done, 0 failed");
    }

    /** The processor has the exchange: it ends it when the body is what it was the last time. */
    @Test
    void theProcessorStopsAnExchangeThatBringsNothingNew() throws Exception {
        template.sendBody("direct:check", null);
        template.sendBody("direct:check", null);
        template.sendBody("direct:check", null);

        assertThat(log.getExchanges()).hasSize(1);
    }

    /** ... and lets it pass when something changed, with the previous body in a header. */
    @Test
    void theProcessorLetsAChangePassAndRemembersWhatWasBefore() throws Exception {
        template.sendBody("direct:check", null);
        Files.writeString(feeds.resolve("inbox/harbourline.xml"), "<catalogue/>");
        template.sendBody("direct:check", null);

        assertThat(log.getExchanges()).hasSize(2);
        assertThat(log.getExchanges().get(0).getMessage().getHeader(OnlyWhenChanged.PREVIOUS)).isNull();
        assertThat(log.getExchanges().get(1).getMessage().getHeader(OnlyWhenChanged.PREVIOUS))
                .hasToString(feeds.resolve("inbox").toString().replace('\\', '/') + ": 0 waiting, 0 done, 0 failed");
        assertThat(log.getExchanges().get(1).getMessage().getBody(FeedInbox.Status.class).waiting()).isEqualTo(1);
    }
}

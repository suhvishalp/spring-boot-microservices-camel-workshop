package com.shopcentral.order.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.net.ServerSocket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.order.order.infrastructure.ActiveMqOrderEventRoute;
import com.shopcentral.order.order.infrastructure.CamelOrderEventPublisher;
import com.shopcentral.shared.domain.Money;
import org.apache.camel.CamelContext;
import org.apache.camel.component.activemq6.ActiveMQComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D7-S2 Lab 1 · What a broker that is down costs. No application and no container: a CamelContext of the
 * test's own with the real sender route and an ActiveMQ component that points at a port nobody listens on.
 */
@Disabled("enable in Lab 1")
@ExtendWith(OutputCaptureExtension.class)
class BrokerDownTest {

    @Test
    void whenTheBrokerIsDownPublishingDoesNotFailAndTheEventIsLost(CapturedOutput output) throws Exception {
        int nobodyListens;
        try (ServerSocket socket = new ServerSocket(0)) {
            nobodyListens = socket.getLocalPort();
        }
        try (CamelContext camel = new DefaultCamelContext()) {
            ActiveMQComponent activemq = new ActiveMQComponent();
            activemq.setBrokerURL("tcp://localhost:" + nobodyListens);
            camel.addComponent("activemq6", activemq);
            camel.getPropertiesComponent().addInitialProperty("shopcentral.order-events.queue", "test.orders");
            camel.addRoutes(new ActiveMqOrderEventRoute());
            camel.start();
            List<OrderPlaced> logged = new ArrayList<>();
            CamelOrderEventPublisher publisher = new CamelOrderEventPublisher(camel.createProducerTemplate(),
                    logged::add);
            OrderPlaced event = new OrderPlaced("SC-7001", "in", "asha@example.com", Money.of("INR", 789_412),
                    Instant.parse("2026-12-09T04:30:00Z"));

            long started = System.nanoTime();
            assertThatCode(() -> publisher.publish(event)).doesNotThrowAnyException();

            // Plain tcp: the refusal comes at once. (failover:(...) would wait for the broker, and the shopper
            // with it.)
            assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(3_000);
            assertThat(logged).containsExactly(event);
            assertThat(output.getOut()).contains("OrderPlaced orderNumber=SC-7001 was not sent")
                    .contains("no confirmation will be sent");
        }
    }
}

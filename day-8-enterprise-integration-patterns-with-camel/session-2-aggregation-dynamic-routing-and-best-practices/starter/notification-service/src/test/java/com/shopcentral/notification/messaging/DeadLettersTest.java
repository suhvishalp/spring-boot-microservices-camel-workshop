package com.shopcentral.notification.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.notification.testing.Messaging;
import com.shopcentral.notification.testing.NotificationServiceTest;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D8-S2 Lab 4 · Best practices: error handling on the receiving side of the queue. A message the route cannot
 * handle is not lost and does not block the queue: it is on the dead-letter queue, as it arrived, with the
 * reason in a header.
 */
@Disabled("enable in Lab 4")
@NotificationServiceTest
@ExtendWith(OutputCaptureExtension.class)
class DeadLettersTest {

    static final String DEAD_LETTERS = "activemq6:queue:shopcentral.orders.placed.dead";

    @Autowired
    ProducerTemplate template;
    @Autowired
    ConsumerTemplate consumer;
    @Autowired
    JdbcTemplate jdbc;
    String orderNumber;

    @BeforeEach
    void anEmptyDeadLetterQueue() {
        orderNumber = Messaging.newOrderNumber();
        Messaging.catalogueIsWell();
        while (consumer.receive(DEAD_LETTERS, 300) != null) {
            // taken, and not looked at
        }
    }

    @Test
    void aMessageThatCannotBeUnmarshalledGoesToTheDeadLetterQueueAsItArrived(CapturedOutput output) {
        template.sendBodyAndHeader(Messaging.QUEUE, "{\"orderNumber\": \"" + orderNumber + "\", \"storeKey\": ",
                "requestId", "poison-" + orderNumber);

        Exchange dead = consumer.receive(DEAD_LETTERS, 10_000);
        assertThat(dead).as("a message on the dead-letter queue").isNotNull();
        assertThat(dead.getMessage().getBody(String.class))
                .isEqualTo("{\"orderNumber\": \"" + orderNumber + "\", \"storeKey\": ");
        assertThat(dead.getMessage().getHeader("deadLetterReason", String.class)).contains("end-of-input");
        assertThat(dead.getMessage().getHeader("requestId")).isEqualTo("poison-" + orderNumber);
        assertThat(output.getOut()).contains("An order-placed message could not be handled and goes to the dead "
                + "letters").doesNotContain("\tat org.apache.camel").doesNotContain("On delivery attempt");
    }

    @Test
    void aMessageThatIsNotAUsableNoticeGoesThereTooWithItsReason() {
        String unusable = Messaging.json("", "in", "nobody");

        template.sendBody(Messaging.QUEUE, unusable);

        Exchange dead = consumer.receive(DEAD_LETTERS, 10_000);
        assertThat(dead.getMessage().getBody(String.class)).isEqualTo(unusable);
        assertThat(dead.getMessage().getHeader("deadLetterReason", String.class))
                .startsWith("Not a usable order-placed message");
    }

    /** The queue is not blocked: the message behind the bad one is handled as usual. */
    @Test
    void theNextMessageIsHandledAsIfNothingHadHappened() {
        template.sendBody(Messaging.QUEUE, "<orderPlaced><orderNumber>broken");
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "in", "asha@example.com"));

        Messaging.awaitConfirmation(jdbc, orderNumber);
        assertThat(consumer.receive(DEAD_LETTERS, 10_000)).isNotNull();
        assertThat(consumer.receive(DEAD_LETTERS, 300)).isNull();
    }
}

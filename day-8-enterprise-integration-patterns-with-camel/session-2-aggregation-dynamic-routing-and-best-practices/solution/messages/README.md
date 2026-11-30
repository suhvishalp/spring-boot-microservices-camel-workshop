# Order-event messages

Sample messages for the receiver routes of notification-service, to put on the queue or the topic by hand.

| File | What it is | What happens when it arrives |
|---|---|---|
| `order-placed.json` | The message order-service sends: `OrderPlaced` as JSON | Unmarshalled into `OrderPlacedNotice`, the store's name fetched from the catalogue, one confirmation for `SC-9001` |
| `order-placed.xml` | The same message as XML, from a second sender | The same route picks the XML data format; one confirmation for `SC-9002` |
| `not-an-order.json` | JSON that is not a usable notice (no order number, no address) | Refused by `OrderPlacedNoticeCheck`; nothing is stored, the log has the reason. From D8-S2 the message is then on the dead-letter queue `shopcentral.orders.placed.dead`, as it arrived, with the reason in its property `deadLetterReason` |

A message sent twice is confirmed once: the order number is the key.

## ActiveMQ: the console

1. Open `http://localhost:8161` (the port is `ACTIVEMQ_CONSOLE_PORT`), log in as `admin` / `admin`, and choose
   **Manage ActiveMQ broker**.
2. **Queues** lists `shopcentral.orders.placed` once the first message was sent or the first consumer
   connected: *Number Of Pending Messages* (waiting), *Number Of Consumers* (1 while notification-service
   runs), *Messages Enqueued* and *Messages Dequeued*.
3. Click the queue's name to browse the messages that wait in it, and a message's id to see its body and its
   properties (`requestId`, `orderNumber`). A message that was consumed is gone: stop notification-service
   (`kill $(cat .run/notification-service.pid)`; Windows: close its window) to see messages wait.
4. **Send To** (in the queue's row) opens a form: paste the content of `order-placed.json` or `order-placed.xml`
   into *Message body* and press **Send**. The field *Correlation ID* becomes the request id of the message in
   notification-service's log; without it the route makes one, `msg-…`.

5. From D8-S2: **Queues** also lists `shopcentral.orders.placed.dead` once a message could not be handled. Open
   it and a message in it: the body is what was sent, `deadLetterReason` says why it is there.

## ActiveMQ: from a terminal

The broker has a small REST API; the body of the request is the message.

```
curl -u admin:admin -H "Content-Type: text/plain" -d @messages/order-placed.json \
  "http://localhost:8161/api/message/shopcentral.orders.placed?type=queue"
curl -u admin:admin -H "Content-Type: text/plain" -d @messages/order-placed.xml \
  "http://localhost:8161/api/message/shopcentral.orders.placed?type=queue"
```

The same two requests are in `order-service/http/order-events.http`.

## Kafka

Start the two services with `ORDER_EVENTS=kafka ./run.sh` (Windows: `set ORDER_EVENTS=kafka`, then `run.cmd`).
A record is one line; the console producer reads lines from its input.

```
docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:19092 --topic shopcentral.orders.placed < messages/order-placed.json

# what is in the topic, from its beginning, with keys and headers (Ctrl+C to stop)
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:19092 \
  --topic shopcentral.orders.placed --from-beginning --property print.key=true --property print.headers=true

# how far the group notification-service has read
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:19092 \
  --describe --group notification-service
```

`localhost:19092` is the broker's second listener, for tools run inside its container (`compose.yaml`); it is
the same whatever `KAFKA_PORT` is outside. Each command starts a JVM in the container and takes a few seconds.

Then: `GET http://localhost:8087/api/notifications/confirmations/SC-9001`, and `logs/notification-service.log`.

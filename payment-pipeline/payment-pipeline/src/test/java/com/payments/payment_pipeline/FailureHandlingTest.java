package com.payments.payment_pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "gateway.failure-rate=0.0"
})
@EmbeddedKafka(partitions = 1, topics = {"order-created", "order-created.DLT"})
@DirtiesContext
class FailureHandlingTest {

    @Autowired
    private OrderRepository orders;

    @Autowired
    private LedgerRepository ledger;

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @MockitoSpyBean
    private MockPaymentGateway gateway;

    @Value("${spring.embedded.kafka.brokers}")
    private String brokers;

    private Order newOrder() {
        return orders.save(
                new Order("c1", new BigDecimal("499.00"), "INR", "fail-" + UUID.randomUUID()));
    }

    private String message(Order order) {
        return "{\"orderId\":\"" + order.getId() + "\",\"customerId\":\"c1\"}";
    }

    private OrderStatus waitForStatus(UUID id, OrderStatus expected, long timeoutMs)
            throws InterruptedException {
        OrderStatus status = null;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            status = orders.findById(id).orElseThrow().getStatus();
            if (status == expected) {
                return status;
            }
            Thread.sleep(250);
        }
        return status;
    }

    @Test
    void badMessagesDoNotKillTheConsumer() throws Exception {
        // Two bad messages first: not JSON at all, and an order id that is not a UUID
        kafka.send("order-created", "bad-1", "this is not json").get();
        kafka.send("order-created", "bad-2", "{\"orderId\":\"not-a-uuid\"}").get();

        // Then a good order. If the consumer is still alive, it gets paid.
        Order order = newOrder();
        kafka.send("order-created", order.getId().toString(), message(order)).get();

        assertEquals(OrderStatus.PAID, waitForStatus(order.getId(), OrderStatus.PAID, 30_000));
    }

    @Test
    void repeatedGatewayFailureGoesToDeadLetterAndNeedsReview() throws Exception {
        Order order = newOrder();
        String orderId = order.getId().toString();

        // The gateway fails every time for this one order
        doThrow(new RuntimeException("Gateway down (test)"))
                .when(gateway).charge(eq(orderId), any(), any());

        kafka.send("order-created", orderId, message(order)).get();

        // Retries use backoff of 1s, 2s, 4s, 8s, 10s, so allow plenty of time
        assertEquals(OrderStatus.NEEDS_REVIEW,
                waitForStatus(order.getId(), OrderStatus.NEEDS_REVIEW, 90_000));

        // Nothing was charged, so there is no ledger entry
        long entries = ledger.findAll().stream()
                .filter(l -> l.getOrderId().equals(order.getId()))
                .count();
        assertEquals(0, entries);

        // The failed message is in the dead-letter topic
        Properties props = new Properties();
        props.put("bootstrap.servers", brokers);
        props.put("group.id", "dlt-test-" + UUID.randomUUID());
        props.put("auto.offset.reset", "earliest");
        props.put("key.deserializer", StringDeserializer.class.getName());
        props.put("value.deserializer", StringDeserializer.class.getName());

        boolean found = false;
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of("order-created.DLT"));
            long deadline = System.currentTimeMillis() + 30_000;
            while (!found && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : records) {
                    if (record.value().contains(orderId)) {
                        found = true;
                    }
                }
            }
        }
        assertTrue(found, "Message was not found in order-created.DLT");
    }
}

package com.payments.payment_pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "gateway.failure-rate=0.0"
})
@EmbeddedKafka(partitions = 1, topics = {"order-created"})
@DirtiesContext
class KafkaEndToEndTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orders;

    @Autowired
    private LedgerRepository ledger;

    @Test
    void orderIsChargedAndMarkedPaidWithOneLedgerEntry() throws Exception {
        String key = "e2e-" + UUID.randomUUID();
        var request = new CreateOrderRequest("c1", new BigDecimal("499.00"), "INR");

        var result = orderService.createOrder(key, request);
        UUID orderId = result.order().getId();

        // Order is accepted and starts as PENDING
        assertEquals(true, result.created());

        // Wait (up to 30 seconds) for outbox -> Kafka -> worker -> PAID
        OrderStatus status = null;
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            status = orders.findById(orderId).orElseThrow().getStatus();
            if (status == OrderStatus.PAID) {
                break;
            }
            Thread.sleep(250);
        }
        if (status != OrderStatus.PAID) {
            fail("Order did not reach PAID in time, last status: " + status);
        }

        long entries = ledger.findAll().stream()
                .filter(l -> l.getOrderId().equals(orderId))
                .count();
        assertEquals(1, entries);
    }
}

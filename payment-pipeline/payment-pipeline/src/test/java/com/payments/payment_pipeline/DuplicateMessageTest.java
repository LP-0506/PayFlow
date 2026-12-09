package com.payments.payment_pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
@EmbeddedKafka(partitions = 1, topics = {"order-created"})
@DirtiesContext
class DuplicateMessageTest {

    @Autowired
    private OrderRepository orders;

    @Autowired
    private LedgerRepository ledger;

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @MockitoSpyBean
    private MockPaymentGateway gateway;

    @Test
    void sameMessageDeliveredTwiceChargesOnlyOnce() throws Exception {
        Order order = orders.save(
                new Order("c1", new BigDecimal("499.00"), "INR", "dup-" + UUID.randomUUID()));
        String json = "{\"orderId\":\"" + order.getId() + "\",\"customerId\":\"c1\"}";

        // The same message arrives twice
        kafka.send("order-created", order.getId().toString(), json).get();
        kafka.send("order-created", order.getId().toString(), json).get();

        // Wait (up to 30 seconds) until the order is PAID
        OrderStatus status = null;
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            status = orders.findById(order.getId()).orElseThrow().getStatus();
            if (status == OrderStatus.PAID) {
                break;
            }
            Thread.sleep(250);
        }
        if (status != OrderStatus.PAID) {
            fail("Order did not reach PAID in time, last status: " + status);
        }

        // Give the second message time to be processed, then check nothing was charged twice
        Thread.sleep(3000);

        verify(gateway, times(1)).charge(any(), any(), any());
        long entries = ledger.findAll().stream()
                .filter(l -> l.getOrderId().equals(order.getId()))
                .count();
        assertEquals(1, entries);
    }
}

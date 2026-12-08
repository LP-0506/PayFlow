package com.payments.payment_pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class OrderServiceTest {

    private final OrderRepository repo = mock(OrderRepository.class);
    private final OrderTxWriter writer = mock(OrderTxWriter.class);
    private final OrderService service = new OrderService(repo, writer);
    private final CreateOrderRequest req =
            new CreateOrderRequest("c1", new BigDecimal("499.00"), "INR");

    @Test
    void sameKeyTwiceCreatesOnlyOneOrder() {
        Order saved = new Order("c1", new BigDecimal("499.00"), "INR", "key-1");
        when(repo.findByIdempotencyKey("key-1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(saved));
        when(writer.saveWithOutbox(any(Order.class), anyString())).thenReturn(saved);

        var first = service.createOrder("key-1", req);
        var second = service.createOrder("key-1", req);

        assertTrue(first.created());
        assertFalse(second.created());
        assertEquals(first.order().getId(), second.order().getId());
        verify(writer, times(1)).saveWithOutbox(any(Order.class), anyString());
    }

    @Test
    void raceLoserGetsTheWinnersOrder() {
        Order winner = new Order("c1", new BigDecimal("499.00"), "INR", "key-2");
        when(repo.findByIdempotencyKey("key-2"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(writer.saveWithOutbox(any(Order.class), anyString()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        var result = service.createOrder("key-2", req);

        assertFalse(result.created());
        assertEquals(winner.getId(), result.order().getId());
    }
}

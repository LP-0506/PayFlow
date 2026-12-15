package com.payments.payment_pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentWorkerTest {

    private OrderRepository repo;
    private LedgerRepository ledger;
    private MockPaymentGateway gateway;
    private PaymentWorker worker;
    private Order order;
    private String message;

    @BeforeEach
    void setUp() {
        repo = mock(OrderRepository.class);
        ledger = mock(LedgerRepository.class);
        gateway = mock(MockPaymentGateway.class);
        worker = new PaymentWorker(repo, ledger, gateway);

        order = new Order("c1", new BigDecimal("499.00"), "INR", "key-1");
        when(repo.findById(order.getId())).thenReturn(Optional.of(order));
        message = "{\"orderId\":\"" + order.getId() + "\",\"customerId\":\"c1\"}";
    }

    @Test
    void chargesOnceAndMarksPaid() {
        worker.onOrderCreated(message);

        verify(gateway, times(1)).charge(any(), any(), any());
        verify(ledger, times(1)).save(any(LedgerEntry.class));
        assertEquals(OrderStatus.PAID, order.getStatus());
    }

    @Test
    void redeliveredMessageDoesNotChargeTwice() {
        worker.onOrderCreated(message);
        worker.onOrderCreated(message); // same message delivered again

        verify(gateway, times(1)).charge(any(), any(), any());
        verify(ledger, times(1)).save(any(LedgerEntry.class));
        assertEquals(OrderStatus.PAID, order.getStatus());
    }

    @Test
    void existingLedgerEntryPreventsSecondCharge() {
        // Worker crashed after charging but before marking the order PAID
        when(ledger.existsByOrderId(order.getId())).thenReturn(true);

        worker.onOrderCreated(message);

        verify(gateway, never()).charge(any(), any(), any());
        assertEquals(OrderStatus.PAID, order.getStatus());
    }

    @Test
    void gatewayFailureIsRethrownSoKafkaCanRetry() {
        doThrow(new RuntimeException("Gateway error")).when(gateway).charge(any(), any(), any());

        assertThrows(RuntimeException.class, () -> worker.onOrderCreated(message));

        verify(ledger, never()).save(any(LedgerEntry.class));
        assertEquals(OrderStatus.PENDING, order.getStatus());
    }
}

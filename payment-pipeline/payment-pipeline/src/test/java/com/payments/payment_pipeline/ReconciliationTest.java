package com.payments.payment_pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ReconciliationTest {

    private OrderRepository orders;
    private LedgerRepository ledger;
    private ReconciliationController reconciliation;

    @BeforeEach
    void setUp() {
        orders = mock(OrderRepository.class);
        ledger = mock(LedgerRepository.class);
        reconciliation = new ReconciliationController(orders, ledger);
    }

    private Order newOrder(String key) {
        return new Order("c1", new BigDecimal("499.00"), "INR", key);
    }

    @Test
    void consistentStateHasNoMismatches() {
        Order paid = newOrder("k1");
        paid.setStatus(OrderStatus.PAID);
        Order pending = newOrder("k2"); // recent PENDING is fine

        when(orders.findAll()).thenReturn(List.of(paid, pending));
        when(ledger.findAll()).thenReturn(
                List.of(new LedgerEntry(paid.getId(), paid.getAmount(), "INR")));

        assertTrue(reconciliation.reconcile().isEmpty());
    }

    @Test
    void paidOrderWithoutLedgerEntryIsReported() {
        Order paid = newOrder("k3");
        paid.setStatus(OrderStatus.PAID);

        when(orders.findAll()).thenReturn(List.of(paid));
        when(ledger.findAll()).thenReturn(List.of());

        List<String> result = reconciliation.reconcile();

        assertEquals(1, result.size());
        assertTrue(result.get(0).contains("PAID but has no ledger entry"));
    }

    @Test
    void ledgerEntryForNonPaidOrderIsReported() {
        Order order = newOrder("k4"); // still PENDING, but money was charged

        when(orders.findAll()).thenReturn(List.of(order));
        when(ledger.findAll()).thenReturn(
                List.of(new LedgerEntry(order.getId(), order.getAmount(), "INR")));

        List<String> result = reconciliation.reconcile();

        assertEquals(1, result.size());
        assertTrue(result.get(0).contains("ledger shows a charge"));
    }

    @Test
    void orderStuckInPendingForOverTwoMinutesIsReported() {
        Order stuck = newOrder("k5");
        ReflectionTestUtils.setField(stuck, "createdAt", Instant.now().minus(5, ChronoUnit.MINUTES));

        when(orders.findAll()).thenReturn(List.of(stuck));
        when(ledger.findAll()).thenReturn(List.of());

        List<String> result = reconciliation.reconcile();

        assertEquals(1, result.size());
        assertTrue(result.get(0).contains("stuck in PENDING"));
    }
}

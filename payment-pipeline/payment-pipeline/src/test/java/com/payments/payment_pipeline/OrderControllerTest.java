package com.payments.payment_pipeline;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class OrderControllerTest {

    private static final String VALID_BODY =
            "{\"customerId\":\"c1\",\"amount\":499.00,\"currency\":\"INR\"}";

    private OrderService service;
    private MockMvc mvc;
    private Order order;

    @BeforeEach
    void setUp() {
        service = mock(OrderService.class);
        mvc = MockMvcBuilders.standaloneSetup(new OrderController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        order = new Order("c1", new BigDecimal("499.00"), "INR", "key-1");
    }

    @Test
    void newKeyReturns201() throws Exception {
        when(service.createOrder(eq("key-1"), any()))
                .thenReturn(new OrderService.Result(order, true));

        mvc.perform(post("/orders")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.idempotencyKey").value("key-1"));
    }

    @Test
    void repeatedKeyReturns200WithSameOrder() throws Exception {
        when(service.createOrder(eq("key-1"), any()))
                .thenReturn(new OrderService.Result(order, false));

        mvc.perform(post("/orders")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(order.getId().toString()));
    }

    @Test
    void missingIdempotencyKeyReturns400() throws Exception {
        mvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidBodyReturns400() throws Exception {
        String badBody = "{\"customerId\":\"\",\"amount\":0,\"currency\":\"inr\"}";

        mvc.perform(post("/orders")
                        .header("Idempotency-Key", "key-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badBody))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownOrderReturns404() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(service.findById(unknown)).thenReturn(Optional.empty());

        mvc.perform(get("/orders/" + unknown))
                .andExpect(status().isNotFound());
    }
}

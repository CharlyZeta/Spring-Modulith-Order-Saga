package com.showcase.ordersystem.orders;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import jakarta.persistence.EntityNotFoundException;

import java.util.Optional;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
class OrderControllerTest {

    @TestConfiguration
    static class TestConfig {
        @Bean
        public OrderService orderService() {
            return Mockito.mock(OrderService.class);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderService orderService;

    @Test
    void shouldReturn404WhenOrderNotFound() throws Exception {
        when(orderService.findOrderById("none")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/orders/none")
                .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelUnknownOrderReturns404() throws Exception {
        doThrow(new EntityNotFoundException("Order not found: none")).when(orderService).cancelOrder("none");

        mockMvc.perform(post("/api/orders/none/cancel"))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelPendingOrderReturns409() throws Exception {
        doThrow(new OrderStateConflictException("o1", "PENDING", "cancelled")).when(orderService).cancelOrder("o1");

        mockMvc.perform(post("/api/orders/o1/cancel"))
                .andExpect(status().isConflict());
    }

    @Test
    void confirmReturns204() throws Exception {
        mockMvc.perform(post("/api/orders/o3/confirm"))
                .andExpect(status().isNoContent());
    }

    @Test
    void confirmCancelledOrderReturns409() throws Exception {
        doThrow(new OrderStateConflictException("o4", "CANCELLED", "confirmed")).when(orderService).confirmOrder("o4");

        mockMvc.perform(post("/api/orders/o4/confirm"))
                .andExpect(status().isConflict());
    }

    @Test
    void cancelReturns204() throws Exception {
        mockMvc.perform(post("/api/orders/o2/cancel"))
                .andExpect(status().isNoContent());
    }
}

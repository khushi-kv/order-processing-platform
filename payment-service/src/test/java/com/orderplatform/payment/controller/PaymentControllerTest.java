package com.orderplatform.payment.controller;

import com.orderplatform.payment.config.JwtConfig;
import com.orderplatform.payment.config.SecurityConfig;
import com.orderplatform.payment.dto.PaymentResponse;
import com.orderplatform.payment.entity.PaymentStatus;
import com.orderplatform.payment.exception.ResourceNotFoundException;
import com.orderplatform.payment.service.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web layer only: real security and error handling, PaymentService mocked. */
@WebMvcTest(controllers = PaymentController.class,
        properties = "app.jwt.secret=test-secret-that-is-at-least-32-characters-long")
@Import({SecurityConfig.class, JwtConfig.class})
class PaymentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PaymentService paymentService;

    @Test
    void adminSeesThePaymentOfAnOrder() throws Exception {
        when(paymentService.getByOrderId(7L)).thenReturn(new PaymentResponse(1L, 7L, new BigDecimal("499.00"),
                PaymentStatus.SUCCEEDED, "mock-123", null, Instant.parse("2026-12-28T10:00:00Z")));

        mockMvc.perform(get("/api/payments/order/7").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(7))
                .andExpect(jsonPath("$.amount").value(499.00))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.transactionId").value("mock-123"));
    }

    @Test
    void anOrderWithoutAPaymentIs404() throws Exception {
        when(paymentService.getByOrderId(99L))
                .thenThrow(new ResourceNotFoundException("No payment found for order 99"));

        mockMvc.perform(get("/api/payments/order/99").with(admin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No payment found for order 99"));
    }

    @Test
    void customerIs403() throws Exception {
        mockMvc.perform(get("/api/payments/order/7").with(customer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(paymentService);
    }

    @Test
    void noTokenIs401() throws Exception {
        mockMvc.perform(get("/api/payments/order/7"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));
        verifyNoInteractions(paymentService);
    }

    @Test
    void anOrderIdThatIsNotANumberIs400() throws Exception {
        mockMvc.perform(get("/api/payments/order/abc").with(admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(paymentService);
    }

    private static RequestPostProcessor admin() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static RequestPostProcessor customer() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }
}

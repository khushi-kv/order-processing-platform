package com.orderplatform.payment.controller;

import com.orderplatform.payment.dto.PaymentResponse;
import com.orderplatform.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets an admin look up payments. Read only: charging happens through Kafka, never through this API. */
@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @GetMapping("/order/{orderId}")
    @PreAuthorize("hasRole('ADMIN')")
    public PaymentResponse getByOrder(@PathVariable Long orderId) {
        return paymentService.getByOrderId(orderId);
    }
}

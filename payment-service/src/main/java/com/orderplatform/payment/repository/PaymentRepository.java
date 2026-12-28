package com.orderplatform.payment.repository;

import com.orderplatform.payment.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    /** "Was this order already charged?" At most one row, thanks to UNIQUE (order_id). */
    Optional<Payment> findByOrderId(Long orderId);
}

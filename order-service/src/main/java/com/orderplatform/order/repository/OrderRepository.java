package com.orderplatform.order.repository;

import com.orderplatform.order.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    /** One customer's orders; the sort (newest first) comes from the Pageable. */
    Page<Order> findByUserId(Long userId, Pageable pageable);

    /** Empty both when the order doesn't exist and when it belongs to someone else. */
    Optional<Order> findByIdAndUserId(Long id, Long userId);

    /** The order this customer already placed with this key, if any. */
    Optional<Order> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);
}

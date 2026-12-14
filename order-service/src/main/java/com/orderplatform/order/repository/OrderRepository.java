package com.orderplatform.order.repository;

import com.orderplatform.order.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, Long> {

    /** One customer's orders; the sort (newest first) comes from the Pageable. */
    Page<Order> findByUserId(Long userId, Pageable pageable);
}

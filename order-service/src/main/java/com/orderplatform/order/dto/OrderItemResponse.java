package com.orderplatform.order.dto;

import com.orderplatform.order.entity.OrderItem;

import java.math.BigDecimal;

/** One line of an order as the API shows it; unitPrice is null until stock is reserved. */
public record OrderItemResponse(Long productId, int quantity, BigDecimal unitPrice) {

    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.getProductId(), item.getQuantity(), item.getUnitPrice());
    }
}

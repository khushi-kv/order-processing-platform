package com.orderplatform.order.dto;

import com.orderplatform.order.entity.Order;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** One line the customer asks for: which product and how many. */
public record OrderItemRequest(
        @NotNull @Positive Long productId,
        @NotNull @Min(1) @Max(Order.MAX_QUANTITY_PER_PRODUCT) Integer quantity
) {
}

package com.orderplatform.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * What the customer sends to place an order: only the lines. Who they are comes from the JWT,
 * prices come from Product, and the status always starts as CREATED, so none of those are here.
 * Unknown JSON fields (e.g. "status") are ignored.
 */
public record PlaceOrderRequest(
        @NotEmpty @Size(max = PlaceOrderRequest.MAX_ITEMS) List<@NotNull @Valid OrderItemRequest> items
) {

    /** Most lines in one order. */
    public static final int MAX_ITEMS = 50;
}

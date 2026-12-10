package com.orderplatform.product.dto;

/** One line of an order: which product and how many. */
public record StockItem(Long productId, int quantity) {
}

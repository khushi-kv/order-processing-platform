package com.orderplatform.product.dto;

import com.orderplatform.product.entity.Product;

import java.math.BigDecimal;
import java.time.Instant;

/** What the API shows for a product; internal fields (version, deletedAt) stay hidden. */
public record ProductResponse(
        Long id,
        String name,
        String sku,
        BigDecimal price,
        int stock,
        Instant createdAt,
        Instant updatedAt
) {

    public static ProductResponse from(Product product) {
        return new ProductResponse(product.getId(), product.getName(), product.getSku(), product.getPrice(),
                product.getStock(), product.getCreatedAt(), product.getUpdatedAt());
    }
}

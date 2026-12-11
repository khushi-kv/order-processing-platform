package com.orderplatform.product.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/** One page of results in a fixed JSON shape, instead of Spring's internal Page format. */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}

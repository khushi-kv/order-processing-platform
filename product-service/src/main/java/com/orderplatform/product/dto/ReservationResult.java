package com.orderplatform.product.dto;

import com.orderplatform.product.entity.StockReservation;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/** What a successful reservation returns: each line with its frozen price, and the order total. */
public record ReservationResult(Long orderId, List<Line> lines, BigDecimal total) {

    public record Line(Long productId, int quantity, BigDecimal unitPrice) {
    }

    public static ReservationResult from(Long orderId, List<StockReservation> reservations) {
        List<Line> lines = reservations.stream()
                .sorted(Comparator.comparing(StockReservation::getProductId))
                .map(r -> new Line(r.getProductId(), r.getQuantity(), r.getUnitPrice()))
                .toList();
        BigDecimal total = lines.stream()
                .map(line -> line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ReservationResult(orderId, lines, total);
    }
}

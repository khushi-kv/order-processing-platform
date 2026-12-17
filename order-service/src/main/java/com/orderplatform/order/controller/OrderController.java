package com.orderplatform.order.controller;

import com.orderplatform.order.dto.OrderResponse;
import com.orderplatform.order.dto.PageResponse;
import com.orderplatform.order.dto.PlaceOrderRequest;
import com.orderplatform.order.service.OrderService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/** A customer's own orders. The user id always comes from the token, never from the URL or body. */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    /** The client makes a new Idempotency-Key per "Place order" click, so a repeat returns the same order. */
    @PostMapping
    public ResponseEntity<OrderResponse> place(@Parameter(hidden = true) @AuthenticationPrincipal Jwt token,
                                               @RequestHeader("Idempotency-Key") String idempotencyKey,
                                               @Valid @RequestBody PlaceOrderRequest request) {
        OrderResponse placed = orderService.place(userId(token), idempotencyKey, request);
        return ResponseEntity.created(URI.create("/api/orders/" + placed.id())).body(placed);
    }

    @GetMapping("/{id}")
    public OrderResponse get(@Parameter(hidden = true) @AuthenticationPrincipal Jwt token, @PathVariable Long id) {
        return orderService.get(userId(token), id);
    }

    /** Always newest first; only page and size are used. */
    @GetMapping
    public PageResponse<OrderResponse> listMine(@Parameter(hidden = true) @AuthenticationPrincipal Jwt token,
                                                @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return orderService.listMine(userId(token), pageable);
    }

    /** POST, not DELETE: the order stays in the customer's history with status CANCELLED. */
    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@Parameter(hidden = true) @AuthenticationPrincipal Jwt token, @PathVariable Long id) {
        return orderService.cancel(userId(token), id);
    }

    /** User Service puts the user's id in the token's "sub" claim. */
    private static Long userId(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}

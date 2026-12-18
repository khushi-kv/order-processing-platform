package com.orderplatform.order.controller;

import com.orderplatform.order.config.JwtConfig;
import com.orderplatform.order.config.SecurityConfig;
import com.orderplatform.order.dto.OrderItemRequest;
import com.orderplatform.order.dto.OrderItemResponse;
import com.orderplatform.order.dto.OrderResponse;
import com.orderplatform.order.dto.PageResponse;
import com.orderplatform.order.dto.PlaceOrderRequest;
import com.orderplatform.order.entity.OrderStatus;
import com.orderplatform.order.exception.IdempotencyConflictException;
import com.orderplatform.order.exception.InvalidOrderStateException;
import com.orderplatform.order.exception.ResourceNotFoundException;
import com.orderplatform.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web layer only: OrderService is mocked, but tokens are really signed and really checked. */
@WebMvcTest(controllers = OrderController.class, properties = "app.jwt.secret=" + OrderControllerTest.SECRET)
@Import({SecurityConfig.class, JwtConfig.class})
class OrderControllerTest {

    static final String SECRET = "test-secret-that-is-at-least-32-characters-long";
    private static final String OTHER_SECRET = "another-secret-that-is-at-least-32-characters";
    private static final String ISSUER = "order-platform";

    private static final Long USER = 7L;
    private static final String KEY = "key-1";
    private static final String VALID = """
            {"items":[{"productId":1,"quantity":2}]}""";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @Test
    void placingAnOrderReturns201WithItsLocation() throws Exception {
        when(orderService.place(USER, KEY, new PlaceOrderRequest(List.of(new OrderItemRequest(1L, 2)))))
                .thenReturn(order(OrderStatus.CREATED, null));

        mockMvc.perform(post("/api/orders").header("Authorization", validToken()).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/orders/12"))
                .andExpect(jsonPath("$.status").value("CREATED"));
    }

    @Test
    void theUserComesFromTheTokenNotTheBody() throws Exception {
        when(orderService.place(eq(USER), eq(KEY), any())).thenReturn(order(OrderStatus.CREATED, null));

        // Only user 7 (the token) is stubbed, so using 99 from the body would fail
        mockMvc.perform(post("/api/orders").header("Authorization", validToken()).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":99,"status":"CONFIRMED","items":[{"productId":1,"quantity":2}]}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(7));
    }

    @Test
    void viewingOwnOrder() throws Exception {
        when(orderService.get(USER, 12L)).thenReturn(order(OrderStatus.CREATED, null));

        mockMvc.perform(get("/api/orders/12").header("Authorization", validToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(1));
    }

    @Test
    void listIsCappedAt100PerPage() throws Exception {
        when(orderService.listMine(eq(USER), argThat(page -> page.getPageNumber() == 1 && page.getPageSize() == 100)))
                .thenReturn(new PageResponse<>(List.of(order(OrderStatus.CREATED, null)), 1, 100, 101, 2));

        mockMvc.perform(get("/api/orders?page=1&size=5000").header("Authorization", validToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(12))
                .andExpect(jsonPath("$.totalElements").value(101));
    }

    @Test
    void cancellingReturnsTheCancelledOrder() throws Exception {
        when(orderService.cancel(USER, 12L)).thenReturn(order(OrderStatus.CANCELLED, "Cancelled by customer"));

        mockMvc.perform(post("/api/orders/12/cancel").header("Authorization", validToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("Cancelled by customer"));
    }

    @Test
    void aMissingOrSomeoneElsesOrderIs404() throws Exception {
        when(orderService.get(USER, 99L)).thenThrow(new ResourceNotFoundException("Order 99 not found"));

        mockMvc.perform(get("/api/orders/99").header("Authorization", validToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Order 99 not found"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.details").isArray());
    }

    @Test
    void cancellingAFinishedOrderIs409() throws Exception {
        when(orderService.cancel(USER, 12L))
                .thenThrow(new InvalidOrderStateException("Order 12 cannot move from CONFIRMED to CANCELLED"));

        mockMvc.perform(post("/api/orders/12/cancel").header("Authorization", validToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Order 12 cannot move from CONFIRMED to CANCELLED"));
    }

    @Test
    void cancellingWhileTheOrderChangesIs409() throws Exception {
        when(orderService.cancel(USER, 12L)).thenThrow(new ObjectOptimisticLockingFailureException("Order", 12L));

        mockMvc.perform(post("/api/orders/12/cancel").header("Authorization", validToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The order was just updated; please check it and try again"));
    }

    @Test
    void quantityZeroIs400AndSaysWhichField() throws Exception {
        mockMvc.perform(post("/api/orders").header("Authorization", validToken()).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"productId":1,"quantity":0}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.details[0]", startsWith("items[0].quantity:")));
        verifyNoInteractions(orderService);
    }

    @Test
    void tooManyOfOneProductAfterMergingIs400() throws Exception {
        when(orderService.place(eq(USER), eq(KEY), any())).thenThrow(new IllegalArgumentException("Quantity too high"));

        mockMvc.perform(post("/api/orders").header("Authorization", validToken()).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Quantity too high"));
    }

    @Test
    void placingWithoutAnIdempotencyKeyIs400AndSaysSo() throws Exception {
        mockMvc.perform(post("/api/orders").header("Authorization", validToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Idempotency-Key header is required"));
        verifyNoInteractions(orderService);
    }

    @Test
    void reusingAKeyForDifferentItemsIs409() throws Exception {
        when(orderService.place(eq(USER), eq(KEY), any())).thenThrow(new IdempotencyConflictException("Key already used"));

        mockMvc.perform(post("/api/orders").header("Authorization", validToken()).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Key already used"));
    }

    @Test
    void anUnexpectedErrorIs500WithoutInternalDetails() throws Exception {
        when(orderService.get(USER, 12L)).thenThrow(new IllegalStateException("secret database detail"));

        mockMvc.perform(get("/api/orders/12").header("Authorization", validToken()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    @ParameterizedTest
    @CsvSource({"POST,/api/orders", "GET,/api/orders", "GET,/api/orders/12", "POST,/api/orders/12/cancel"})
    void everyEndpointNeedsAToken(String method, String path) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), path)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.message").value("Authentication required"));
        verifyNoInteractions(orderService);
    }

    @Test
    void aTokenSignedWithAnotherSecretIs401() throws Exception {
        expectRejected(token(OTHER_SECRET, ISSUER, Instant.now().plusSeconds(3600)));
    }

    @Test
    void anExpiredTokenIs401() throws Exception {
        expectRejected(token(SECRET, ISSUER, Instant.now().minusSeconds(3600)));
    }

    @Test
    void aTokenFromAnotherIssuerIs401() throws Exception {
        expectRejected(token(SECRET, "someone-else", Instant.now().plusSeconds(3600)));
    }

    private void expectRejected(String token) throws Exception {
        mockMvc.perform(get("/api/orders").header("Authorization", token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid or expired token"));
        verifyNoInteractions(orderService);
    }

    private static String validToken() {
        return token(SECRET, ISSUER, Instant.now().plusSeconds(3600));
    }

    /** Same shape as User Service's tokens: HS256, with the user id in "sub". */
    private static String token(String secret, String issuer, Instant expiresAt) {
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        var claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(USER.toString())
                .issuedAt(expiresAt.minusSeconds(3600))
                .expiresAt(expiresAt)
                .claim("role", "CUSTOMER")
                .build();
        return "Bearer " + NimbusJwtEncoder.withSecretKey(key).build()
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private static OrderResponse order(OrderStatus status, String cancelReason) {
        Instant now = Instant.parse("2026-12-15T10:00:00Z");
        return new OrderResponse(12L, USER, status, null, cancelReason,
                List.of(new OrderItemResponse(1L, 2, null)), now, now);
    }
}

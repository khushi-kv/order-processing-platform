package com.orderplatform.product.controller;

import com.orderplatform.product.config.JwtConfig;
import com.orderplatform.product.config.SecurityConfig;
import com.orderplatform.product.dto.PageResponse;
import com.orderplatform.product.dto.ProductResponse;
import com.orderplatform.product.exception.DuplicateResourceException;
import com.orderplatform.product.service.ProductService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web layer only: real security and error handling, ProductService mocked. */
@WebMvcTest(controllers = ProductController.class,
        properties = "app.jwt.secret=test-secret-that-is-at-least-32-characters-long")
@Import({SecurityConfig.class, JwtConfig.class})
class ProductControllerTest {

    private static final String VALID = """
            {"name":"Keyboard","sku":"kb-100","price":1000.00,"stock":5}""";
    private static final ProductResponse KEYBOARD = new ProductResponse(1L, "Keyboard", "KB-100",
            new BigDecimal("1000.00"), 5, Instant.parse("2026-11-30T10:00:00Z"), Instant.parse("2026-11-30T10:00:00Z"));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @Test
    void anyoneCanListProducts() throws Exception {
        when(productService.list(any())).thenReturn(new PageResponse<>(List.of(KEYBOARD), 0, 20, 1, 1));

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("KB-100"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].version").doesNotExist());
    }

    @Test
    void anyoneCanGetOneProduct() throws Exception {
        when(productService.get(1L)).thenReturn(KEYBOARD);

        mockMvc.perform(get("/api/products/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Keyboard"));
    }

    @Test
    void adminCreatesAProductAndGets201WithItsLocation() throws Exception {
        when(productService.create(any())).thenReturn(KEYBOARD);

        mockMvc.perform(post("/api/products").with(admin()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/products/1"))
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void createWithoutATokenIs401() throws Exception {
        mockMvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(productService);
    }

    @Test
    void customerCannotCreate() throws Exception {
        mockMvc.perform(post("/api/products").with(customer()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isForbidden());
        verifyNoInteractions(productService);
    }

    @Test
    void invalidInputIs400WithOneDetailPerField() throws Exception {
        mockMvc.perform(post("/api/products").with(admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","sku":"kb-100","price":0,"stock":-1}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.details.length()").value(3))
                .andExpect(jsonPath("$.details", hasItem(org.hamcrest.Matchers.startsWith("price:"))));
        verifyNoInteractions(productService);
    }

    @Test
    void duplicateSkuIs409() throws Exception {
        when(productService.create(any())).thenThrow(new DuplicateResourceException("SKU KB-100 already exists"));

        mockMvc.perform(post("/api/products").with(admin()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("SKU KB-100 already exists"));
    }

    @Test
    void adminUpdatesAProduct() throws Exception {
        when(productService.update(eq(1L), any())).thenReturn(KEYBOARD);

        mockMvc.perform(put("/api/products/1").with(admin()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("KB-100"));
    }

    @Test
    void adminDeletesAProductAndGets204() throws Exception {
        mockMvc.perform(delete("/api/products/1").with(admin()))
                .andExpect(status().isNoContent());
        verify(productService).delete(1L);
    }

    @Test
    void customerCannotDelete() throws Exception {
        mockMvc.perform(delete("/api/products/1").with(customer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(productService);
    }

    private static RequestPostProcessor admin() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static RequestPostProcessor customer() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }
}

package com.orderplatform.product.config;

import com.orderplatform.product.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real security and error handling against a tiny stand-in controller, because the product
 * endpoints come in the next step.
 */
@WebMvcTest(controllers = SecurityAndErrorsTest.ProbeController.class,
        properties = "app.jwt.secret=test-secret-that-is-at-least-32-characters-long")
@Import({SecurityConfig.class, JwtConfig.class, SecurityAndErrorsTest.ProbeController.class})
class SecurityAndErrorsTest {

    @RestController
    static class ProbeController {

        @GetMapping("/api/products/{id}")
        String get() {
            throw new ResourceNotFoundException("Product 7 not found");
        }

        @PostMapping("/api/products")
        @PreAuthorize("hasRole('ADMIN')")
        String create() {
            return "created";
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void browsingNeedsNoTokenAndErrorsUseTheSharedFormat() throws Exception {
        mockMvc.perform(get("/api/products/7"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Product 7 not found"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.details").isArray());
    }

    @Test
    void writingWithoutATokenIs401() throws Exception {
        mockMvc.perform(post("/api/products"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void aBadTokenIs401() throws Exception {
        mockMvc.perform(post("/api/products").header("Authorization", "Bearer not-a-real-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid or expired token"));
    }

    @Test
    void aCustomerWritingIs403() throws Exception {
        mockMvc.perform(post("/api/products").with(jwt()
                        .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void anAdminWritingIsAllowed() throws Exception {
        mockMvc.perform(post("/api/products").with(jwt()
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk());
    }

    @Test
    void anUnknownUrlIs404InTheSharedFormat() throws Exception {
        mockMvc.perform(get("/api/nothing-here").with(jwt()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }
}

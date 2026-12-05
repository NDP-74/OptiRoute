package com.optiroute.backend.controller.transport;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.cors.CorsConfigurationSource;

import com.optiroute.backend.config.SecurityConfig;
import com.optiroute.backend.entity.transport.DashdocWebhookEvent;
import com.optiroute.backend.repository.transport.DashdocWebhookEventRepository;
import com.optiroute.backend.security.JwtAuthenticationFilter;
import com.optiroute.backend.security.JwtService;

@WebMvcTest(DashdocWebhookEventController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class DashdocWebhookEventApiTest {
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DashdocWebhookEventRepository repository;
    @MockitoBean
    private JwtService jwtService;
    @MockitoBean(name = "corsConfigurationSource")
    private CorsConfigurationSource corsConfigurationSource;

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/dashdoc/webhook-events"))
            .andExpect(status().is4xxClientError());
        verifyNoInteractions(repository);
    }

    @Test
    void returnsPageForAuthenticatedUser() throws Exception {
        var event = new DashdocWebhookEvent();
        event.setId(9007199254740993L);
        event.setPayload("{}");
        var pageable = PageRequest.of(0, 20);
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(event), pageable, 1));

        mvc.perform(get("/api/dashdoc/webhook-events?sort=STATUS&status=DONE&from=2026-11-01").with(user("test")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.events[0].id").value("9007199254740993"))
            .andExpect(jsonPath("$.events[0].payload").value("{}"))
            .andExpect(jsonPath("$.hasNext").value(false));
    }
}

package com.optiroute.backend.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.optiroute.backend.repository.driver.DriverRepository;

class DriverLoginControllerTest {

    private final DriverRepository drivers = mock(DriverRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new DriverLoginController(drivers)).build();
    }

    @Test
    void acceptsAnExistingLogin() throws Exception {
        when(drivers.existsByLogin("conducteur")).thenReturn(true);
        mvc.perform(post("/api/auth/driver-login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"login\":\" conducteur \"}"))
                .andExpect(status().isNoContent());
        verify(drivers).existsByLogin("conducteur");
    }

    @Test
    void rejectsAnUnknownLogin() throws Exception {
        mvc.perform(post("/api/auth/driver-login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"login\":\"inconnu\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsBlankOrMissingLogins() throws Exception {
        for (String body : new String[] {"{}", "{\"login\":\"   \"}", "{\"login\":\"" + "x".repeat(256) + "\"}"}) {
            mvc.perform(post("/api/auth/driver-login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(drivers);
    }

    @Test
    void endpointIsOnlyRegisteredWhenExplicitlyEnabled() {
        var context = new ApplicationContextRunner().withUserConfiguration(TestConfiguration.class);
        context.run(result -> assertThat(result).doesNotHaveBean(DriverLoginController.class));
        context.withPropertyValues("app.mobile.driver-login.enabled=true")
                .run(result -> assertThat(result).hasSingleBean(DriverLoginController.class));
    }

    @Configuration(proxyBeanMethods = false)
    @Import(DriverLoginController.class)
    static class TestConfiguration {
        @Bean
        DriverRepository driverRepository() {
            return mock(DriverRepository.class);
        }
    }
}

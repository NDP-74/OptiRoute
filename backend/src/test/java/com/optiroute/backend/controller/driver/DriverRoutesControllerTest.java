package com.optiroute.backend.controller.driver;

import com.optiroute.backend.config.SecurityConfig;
import com.optiroute.backend.dto.response.driver.DriverRoutesResponse;
import com.optiroute.backend.dto.response.driver.DriverRouteDetailResponse;
import com.optiroute.backend.security.JwtAuthenticationFilter;
import com.optiroute.backend.security.JwtService;
import com.optiroute.backend.service.driver.DriverRoutesService;
import com.optiroute.backend.type.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DriverRoutesController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class DriverRoutesControllerTest {
    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private DriverRoutesService service;
    @MockitoBean
    private JwtService jwtService;
    @MockitoBean(name = "corsConfigurationSource")
    private CorsConfigurationSource corsConfigurationSource;

    @Test
    void onlyDriversCanAccessTheirOwnList() throws Exception {
        mvc.perform(get("/api/mobile/routes")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/mobile/routes").with(user("operator").roles("OPERATOR")))
            .andExpect(status().isForbidden());
        verifyNoInteractions(service);

        var day = new DriverRoutesResponse.Day(LocalDate.of(2026, 12, 24),
            List.of(new DriverRoutesResponse.Route("9007199254740993", "Livraison")));
        when(service.getRoutes("driver")).thenReturn(new DriverRoutesResponse(day,
            new DriverRoutesResponse.Day(LocalDate.of(2026, 12, 25), List.of())));
        mvc.perform(get("/api/mobile/routes?driverId=99").with(user("driver").roles("DRIVER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.today.routes[0].id").value("9007199254740993"))
            .andExpect(jsonPath("$.today.routes[0].title").value("Livraison"))
            .andExpect(jsonPath("$.tomorrow.routes").isEmpty());
        verify(service).getRoutes("driver");
    }

    @Test
    void usesIdentityFromBearerToken() throws Exception {
        when(jwtService.extractLogin("driver-token")).thenReturn("driver");
        when(jwtService.extractRole("driver-token")).thenReturn(UserRole.DRIVER);
        var day = new DriverRoutesResponse.Day(LocalDate.of(2026, 12, 24), List.of());
        when(service.getRoutes("driver")).thenReturn(new DriverRoutesResponse(day, day));

        mvc.perform(get("/api/mobile/routes").header("Authorization", "Bearer driver-token"))
            .andExpect(status().isOk());

        verify(service).getRoutes("driver");
    }

    @Test
    void detailRequiresDriverRoleAndUsesAuthenticatedIdentity() throws Exception {
        mvc.perform(get("/api/mobile/routes/42")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/mobile/routes/42").with(user("operator").roles("OPERATOR")))
            .andExpect(status().isForbidden());
        verifyNoInteractions(service);

        when(service.getRoute("driver", 42L)).thenReturn(new DriverRouteDetailResponse(
            "42", "Livraison", "Départ", 45.75, 4.85,
            "Arrivée", 48.85, 2.35, 5400L, "encoded"));
        mvc.perform(get("/api/mobile/routes/42?driverId=99").with(user("driver").roles("DRIVER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value("42"))
            .andExpect(jsonPath("$.originAddress").value("Départ"))
            .andExpect(jsonPath("$.destinationAddress").value("Arrivée"))
            .andExpect(jsonPath("$.durationSeconds").value(5400))
            .andExpect(jsonPath("$.polyline").value("encoded"));
        verify(service).getRoute("driver", 42L);
    }
}

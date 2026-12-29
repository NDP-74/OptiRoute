package com.optiroute.backend.controller.fee;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import com.optiroute.backend.config.SecurityConfig;
import com.optiroute.backend.dto.fee.DriverFeeDtos.Overview;
import com.optiroute.backend.security.JwtAuthenticationFilter;
import com.optiroute.backend.security.JwtService;
import com.optiroute.backend.service.fee.DriverFeeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.cors.CorsConfigurationSource;

@WebMvcTest(DriverFeeController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class DriverFeeControllerTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private DriverFeeService service;
    @MockitoBean private JwtService jwtService;
    @MockitoBean(name = "corsConfigurationSource") private CorsConfigurationSource corsConfigurationSource;

    @Test
    void onlyDriverCanAccessOwnOverviewAndInvalidMonthIsRejected() throws Exception {
        mvc.perform(get("/api/mobile/fees?month=2026-12").with(user("operator").roles("OPERATOR")))
            .andExpect(status().isForbidden());
        when(service.overview("driver", YearMonth.of(2026, 12)))
            .thenReturn(new Overview(LocalDate.of(2026, 12, 29), List.of(), List.of(), List.of()));
        mvc.perform(get("/api/mobile/fees?month=2026-12&driverId=99").with(user("driver").roles("DRIVER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.today").value("2026-12-29"));
        mvc.perform(get("/api/mobile/fees?month=bad").with(user("driver").roles("DRIVER")))
            .andExpect(status().isBadRequest());
        verify(service).overview("driver", YearMonth.of(2026, 12));
    }
}

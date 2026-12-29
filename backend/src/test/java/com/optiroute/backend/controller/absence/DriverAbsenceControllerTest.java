package com.optiroute.backend.controller.absence;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.optiroute.backend.config.SecurityConfig;
import com.optiroute.backend.dto.absence.DriverAbsenceDtos.*;
import com.optiroute.backend.security.JwtAuthenticationFilter;
import com.optiroute.backend.security.JwtService;
import com.optiroute.backend.service.absence.DriverAbsenceService;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.cors.CorsConfigurationSource;
import java.time.LocalDate;
import java.util.List;

@WebMvcTest(DriverAbsenceController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class DriverAbsenceControllerTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private DriverAbsenceService service;
    @MockitoBean private JwtService jwtService;
    @MockitoBean(name = "corsConfigurationSource") private CorsConfigurationSource corsConfigurationSource;

    @Test
    void driverOnlyAndIdentityFromPrincipal() throws Exception {
        String payload = "{\"typeId\":4,\"startDate\":\"2026-12-27\",\"startPart\":\"MORNING\","
            + "\"endDate\":\"2026-12-27\",\"endPart\":\"MORNING\",\"driverId\":99}";
        mvc.perform(get("/api/mobile/absences")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/mobile/absences").with(user("operator").roles("OPERATOR"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/mobile/absences/requests").with(user("operator").roles("OPERATOR"))
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isForbidden());
        var date = LocalDate.of(2026, 12, 27);
        when(service.overview("driver")).thenReturn(new Overview(date, List.of(), List.of()));
        when(service.create(eq("driver"), any())).thenReturn(
            new Request("9", "CP", date, DayPart.MORNING, date, DayPart.MORNING, AbsenceStatus.PENDING,
                java.time.OffsetDateTime.parse("2026-12-27T10:00:00Z"), null));
        mvc.perform(get("/api/mobile/absences?driverId=99").with(user("driver").roles("DRIVER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.today").value("2026-12-27"))
            .andExpect(jsonPath("$.accounts").doesNotExist());
        mvc.perform(post("/api/mobile/absences/requests").with(user("driver").roles("DRIVER"))
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.createdAt").value("2026-12-27T10:00:00Z"))
            .andExpect(jsonPath("$.updatedAt").doesNotExist())
            .andExpect(jsonPath("$.decidedAt").doesNotExist());
        verify(service).overview("driver");
        verify(service).create(eq("driver"), any());
    }

    @Test
    void rejectsMissingOrInvalidParts() throws Exception {
        for (String part : new String[] {"null", "\"EVENING\""}) {
            String payload = "{\"typeId\":4,\"startDate\":\"2026-12-27\",\"startPart\":" + part
                + ",\"endDate\":\"2026-12-27\",\"endPart\":\"MORNING\"}";
            mvc.perform(post("/api/mobile/absences/requests").with(user("driver").roles("DRIVER"))
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }
}

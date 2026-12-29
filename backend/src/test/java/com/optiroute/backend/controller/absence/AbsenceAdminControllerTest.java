package com.optiroute.backend.controller.absence;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.optiroute.backend.config.SecurityConfig;
import com.optiroute.backend.dto.absence.AbsenceDtos.TypeResponse;
import com.optiroute.backend.dto.absence.AbsenceDtos.TypeInput;
import com.optiroute.backend.dto.absence.AbsenceDtos.DecisionInput;
import com.optiroute.backend.dto.absence.AbsenceDtos.RequestResponse;
import com.optiroute.backend.security.JwtAuthenticationFilter;
import com.optiroute.backend.security.JwtService;
import com.optiroute.backend.service.absence.AbsenceAdminService;
import com.optiroute.backend.type.absence.AbsenceDecision;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.cors.CorsConfigurationSource;

@WebMvcTest(AbsenceAdminController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class AbsenceAdminControllerTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private AbsenceAdminService service;
    @MockitoBean private JwtService jwtService;
    @MockitoBean(name = "corsConfigurationSource") private CorsConfigurationSource corsConfigurationSource;

    @Test
    void endpointsAreRestrictedToOperators() throws Exception {
        for (String endpoint : new String[] {"/api/absences/types", "/api/absences/requests"}) {
            mvc.perform(get(endpoint)).andExpect(status().is4xxClientError());
            mvc.perform(get(endpoint).with(user("driver").roles("DRIVER"))).andExpect(status().isForbidden());
            mvc.perform(get(endpoint).with(user("operator").roles("OPERATOR"))).andExpect(status().isOk());
        }
    }

    @Test
    void requestsKeepCreationDateButDoNotExposeDecisionMetadataOrUpdateDate() throws Exception {
        var createdAt = java.time.OffsetDateTime.parse("2026-12-29T10:00:00Z");
        when(service.getRequests()).thenReturn(java.util.List.of(
            new RequestResponse(7L, 3L, "Ada", "Martin", 4L, "Congés", null, null, null, null,
                com.optiroute.backend.type.absence.AbsenceStatus.APPROVED, createdAt, null)));
        mvc.perform(get("/api/absences/requests").with(user("operator").roles("OPERATOR")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].createdAt").value("2026-12-29T10:00:00Z"))
            .andExpect(jsonPath("$[0].updatedAt").doesNotExist())
            .andExpect(jsonPath("$[0].decidedAt").doesNotExist())
            .andExpect(jsonPath("$[0].decidedByLogin").doesNotExist());
    }

    @Test
    void typeRequiresPaidFlagAndReturnsIt() throws Exception {
        mvc.perform(post("/api/absences/types").with(user("operator").roles("OPERATOR"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Congés\"}")).andExpect(status().isBadRequest());
        when(service.createType(any())).thenReturn(new TypeResponse(3L, "Congés", true));
        mvc.perform(post("/api/absences/types").with(user("operator").roles("OPERATOR"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Congés\",\"paid\":true}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.paid").value(true))
            .andExpect(jsonPath("$.balanceKind").doesNotExist())
            .andExpect(jsonPath("$.active").doesNotExist());
    }

    @Test
    void updateRequiresOperatorAndValidLabelAndFlag() throws Exception {
        String payload = "{\"name\":\"Congés modifiés\",\"paid\":false}";
        mvc.perform(put("/api/absences/types/3").with(user("driver").roles("DRIVER"))
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isForbidden());
        for (String invalid : new String[] {
            "{\"name\":\"\",\"paid\":false}", "{\"name\":\"Congés\"}",
            "{\"name\":\"" + "x".repeat(101) + "\",\"paid\":true}"
        }) {
            mvc.perform(put("/api/absences/types/3").with(user("operator").roles("OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        }
        when(service.updateType(eq(3L), any())).thenReturn(new TypeResponse(3L, "Congés modifiés", false));
        mvc.perform(put("/api/absences/types/3").with(user("operator").roles("OPERATOR"))
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Congés modifiés")).andExpect(jsonPath("$.paid").value(false));
        verify(service).updateType(3L, new TypeInput("Congés modifiés", false));
    }

    @Test
    void deletionRequiresOperatorAndReturnsConflictForUsedType() throws Exception {
        mvc.perform(delete("/api/absences/types/3").with(user("driver").roles("DRIVER")))
            .andExpect(status().isForbidden());
        mvc.perform(delete("/api/absences/types/3").with(user("operator").roles("OPERATOR")))
            .andExpect(status().isNoContent());
        verify(service).deleteType(3L);
        doThrow(new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.CONFLICT, "Type utilisé")).when(service).deleteType(4L);
        mvc.perform(delete("/api/absences/types/4").with(user("operator").roles("OPERATOR")))
            .andExpect(status().isConflict());
    }

    @Test
    void decisionUsesAuthenticatedOperatorAndNeedsNoAccount() throws Exception {
        String payload = "{\"decision\":\"APPROVED\"}";
        mvc.perform(post("/api/absences/requests/7/decision").with(user("driver").roles("DRIVER"))
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isForbidden());
        mvc.perform(post("/api/absences/requests/7/decision?login=other").with(user("operator").roles("OPERATOR"))
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk());
        verify(service).decide(7L, "operator", new DecisionInput(AbsenceDecision.APPROVED, null));
    }

    @Test
    void decisionRejectsInvalidInput() throws Exception {
        for (String payload : new String[] {
            "{\"decision\":\"PENDING\"}", "{\"decision\":null}",
            "{\"decision\":\"REJECTED\",\"reason\":\"" + "x".repeat(501) + "\"}"
        }) {
            mvc.perform(post("/api/absences/requests/7/decision").with(user("operator").roles("OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest());
        }
        verify(service, never()).decide(any(), any(), any());
    }
}

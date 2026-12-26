package com.optiroute.backend.controller.absence;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.optiroute.backend.config.SecurityConfig;
import com.optiroute.backend.dto.absence.AbsenceDtos.TypeResponse;
import com.optiroute.backend.dto.absence.AbsenceDtos.RequestResponse;
import com.optiroute.backend.dto.absence.AbsenceDtos.DecisionInput;
import com.optiroute.backend.dto.absence.AbsenceDtos.DecisionPreview;
import com.optiroute.backend.security.JwtAuthenticationFilter;
import com.optiroute.backend.security.JwtService;
import com.optiroute.backend.service.absence.AbsenceAdminService;
import com.optiroute.backend.type.absence.BalanceKind;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.AbsenceDecision;
import java.math.BigDecimal;
import java.util.List;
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
        for (String endpoint : new String[] {"/api/absences/types", "/api/absences/requests", "/api/absences/accounts"}) {
            mvc.perform(get(endpoint)).andExpect(status().is4xxClientError());
            mvc.perform(get(endpoint).with(user("driver").roles("DRIVER"))).andExpect(status().isForbidden());
            mvc.perform(get(endpoint).with(user("operator").roles("OPERATOR"))).andExpect(status().isOk());
        }
        mvc.perform(post("/api/absences/types").with(user("driver").roles("DRIVER"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"CP\"}"))
            .andExpect(status().isForbidden());
        verify(service, times(1)).getRequests();
        verify(service, never()).createType(any());
    }

    @Test
    void validatesInvalidInputsBeforeCallingService() throws Exception {
        for (String payload : new String[] {
            "{\"driverId\":1,\"kind\":\"CP\",\"balance\":0.125}",
            "{\"driverId\":1,\"kind\":\"CP\",\"balance\":10000000}",
            "{\"driverId\":1,\"kind\":\"CP\",\"balance\":null}"
        }) {
            mvc.perform(post("/api/absences/accounts").with(user("operator").roles("OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest());
        }
        mvc.perform(put("/api/absences/accounts/1/balance").with(user("operator").roles("OPERATOR"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"balance\":0.5}")).andExpect(status().isBadRequest());
        verify(service, never()).createAccount(any());
        verify(service, never()).updateBalance(any(), any());
    }

    @Test
    void operatorCanCreateAnAbsenceType() throws Exception {
        when(service.createType(any())).thenReturn(new TypeResponse(3L, "Congés", true, BalanceKind.CP));
        mvc.perform(post("/api/absences/types").with(user("operator").roles("OPERATOR"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Congés\",\"balanceKind\":\"CP\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value("Congés"))
            .andExpect(jsonPath("$.balanceKind").value("CP"));
    }

    @Test
    void decisionRequiresOperatorAndUsesAuthenticatedLogin() throws Exception {
        String payload = "{\"decision\":\"REJECTED\",\"reason\":\"Effectif insuffisant\"}";
        mvc.perform(post("/api/absences/requests/7/decision").contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().is4xxClientError());
        mvc.perform(post("/api/absences/requests/7/decision").with(user("driver").roles("DRIVER"))
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isForbidden());
        when(service.decide(eq(7L), eq("operator"), any())).thenReturn(
            new RequestResponse(7L, 3L, "Ada", "Martin", 4L, "CP", null, null, null, null,
                AbsenceStatus.REJECTED, null, null, "operator", "Effectif insuffisant", null, null));
        mvc.perform(post("/api/absences/requests/7/decision?login=someone-else")
                .with(user("operator").roles("OPERATOR")).contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.decidedByLogin").value("operator"))
            .andExpect(jsonPath("$.decisionReason").value("Effectif insuffisant"));
        verify(service).decide(eq(7L), eq("operator"), any());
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

    @Test
    void previewAndTypeAssociationRequireOperator() throws Exception {
        String preview = "/api/absences/requests/7/preview";
        String association = "/api/absences/types/3/balance-kind";
        mvc.perform(get(preview).with(user("driver").roles("DRIVER"))).andExpect(status().isForbidden());
        mvc.perform(patch(association).with(user("driver").roles("DRIVER"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"balanceKind\":\"CP\"}"))
            .andExpect(status().isForbidden());
        when(service.preview(7L)).thenReturn(new DecisionPreview(new BigDecimal("1.5"), BalanceKind.CP, List.of()));
        when(service.associateTypeBalance(3L, BalanceKind.CP)).thenReturn(new TypeResponse(3L, "Congés", true, BalanceKind.CP));
        mvc.perform(get(preview).with(user("operator").roles("OPERATOR")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.days").value(1.5))
            .andExpect(jsonPath("$.balanceKind").value("CP"));
        mvc.perform(patch(association).with(user("operator").roles("OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"balanceKind\":\"CP\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.balanceKind").value("CP"));
        verify(service).preview(7L);
        verify(service).associateTypeBalance(3L, BalanceKind.CP);
    }

    @Test
    void approvalForwardsSelectedAccountAndVersion() throws Exception {
        mvc.perform(post("/api/absences/requests/7/decision").with(user("operator").roles("OPERATOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"APPROVED\",\"accountId\":12,\"accountVersion\":3}"))
            .andExpect(status().isOk());
        verify(service).decide(7L, "operator", new DecisionInput(AbsenceDecision.APPROVED, null, 12L, 3L));
    }
}

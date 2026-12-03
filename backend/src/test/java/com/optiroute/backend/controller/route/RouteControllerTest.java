package com.optiroute.backend.controller.route;

import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.optiroute.backend.dto.request.route.RouteRequest;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;

class RouteControllerTest {

    @Test
    void shouldRequestOnlyTheSelectedModeOrBothByDefault() throws Exception {
        RouteOptimizationService routing = mock(RouteOptimizationService.class);
        when(routing.calculateRoute(any(), nullable(GpsModeType.class))).thenReturn(new RoutesResponse());
        var mvc = MockMvcBuilders.standaloneSetup(new RouteController(routing)).build();

        mvc.perform(post("/api/routes/calculate").param("onlyMode", "CHEAPEST")
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(post("/api/routes/calculate")
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(post("/api/routes/calculate").param("onlyMode", "INVALID")
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());

        verify(routing).calculateRoute(any(RouteRequest.class), eq(GpsModeType.CHEAPEST));
        verify(routing).calculateRoute(any(RouteRequest.class), eq(null));
    }
}

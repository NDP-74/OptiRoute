package com.optiroute.backend.service.transport;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalTime;

final class PlanningSettingsTestSupport {
    private PlanningSettingsTestSupport() {
    }

    static PlanningSettingsService defaultSettings() {
        PlanningSettingsService service = mock(PlanningSettingsService.class);
        when(service.current()).thenReturn(new PlanningSettingsService.PlanningSettingsValues(
            LocalTime.of(5, 0), LocalTime.of(20, 0), 50));
        return service;
    }
}

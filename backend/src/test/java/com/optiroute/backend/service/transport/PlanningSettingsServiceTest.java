package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.optiroute.backend.dto.request.transport.UpdatePlanningSettingsRequest;
import com.optiroute.backend.dto.response.transport.PlanningSettingsResponse;
import com.optiroute.backend.entity.transport.PlanningSettings;
import com.optiroute.backend.repository.transport.PlanningSettingsRepository;

import jakarta.validation.Validation;

class PlanningSettingsServiceTest {
    private final PlanningSettingsRepository repository = mock(PlanningSettingsRepository.class);
    private final PlanningSettingsService service = new PlanningSettingsService(repository);

    @Test
    void updatesTheSingleGlobalSettingsRow() {
        PlanningSettings settings = new PlanningSettings();
        settings.setId(PlanningSettings.SINGLETON_ID);
        when(repository.findById(PlanningSettings.SINGLETON_ID)).thenReturn(Optional.of(settings));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var request = new UpdatePlanningSettingsRequest(LocalTime.of(6, 0), LocalTime.of(19, 30), 65, true);

        var response = service.update(request);

        assertEquals(LocalTime.of(6, 0), response.dayStartTime());
        assertEquals(LocalTime.of(19, 30), response.dayEndTime());
        assertEquals(65, response.shortDistanceParkingMaxDistanceKm());
        assertEquals(true, response.dashdocWebhookPaused());
        assertEquals(true, settings.getDashdocWebhookPaused());
        verify(repository).save(settings);
    }

    @Test
    void rejectsAnInvalidDayWindow() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        var request = new UpdatePlanningSettingsRequest(LocalTime.of(20, 0), LocalTime.of(5, 0), 50, false);

        assertFalse(validator.validate(request).isEmpty());
    }

    @Test
    void planningHoursUseTheHtmlTimeInputFormatInJson() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var request = mapper.readValue("""
            {"dayStartTime":"06:15","dayEndTime":"19:45","shortDistanceParkingMaxDistanceKm":60,"dashdocWebhookPaused":false}
            """, UpdatePlanningSettingsRequest.class);

        assertEquals(LocalTime.of(6, 15), request.dayStartTime());
        assertEquals("{\"dayStartTime\":\"06:15\",\"dayEndTime\":\"19:45\",\"shortDistanceParkingMaxDistanceKm\":60,\"dashdocWebhookPaused\":false}",
            mapper.writeValueAsString(new PlanningSettingsResponse(request.dayStartTime(), request.dayEndTime(),
                request.shortDistanceParkingMaxDistanceKm(), request.dashdocWebhookPaused())));
    }

    @Test
    void queueReadsThePersistedSettingOnEveryCheckAndRejectsMissingState() {
        PlanningSettings settings = new PlanningSettings();
        settings.setDashdocWebhookPaused(false);
        when(repository.findById(PlanningSettings.SINGLETON_ID)).thenReturn(Optional.of(settings));
        assertFalse(service.isDashdocWebhookPaused());
        settings.setDashdocWebhookPaused(true);
        assertEquals(true, service.isDashdocWebhookPaused());
        settings.setDashdocWebhookPaused(null);
        assertThrows(IllegalStateException.class, service::isDashdocWebhookPaused);
    }

    @Test
    void rejectsUpdateWithoutAnExplicitPauseSetting() {
        var request = new UpdatePlanningSettingsRequest(LocalTime.of(6, 0), LocalTime.of(20, 0), 50, null);
        assertFalse(Validation.buildDefaultValidatorFactory().getValidator().validate(request).isEmpty());
    }

    @Test
    void doesNotHideAnUninitializedSettingsTable() {
        when(repository.findById(PlanningSettings.SINGLETON_ID)).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, service::get);
    }
}

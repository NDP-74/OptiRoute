package com.optiroute.backend.service.absence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.optiroute.backend.dto.absence.DriverAbsenceDtos.Input;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.absence.AbsenceType;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.absence.AbsenceTypeRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.type.UserRole;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DriverAbsenceServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final AbsenceTypeRepository types = mock(AbsenceTypeRepository.class);
    private final AbsenceRequestRepository requests = mock(AbsenceRequestRepository.class);
    private final DriverAbsenceService service = new DriverAbsenceService(users, drivers, types, requests,
        Clock.fixed(Instant.parse("2026-12-26T23:30:00Z"), ZoneOffset.UTC));
    private final LocalDate today = LocalDate.of(2026, 12, 27);
    private final Driver driver = new Driver();
    private final AbsenceType type = new AbsenceType();

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setId(8L);
        user.setRole(UserRole.DRIVER);
        driver.setId(3L);
        driver.setIsActive(true);
        type.setId(4L);
        type.setName("CP");
        when(users.findByLogin("chauffeur")).thenReturn(Optional.of(user));
        when(drivers.findByUserId(8L)).thenReturn(Optional.of(driver));
        when(drivers.findByIdForUpdate(3L)).thenReturn(Optional.of(driver));
        when(types.findByIdForUpdate(4L)).thenReturn(Optional.of(type));
    }

    @Test
    void overviewUsesOnlyAuthenticatedDriverAndParisDate() {
        when(types.findAllByOrderByNameAsc()).thenReturn(List.of(type));
        when(requests.findByDriverIdOrderByCreatedAtDescIdDesc(3L)).thenReturn(List.of());

        var result = service.overview("chauffeur");
        assertEquals(today, result.today());
        assertEquals("4", result.types().getFirst().id());
        verify(requests).findByDriverIdOrderByCreatedAtDescIdDesc(3L);
    }

    @Test
    void createsHalfDayForAuthenticatedDriver() {
        when(requests.saveAndFlush(any())).thenAnswer(invocation -> {
            AbsenceRequest request = invocation.getArgument(0);
            request.setId(9L);
            return request;
        });
        var result = service.create("chauffeur", new Input(4L, today, DayPart.MORNING, today, DayPart.MORNING));

        assertEquals(AbsenceStatus.PENDING, result.status());
        assertEquals(DayPart.MORNING, result.endPart());
        verify(requests).overlaps(3L, List.of(AbsenceStatus.PENDING, AbsenceStatus.APPROVED),
            today, DayPart.MORNING, today, DayPart.MORNING, DayPart.MORNING, DayPart.AFTERNOON);
    }

    @Test
    void rejectsPastOrInvertedDatesAndDeletedType() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () -> service.create("chauffeur",
            new Input(4L, today.minusDays(1), DayPart.MORNING, today, DayPart.AFTERNOON))).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () -> service.create("chauffeur",
            new Input(4L, today, DayPart.AFTERNOON, today, DayPart.MORNING))).getStatusCode());
        when(types.findByIdForUpdate(4L)).thenReturn(Optional.empty());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () -> service.create("chauffeur",
            new Input(4L, today, DayPart.MORNING, today, DayPart.AFTERNOON))).getStatusCode());
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void rejectsOverlapAndInactiveDriver() {
        when(requests.overlaps(eq(3L), anyList(), any(), any(), any(), any(), any(), any())).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () -> service.create("chauffeur",
            new Input(4L, today, DayPart.MORNING, today, DayPart.AFTERNOON))).getStatusCode());
        driver.setIsActive(false);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> service.overview("chauffeur"))
            .getStatusCode());
        verify(requests, never()).saveAndFlush(any());
    }
}

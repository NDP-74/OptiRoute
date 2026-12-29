package com.optiroute.backend.service.fee;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import com.optiroute.backend.dto.fee.DriverFeeDtos.Decision;
import com.optiroute.backend.dto.fee.DriverFeeDtos.Input;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.fee.DriverFee;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.cost.CostParameterRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.fee.DriverFeeRepository;
import com.optiroute.backend.type.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DriverFeeServiceTest {
    private final DriverFeeRepository fees = mock(DriverFeeRepository.class);
    private final CostParameterRepository parameters = mock(CostParameterRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final DriverFeeService service = new DriverFeeService(fees, parameters, users, drivers,
        Clock.fixed(Instant.parse("2026-03-28T12:00:00Z"), ZoneOffset.UTC));
    private final Driver driver = new Driver();
    private final CostParameter parameter = new CostParameter();

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setId(8L);
        user.setRole(UserRole.DRIVER);
        driver.setId(3L);
        driver.setIsActive(true);
        parameter.setId(4L);
        parameter.setLabel("Repas");
        parameter.setActive(true);
        parameter.setRequiresDriverConfirmation(true);
        when(users.findByLogin("chauffeur")).thenReturn(Optional.of(user));
        when(drivers.findByUserId(8L)).thenReturn(Optional.of(driver));
        when(parameters.findById(4L)).thenReturn(Optional.of(parameter));
        when(fees.saveAndFlush(any())).thenAnswer(invocation -> {
            DriverFee fee = invocation.getArgument(0);
            fee.setId(9L);
            return fee;
        });
    }

    @Test
    void manualFeeIsConfirmedAndUsesParisCalendarMonth() {
        var result = service.create("chauffeur", new Input(4L, LocalDate.of(2026, 3, 27)));
        assertEquals(DriverFee.Origin.DRIVER, result.origin());
        assertEquals(DriverFee.Status.CONFIRMED, result.status());
        assertEquals("Repas", result.label());
        assertEquals(OffsetDateTime.parse("2026-04-28T13:00:00+02:00"), result.dueAt());
        assertEquals(result.createdAt(), result.respondedAt());
    }

    @Test
    void rejectsFutureDatesAndUnflaggedOrInactiveTypes() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
            () -> service.create("chauffeur", new Input(4L, LocalDate.of(2026, 3, 29)))).getStatusCode());
        parameter.setRequiresDriverConfirmation(false);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
            () -> service.create("chauffeur", new Input(4L, LocalDate.of(2026, 3, 28)))).getStatusCode());
        verify(fees, never()).saveAndFlush(any());
    }

    @Test
    void decisionRetainsFeeAndOnlyOwnerCanRespond() {
        DriverFee fee = new DriverFee();
        fee.setId(9L);
        fee.setDriver(driver);
        fee.setCostParameter(parameter);
        fee.setLabelSnapshot("Repas");
        fee.setActionDate(LocalDate.of(2026, 3, 27));
        fee.setCreatedAt(OffsetDateTime.parse("2026-03-28T10:00:00Z"));
        fee.setDueAt(OffsetDateTime.parse("2026-04-28T10:00:00Z"));
        fee.setOrigin(DriverFee.Origin.ESTIMATED);
        fee.setStatus(DriverFee.Status.PENDING);
        when(fees.findOwnedForUpdate(9L, 3L)).thenReturn(Optional.of(fee));

        assertEquals(DriverFee.Status.DENIED, service.decide("chauffeur", 9L, new Decision(DriverFee.Status.DENIED)).status());
        assertNotNull(fee.getRespondedAt());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
            () -> service.decide("chauffeur", 9L, new Decision(DriverFee.Status.CONFIRMED))).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
            () -> service.decide("chauffeur", 10L, new Decision(DriverFee.Status.CONFIRMED))).getStatusCode());
        verify(fees, never()).delete(any());
    }
}

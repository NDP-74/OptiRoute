package com.optiroute.backend.service.absence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.util.Optional;

import com.optiroute.backend.dto.absence.AbsenceDtos.*;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.absence.AbsenceType;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.absence.AbsenceTypeRepository;
import com.optiroute.backend.type.UserRole;
import com.optiroute.backend.type.absence.AbsenceDecision;
import com.optiroute.backend.type.absence.AbsenceStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class AbsenceAdminServiceTest {
    private final AbsenceTypeRepository types = mock(AbsenceTypeRepository.class);
    private final AbsenceRequestRepository requests = mock(AbsenceRequestRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AbsenceAdminService service = new AbsenceAdminService(types, requests, users);

    @Test
    void updatesLabelAndPaidFlagWithoutChangingTypeIdentity() {
        AbsenceType type = new AbsenceType();
        type.setId(4L);
        type.setName("Ancien");
        type.setPaid(true);
        when(types.findByIdForUpdate(4L)).thenReturn(Optional.of(type));
        when(types.saveAndFlush(type)).thenReturn(type);
        var result = service.updateType(4L, new TypeInput(" Nouveau ", false));
        assertEquals(4L, result.id());
        assertEquals("Nouveau", result.name());
        assertFalse(result.paid());
        verify(types).existsByNameIgnoreCaseAndIdNot("Nouveau", 4L);
        verifyNoInteractions(requests);
    }

    @Test
    void duplicateOrBlankLabelDoesNotModifyExistingType() {
        AbsenceType type = new AbsenceType();
        type.setName("Ancien");
        type.setPaid(true);
        when(types.findByIdForUpdate(4L)).thenReturn(Optional.of(type));
        when(types.existsByNameIgnoreCaseAndIdNot("Autre", 4L)).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
            service.updateType(4L, new TypeInput(" Autre ", false))).getStatusCode());
        assertThrows(IllegalArgumentException.class, () -> service.updateType(4L, new TypeInput("   ", false)));
        assertEquals("Ancien", type.getName());
        assertTrue(type.isPaid());
        verify(types, never()).saveAndFlush(any());
    }

    @Test
    void deletesUnusedTypeButPreservesTypesUsedByRequests() {
        AbsenceType type = new AbsenceType();
        when(types.findByIdForUpdate(4L)).thenReturn(Optional.of(type));
        when(requests.existsByAbsenceTypeId(4L)).thenReturn(true);
        var error = assertThrows(ResponseStatusException.class, () -> service.deleteType(4L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(types, never()).delete(any());
        when(requests.existsByAbsenceTypeId(4L)).thenReturn(false);
        service.deleteType(4L);
        verify(types).delete(type);
        verify(types).flush();
    }

    @Test
    void createsTypeWithPaidFlagAndRejectsDuplicate() {
        when(types.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var result = service.createType(new TypeInput(" Congé ", true));
        assertEquals("Congé", result.name());
        assertTrue(result.paid());
        assertFalse(service.createType(new TypeInput("Sans solde", false)).paid());
        when(types.existsByNameIgnoreCase("Congé")).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
            service.createType(new TypeInput(" Congé ", false))).getStatusCode());
    }

    @Test
    void approvesWeekendRequestWithoutAccountAndRejectsSecondDecision() {
        User operator = new User();
        operator.setLogin("operateur");
        operator.setRole(UserRole.OPERATOR);
        Driver driver = new Driver();
        driver.setId(7L);
        AbsenceType type = new AbsenceType();
        type.setName("Congé");
        AbsenceRequest request = new AbsenceRequest();
        request.setDriver(driver);
        request.setAbsenceType(type);
        request.setStartDate(LocalDate.of(2027, 1, 9));
        request.setEndDate(LocalDate.of(2027, 1, 10));
        var createdAt = java.time.OffsetDateTime.parse("2026-12-29T10:00:00Z");
        request.setCreatedAt(createdAt);
        when(users.findByLogin("operateur")).thenReturn(Optional.of(operator));
        when(requests.findByIdForUpdate(3L)).thenReturn(Optional.of(request));

        var approved = service.decide(3L, "operateur", new DecisionInput(AbsenceDecision.APPROVED, null));
        assertEquals(AbsenceStatus.APPROVED, approved.status());
        assertEquals(createdAt, approved.createdAt());
        verify(requests).saveAndFlush(request);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
            service.decide(3L, "operateur", new DecisionInput(AbsenceDecision.REJECTED, null))).getStatusCode());
    }

    @Test
    void rejectionRecordsReasonAndApprovalCannotHaveOne() {
        User operator = new User();
        operator.setRole(UserRole.OPERATOR);
        AbsenceRequest request = new AbsenceRequest();
        request.setDriver(new Driver());
        request.setAbsenceType(new AbsenceType());
        when(users.findByLogin("operator")).thenReturn(Optional.of(operator));
        when(requests.findByIdForUpdate(3L)).thenReturn(Optional.of(request));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () ->
            service.decide(3L, "operator", new DecisionInput(AbsenceDecision.APPROVED, "motif"))).getStatusCode());
        var rejected = service.decide(3L, "operator", new DecisionInput(AbsenceDecision.REJECTED, "  Indisponible  "));
        assertEquals(AbsenceStatus.REJECTED, rejected.status());
        assertEquals("Indisponible", rejected.decisionReason());
        operator.setRole(UserRole.DRIVER);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
            service.decide(3L, "operator", new DecisionInput(AbsenceDecision.REJECTED, null))).getStatusCode());
    }
}

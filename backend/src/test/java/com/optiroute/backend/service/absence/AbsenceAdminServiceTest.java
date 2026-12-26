package com.optiroute.backend.service.absence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import com.optiroute.backend.dto.absence.AbsenceDtos.*;
import com.optiroute.backend.entity.absence.LeaveAccount;
import com.optiroute.backend.entity.absence.AbsenceType;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.absence.AbsenceTypeRepository;
import com.optiroute.backend.repository.absence.LeaveAccountRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.type.absence.BalanceKind;
import com.optiroute.backend.type.absence.AbsenceDecision;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import com.optiroute.backend.type.UserRole;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class AbsenceAdminServiceTest {
    private final AbsenceTypeRepository types = mock(AbsenceTypeRepository.class);
    private final AbsenceRequestRepository requests = mock(AbsenceRequestRepository.class);
    private final LeaveAccountRepository accounts = mock(LeaveAccountRepository.class);
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AbsenceAdminService service = new AbsenceAdminService(types, requests, accounts, drivers, users);
    private final LocalDate start = LocalDate.of(2026, 6, 1);
    private final LocalDate end = LocalDate.of(2027, 5, 31);

    @Test
    void createsDecimalNegativeBalanceForExistingDriver() {
        Driver driver = new Driver();
        driver.setId(7L);
        driver.setFirstName("Ada");
        driver.setLastName("Martin");
        when(drivers.findByIdForUpdate(7L)).thenReturn(Optional.of(driver));
        when(accounts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.createAccount(new AccountInput(7L, BalanceKind.CP, start, end, new BigDecimal("-0.50")));

        assertEquals(new BigDecimal("-0.50"), result.balance());
        assertEquals(start, result.periodStart());
        verify(accounts).overlaps(7L, BalanceKind.CP, start, end);
    }

    @Test
    void rejectsInvalidPeriodsAndOverlaps() {
        assertThrows(IllegalArgumentException.class, () -> service.createAccount(
            new AccountInput(7L, BalanceKind.CP, end, start, BigDecimal.ZERO)));
        assertThrows(IllegalArgumentException.class, () -> service.createAccount(
            new AccountInput(7L, BalanceKind.RC, start, end, BigDecimal.ZERO)));
        when(drivers.findByIdForUpdate(7L)).thenReturn(Optional.of(new Driver()));
        when(accounts.overlaps(7L, BalanceKind.CP, start, end)).thenReturn(true);
        var ex = assertThrows(ResponseStatusException.class, () -> service.createAccount(
            new AccountInput(7L, BalanceKind.CP, start, end, BigDecimal.ZERO)));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void rejectsDuplicateRcAndStaleBalanceUpdate() {
        when(drivers.findByIdForUpdate(7L)).thenReturn(Optional.of(new Driver()));
        when(accounts.existsByDriverIdAndKind(7L, BalanceKind.RC)).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () -> service.createAccount(
            new AccountInput(7L, BalanceKind.RC, null, null, BigDecimal.ZERO))).getStatusCode());

        LeaveAccount account = new LeaveAccount();
        account.setVersion(2L);
        account.setBalance(BigDecimal.TEN);
        when(accounts.findById(1L)).thenReturn(Optional.of(account));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () -> service.updateBalance(
            1L, new BalanceInput(BigDecimal.ZERO, 1L))).getStatusCode());
        assertEquals(BigDecimal.TEN, account.getBalance());
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void updatesBalanceWithMatchingVersion() {
        Driver driver = new Driver();
        driver.setId(7L);
        LeaveAccount account = new LeaveAccount();
        account.setDriver(driver);
        account.setVersion(2L);
        account.setBalance(BigDecimal.TEN);
        when(accounts.findById(1L)).thenReturn(Optional.of(account));
        when(accounts.saveAndFlush(account)).thenReturn(account);

        var result = service.updateBalance(1L, new BalanceInput(new BigDecimal("0.50"), 2L));

        assertEquals(new BigDecimal("0.50"), result.balance());
        verify(accounts).saveAndFlush(account);
    }

    @Test
    void rejectsDuplicateTypeIgnoringCase() {
        when(types.existsByNameIgnoreCase("Congé")).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
            service.createType(new TypeInput(" Congé ", BalanceKind.CP))).getStatusCode());
        verify(types, never()).saveAndFlush(any());
    }

    @Test
    void acceptsPendingRequestAndDebitsSelectedAccount() {
        User operator = new User();
        operator.setLogin("operateur");
        operator.setRole(UserRole.OPERATOR);
        Driver driver = new Driver();
        driver.setId(7L);
        AbsenceType type = new AbsenceType();
        type.setId(4L);
        type.setName("CP");
        type.setBalanceKind(BalanceKind.CP);
        AbsenceRequest request = new AbsenceRequest();
        request.setId(3L);
        request.setDriver(driver);
        request.setAbsenceType(type);
        request.setStartDate(LocalDate.of(2027, 1, 8));
        request.setStartPart(com.optiroute.backend.type.absence.DayPart.AFTERNOON);
        request.setEndDate(LocalDate.of(2027, 1, 11));
        request.setEndPart(com.optiroute.backend.type.absence.DayPart.MORNING);
        LeaveAccount account = new LeaveAccount();
        account.setId(5L);
        account.setDriver(driver);
        account.setKind(BalanceKind.CP);
        account.setBalance(new BigDecimal("0.5"));
        account.setVersion(1L);
        when(users.findByLogin("operateur")).thenReturn(Optional.of(operator));
        when(requests.findByIdForUpdate(3L)).thenReturn(Optional.of(request));
        when(types.findByIdForUpdate(4L)).thenReturn(Optional.of(type));
        when(accounts.findForDebit(5L, 7L, BalanceKind.CP)).thenReturn(Optional.of(account));

        var approved = service.decide(3L, "operateur", new DecisionInput(AbsenceDecision.APPROVED, null, 5L, 1L));
        assertEquals(AbsenceStatus.APPROVED, approved.status());
        assertEquals("operateur", approved.decidedByLogin());
        assertNotNull(approved.decidedAt());
        assertEquals(0, new BigDecimal("1").compareTo(approved.debitedDays()));
        assertEquals(0, new BigDecimal("-0.5").compareTo(account.getBalance()));
        assertEquals(5L, approved.debitedAccountId());
        verify(requests).saveAndFlush(request);
    }

    @Test
    void rejectsPendingRequestWithoutChangingBalances() {
        User operator = new User();
        operator.setLogin("operateur");
        operator.setRole(UserRole.OPERATOR);
        Driver driver = new Driver();
        driver.setId(7L);
        AbsenceType type = new AbsenceType();
        type.setId(4L);
        AbsenceRequest request = new AbsenceRequest();
        request.setId(3L);
        request.setDriver(driver);
        request.setAbsenceType(type);
        when(users.findByLogin("operateur")).thenReturn(Optional.of(operator));
        when(requests.findByIdForUpdate(3L)).thenReturn(Optional.of(request));
        var rejected = service.decide(3L, "operateur", new DecisionInput(AbsenceDecision.REJECTED, "  Indisponible  ", null, null));
        assertEquals(AbsenceStatus.REJECTED, rejected.status());
        assertEquals("Indisponible", rejected.decisionReason());
        verifyNoInteractions(accounts);
    }

    @Test
    void rejectsAlreadyDecidedOrUnknownRequestsAndNonOperators() {
        User operator = new User();
        operator.setRole(UserRole.OPERATOR);
        when(users.findByLogin("operator")).thenReturn(Optional.of(operator));
        AbsenceRequest alreadyDecided = new AbsenceRequest();
        alreadyDecided.setStatus(AbsenceStatus.APPROVED);
        when(requests.findByIdForUpdate(3L)).thenReturn(Optional.of(alreadyDecided));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
            service.decide(3L, "operator", new DecisionInput(AbsenceDecision.REJECTED, null, null, null))).getStatusCode());
        assertThrows(EntityNotFoundException.class, () ->
            service.decide(99L, "operator", new DecisionInput(AbsenceDecision.APPROVED, null, null, null)));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () ->
            service.decide(3L, "operator", new DecisionInput(AbsenceDecision.APPROVED, "motif", null, null))).getStatusCode());
        operator.setRole(UserRole.DRIVER);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
            service.decide(3L, "operator", new DecisionInput(AbsenceDecision.APPROVED, null, null, null))).getStatusCode());
    }

    @Test
    void approvalRequiresPositiveCountAndCorrectCurrentAccount() {
        User operator = new User();
        operator.setRole(UserRole.OPERATOR);
        Driver driver = new Driver();
        driver.setId(7L);
        AbsenceType type = new AbsenceType();
        type.setId(4L);
        AbsenceRequest request = new AbsenceRequest();
        request.setId(3L);
        request.setDriver(driver);
        request.setAbsenceType(type);
        request.setStartDate(LocalDate.of(2027, 1, 9));
        request.setEndDate(LocalDate.of(2027, 1, 10));
        when(users.findByLogin("operator")).thenReturn(Optional.of(operator));
        when(requests.findByIdForUpdate(3L)).thenReturn(Optional.of(request));
        DecisionInput input = new DecisionInput(AbsenceDecision.APPROVED, null, 5L, 1L);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
            () -> service.decide(3L, "operator", input)).getStatusCode());
        request.setStartDate(LocalDate.of(2027, 1, 11));
        request.setEndDate(LocalDate.of(2027, 1, 11));
        request.setStartPart(DayPart.MORNING);
        request.setEndPart(DayPart.AFTERNOON);
        when(types.findByIdForUpdate(4L)).thenReturn(Optional.of(type));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
            () -> service.decide(3L, "operator", input)).getStatusCode());
        type.setBalanceKind(BalanceKind.CP);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
            () -> service.decide(3L, "operator", input)).getStatusCode());
        LeaveAccount account = new LeaveAccount();
        account.setVersion(2L);
        account.setBalance(BigDecimal.TEN);
        when(accounts.findForDebit(5L, 7L, BalanceKind.CP)).thenReturn(Optional.of(account));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
            () -> service.decide(3L, "operator", input)).getStatusCode());
        assertEquals(BigDecimal.TEN, account.getBalance());
        assertEquals(AbsenceStatus.PENDING, request.getStatus());
        verify(requests, never()).saveAndFlush(any());
    }
}

package com.optiroute.backend.service.absence;

import java.util.List;
import java.util.Objects;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.math.BigDecimal;

import com.optiroute.backend.dto.absence.AbsenceDtos.*;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.absence.AbsenceType;
import com.optiroute.backend.entity.absence.LeaveAccount;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.absence.AbsenceTypeRepository;
import com.optiroute.backend.repository.absence.LeaveAccountRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.type.absence.BalanceKind;
import com.optiroute.backend.type.absence.AbsenceDecision;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.UserRole;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AbsenceAdminService {
    private final AbsenceTypeRepository types;
    private final AbsenceRequestRepository requests;
    private final LeaveAccountRepository accounts;
    private final DriverRepository drivers;
    private final UserRepository users;

    public AbsenceAdminService(AbsenceTypeRepository types, AbsenceRequestRepository requests,
            LeaveAccountRepository accounts, DriverRepository drivers, UserRepository users) {
        this.types = types;
        this.requests = requests;
        this.accounts = accounts;
        this.drivers = drivers;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<TypeResponse> getTypes() {
        return types.findAllByOrderByNameAsc().stream().map(AbsenceAdminService::typeResponse).toList();
    }

    @Transactional
    public TypeResponse createType(TypeInput input) {
        String name = input.name().strip();
        if (name.isBlank()) throw new IllegalArgumentException("Le nom est obligatoire.");
        if (types.existsByNameIgnoreCase(name)) throw conflict("Ce type d'absence existe déjà.");
        AbsenceType type = new AbsenceType();
        type.setName(name);
        type.setBalanceKind(input.balanceKind());
        return typeResponse(types.saveAndFlush(type));
    }

    @Transactional
    public TypeResponse setTypeActive(Long id, boolean active) {
        AbsenceType type = types.findByIdForUpdate(id).orElseThrow(EntityNotFoundException::new);
        type.setActive(active);
        return typeResponse(type);
    }

    @Transactional
    public TypeResponse associateTypeBalance(Long id, BalanceKind kind) {
        AbsenceType type = types.findByIdForUpdate(id).orElseThrow(EntityNotFoundException::new);
        if (type.getBalanceKind() != null) throw conflict("Ce type possède déjà un compteur associé.");
        type.setBalanceKind(kind);
        return typeResponse(type);
    }

    @Transactional(readOnly = true)
    public List<RequestResponse> getRequests() {
        return requests.findAllByOrderByCreatedAtDescIdDesc().stream()
            .map(AbsenceAdminService::requestResponse).toList();
    }

    @Transactional(readOnly = true)
    public DecisionPreview preview(Long id) {
        AbsenceRequest request = requests.findById(id).orElseThrow(EntityNotFoundException::new);
        if (request.getStatus() != AbsenceStatus.PENDING) throw conflict("Cette demande a déjà été traitée. Actualisez la liste.");
        BalanceKind kind = request.getAbsenceType().getBalanceKind();
        BigDecimal days = WorkingDays.count(request.getStartDate(), request.getStartPart(), request.getEndDate(), request.getEndPart());
        var choices = kind == null ? List.<AccountResponse>of()
            : accounts.findByDriverIdOrderByPeriodStartDesc(request.getDriver().getId()).stream()
                .filter(account -> account.getKind() == kind).map(AbsenceAdminService::accountResponse).toList();
        return new DecisionPreview(days, kind, choices);
    }

    @Transactional
    public RequestResponse decide(Long id, String login, DecisionInput input) {
        var operator = users.findByLogin(login)
            .filter(user -> user.getRole() == UserRole.OPERATOR)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte opérateur introuvable."));
        String reason = input.reason() == null ? null : input.reason().strip();
        if (reason != null && reason.isBlank()) reason = null;
        if (input.decision() == AbsenceDecision.APPROVED && reason != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le motif est réservé au refus.");
        }
        AbsenceRequest request = requests.findByIdForUpdate(id).orElseThrow(EntityNotFoundException::new);
        if (request.getStatus() != AbsenceStatus.PENDING) throw conflict("Cette demande a déjà été traitée. Actualisez la liste.");
        if (input.decision() == AbsenceDecision.APPROVED) {
            BigDecimal days = WorkingDays.count(request.getStartDate(), request.getStartPart(), request.getEndDate(), request.getEndPart());
            if (days.signum() <= 0) throw conflict("Cette période ne contient aucun jour ouvré à décompter.");
            AbsenceType type = types.findByIdForUpdate(request.getAbsenceType().getId()).orElseThrow(EntityNotFoundException::new);
            if (type.getBalanceKind() == null) throw conflict("Associez d'abord un compteur à ce type d'absence.");
            if (input.accountId() == null || input.accountVersion() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sélectionnez un compteur et actualisez son solde.");
            }
            LeaveAccount account = accounts.findForDebit(input.accountId(), request.getDriver().getId(), type.getBalanceKind())
                .orElseThrow(() -> conflict("Le compteur sélectionné ne correspond pas à ce conducteur et à ce type."));
            if (!Objects.equals(account.getVersion(), input.accountVersion())) {
                throw conflict("Le solde a changé. Actualisez la demande avant de confirmer.");
            }
            BigDecimal remaining = account.getBalance().subtract(days);
            if (days.compareTo(new BigDecimal("9999999.99")) > 0
                    || remaining.abs().compareTo(new BigDecimal("9999999.99")) > 0) {
                throw conflict("Le montant dépasserait la limite du compteur.");
            }
            account.setBalance(remaining);
            request.setDebitedAccount(account);
            request.setDebitedDays(days);
            request.setStatus(AbsenceStatus.APPROVED);
        } else {
            if (input.accountId() != null || input.accountVersion() != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Un refus ne débite pas de compteur.");
            }
            request.setStatus(AbsenceStatus.REJECTED);
        }
        request.setDecidedBy(operator);
        request.setDecidedAt(OffsetDateTime.now(ZoneOffset.UTC));
        request.setDecisionReason(reason);
        requests.saveAndFlush(request);
        return requestResponse(request);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getAccounts() {
        return accounts.findAllByOrderByDriverLastNameAscDriverFirstNameAscPeriodStartDesc()
            .stream().map(AbsenceAdminService::accountResponse).toList();
    }

    @Transactional
    public AccountResponse createAccount(AccountInput input) {
        if (input.kind() == BalanceKind.CP) {
            if (input.periodStart() == null || input.periodEnd() == null
                    || input.periodStart().isAfter(input.periodEnd())) {
                throw new IllegalArgumentException("La période CP doit avoir un début et une fin valides.");
            }
        } else if (input.periodStart() != null || input.periodEnd() != null) {
            throw new IllegalArgumentException("Le compteur RC ne comporte pas de période.");
        }

        var driver = drivers.findByIdForUpdate(input.driverId()).orElseThrow(EntityNotFoundException::new);
        if (input.kind() == BalanceKind.RC && accounts.existsByDriverIdAndKind(input.driverId(), BalanceKind.RC)) {
            throw conflict("Ce conducteur possède déjà un compteur RC.");
        }
        if (input.kind() == BalanceKind.CP
                && accounts.overlaps(input.driverId(), BalanceKind.CP, input.periodStart(), input.periodEnd())) {
            throw conflict("Cette période CP chevauche un compteur existant.");
        }

        LeaveAccount account = new LeaveAccount();
        account.setDriver(driver);
        account.setKind(input.kind());
        account.setPeriodStart(input.periodStart());
        account.setPeriodEnd(input.periodEnd());
        account.setBalance(input.balance());
        return accountResponse(accounts.saveAndFlush(account));
    }

    @Transactional
    public AccountResponse updateBalance(Long id, BalanceInput input) {
        LeaveAccount account = accounts.findById(id).orElseThrow(EntityNotFoundException::new);
        if (!Objects.equals(account.getVersion(), input.version())) {
            throw conflict("Ce solde a été modifié. Rechargez la page avant de réessayer.");
        }
        account.setBalance(input.balance());
        try {
            return accountResponse(accounts.saveAndFlush(account));
        } catch (OptimisticLockingFailureException exception) {
            throw conflict("Ce solde a été modifié. Rechargez la page avant de réessayer.");
        }
    }

    private static TypeResponse typeResponse(AbsenceType type) {
        return new TypeResponse(type.getId(), type.getName(), type.isActive(), type.getBalanceKind());
    }

    private static RequestResponse requestResponse(AbsenceRequest request) {
        return new RequestResponse(request.getId(), request.getDriver().getId(),
            request.getDriver().getFirstName(), request.getDriver().getLastName(),
            request.getAbsenceType().getId(), request.getAbsenceType().getName(),
            request.getStartDate(), request.getStartPart(), request.getEndDate(), request.getEndPart(), request.getStatus(),
            request.getCreatedAt(), request.getDecidedAt(),
            request.getDecidedBy() == null ? null : request.getDecidedBy().getLogin(), request.getDecisionReason(),
            request.getDebitedAccount() == null ? null : request.getDebitedAccount().getId(), request.getDebitedDays());
    }

    private static AccountResponse accountResponse(LeaveAccount account) {
        return new AccountResponse(account.getId(), account.getDriver().getId(),
            account.getDriver().getFirstName(), account.getDriver().getLastName(),
            account.getKind(), account.getPeriodStart(), account.getPeriodEnd(),
            account.getBalance(), account.getVersion());
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}

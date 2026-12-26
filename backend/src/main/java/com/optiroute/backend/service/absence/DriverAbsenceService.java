package com.optiroute.backend.service.absence;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import com.optiroute.backend.dto.absence.DriverAbsenceDtos.*;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.absence.AbsenceTypeRepository;
import com.optiroute.backend.repository.absence.LeaveAccountRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.service.driver.DriverAccess;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DriverAbsenceService {
    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    private final UserRepository users;
    private final DriverRepository drivers;
    private final AbsenceTypeRepository types;
    private final LeaveAccountRepository accounts;
    private final AbsenceRequestRepository requests;
    private final Clock clock;

    @Autowired
    public DriverAbsenceService(UserRepository users, DriverRepository drivers, AbsenceTypeRepository types,
            LeaveAccountRepository accounts, AbsenceRequestRepository requests) {
        this(users, drivers, types, accounts, requests, Clock.system(ZONE));
    }

    DriverAbsenceService(UserRepository users, DriverRepository drivers, AbsenceTypeRepository types,
            LeaveAccountRepository accounts, AbsenceRequestRepository requests, Clock clock) {
        this.users = users;
        this.drivers = drivers;
        this.types = types;
        this.accounts = accounts;
        this.requests = requests;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Overview overview(String login) {
        Driver driver = DriverAccess.requireActive(login, users, drivers);
        return new Overview(today(),
            types.findByActiveTrueOrderByNameAsc().stream()
                .map(type -> new Type(type.getId().toString(), type.getName())).toList(),
            accounts.findByDriverIdOrderByPeriodStartDesc(driver.getId()).stream()
                .map(account -> new Account(account.getId().toString(), account.getKind(),
                    account.getPeriodStart(), account.getPeriodEnd(), account.getBalance())).toList(),
            requests.findByDriverIdOrderByCreatedAtDescIdDesc(driver.getId()).stream()
                .map(DriverAbsenceService::toResponse).toList());
    }

    @Transactional
    public Request create(String login, Input input) {
        Driver authenticatedDriver = DriverAccess.requireActive(login, users, drivers);
        if (input.startDate().isBefore(today())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La date de début est passée.");
        }
        if (input.startDate().isAfter(input.endDate())
                || (input.startDate().equals(input.endDate())
                    && input.startPart() == DayPart.AFTERNOON && input.endPart() == DayPart.MORNING)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La période demandée est invalide.");
        }

        Driver driver = drivers.findByIdForUpdate(authenticatedDriver.getId())
            .filter(value -> Boolean.TRUE.equals(value.getIsActive()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte chauffeur inactif."));
        var type = types.findByIdForUpdate(input.typeId())
            .filter(value -> value.isActive())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Ce type d'absence n'est plus disponible."));
        if (requests.overlaps(driver.getId(), List.of(AbsenceStatus.PENDING, AbsenceStatus.APPROVED),
                input.startDate(), input.startPart(), input.endDate(), input.endPart(),
                DayPart.MORNING, DayPart.AFTERNOON)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une demande en attente ou validée chevauche cette période.");
        }
        AbsenceRequest request = new AbsenceRequest();
        request.setDriver(driver);
        request.setAbsenceType(type);
        request.setStartDate(input.startDate());
        request.setStartPart(input.startPart());
        request.setEndDate(input.endDate());
        request.setEndPart(input.endPart());
        return toResponse(requests.saveAndFlush(request));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZONE));
    }

    private static Request toResponse(AbsenceRequest request) {
        return new Request(request.getId().toString(), request.getAbsenceType().getName(), request.getStartDate(),
            request.getStartPart(), request.getEndDate(), request.getEndPart(), request.getStatus(),
            request.getCreatedAt(), request.getDecisionReason());
    }
}

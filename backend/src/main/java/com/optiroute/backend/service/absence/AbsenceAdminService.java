package com.optiroute.backend.service.absence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.optiroute.backend.dto.absence.AbsenceDtos.*;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.absence.AbsenceType;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.absence.AbsenceTypeRepository;
import com.optiroute.backend.type.UserRole;
import com.optiroute.backend.type.absence.AbsenceDecision;
import com.optiroute.backend.type.absence.AbsenceStatus;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AbsenceAdminService {
    private final AbsenceTypeRepository types;
    private final AbsenceRequestRepository requests;
    private final UserRepository users;

    public AbsenceAdminService(AbsenceTypeRepository types, AbsenceRequestRepository requests, UserRepository users) {
        this.types = types;
        this.requests = requests;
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
        type.setPaid(input.paid());
        return typeResponse(types.saveAndFlush(type));
    }

    @Transactional
    public TypeResponse updateType(Long id, TypeInput input) {
        AbsenceType type = types.findByIdForUpdate(id).orElseThrow(EntityNotFoundException::new);
        String name = input.name().strip();
        if (name.isBlank()) throw new IllegalArgumentException("Le nom est obligatoire.");
        if (types.existsByNameIgnoreCaseAndIdNot(name, id)) throw conflict("Ce type d'absence existe déjà.");
        type.setName(name);
        type.setPaid(input.paid());
        return typeResponse(types.saveAndFlush(type));
    }

    @Transactional
    public void deleteType(Long id) {
        AbsenceType type = types.findByIdForUpdate(id).orElseThrow(EntityNotFoundException::new);
        if (requests.existsByAbsenceTypeId(id)) {
            throw conflict("Ce type de congés est utilisé par des demandes et ne peut pas être supprimé.");
        }
        types.delete(type);
        types.flush();
    }

    @Transactional(readOnly = true)
    public List<RequestResponse> getRequests() {
        return requests.findAllByOrderByCreatedAtDescIdDesc().stream()
            .map(AbsenceAdminService::requestResponse).toList();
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
        request.setStatus(input.decision() == AbsenceDecision.APPROVED ? AbsenceStatus.APPROVED : AbsenceStatus.REJECTED);
        request.setDecidedBy(operator);
        request.setDecidedAt(OffsetDateTime.now(ZoneOffset.UTC));
        request.setDecisionReason(reason);
        requests.saveAndFlush(request);
        return requestResponse(request);
    }

    private static TypeResponse typeResponse(AbsenceType type) {
        return new TypeResponse(type.getId(), type.getName(), type.isPaid());
    }

    private static RequestResponse requestResponse(AbsenceRequest request) {
        return new RequestResponse(request.getId(), request.getDriver().getId(),
            request.getDriver().getFirstName(), request.getDriver().getLastName(),
            request.getAbsenceType().getId(), request.getAbsenceType().getName(),
            request.getStartDate(), request.getStartPart(), request.getEndDate(), request.getEndPart(), request.getStatus(),
            request.getCreatedAt(), request.getDecidedAt(),
            request.getDecidedBy() == null ? null : request.getDecidedBy().getLogin(), request.getDecisionReason());
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}

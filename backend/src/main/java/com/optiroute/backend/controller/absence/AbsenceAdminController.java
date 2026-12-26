package com.optiroute.backend.controller.absence;

import java.util.List;
import java.security.Principal;

import com.optiroute.backend.dto.absence.AbsenceDtos.*;
import com.optiroute.backend.service.absence.AbsenceAdminService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/absences")
public class AbsenceAdminController {
    private final AbsenceAdminService service;

    public AbsenceAdminController(AbsenceAdminService service) {
        this.service = service;
    }

    @GetMapping("/types")
    public List<TypeResponse> getTypes() { return service.getTypes(); }

    @PostMapping("/types")
    @ResponseStatus(HttpStatus.CREATED)
    public TypeResponse createType(@Valid @RequestBody TypeInput input) { return service.createType(input); }

    @PatchMapping("/types/{id}/active")
    public TypeResponse setTypeActive(@PathVariable Long id, @Valid @RequestBody TypeActiveInput input) {
        return service.setTypeActive(id, input.active());
    }

    @PatchMapping("/types/{id}/balance-kind")
    public TypeResponse associateTypeBalance(@PathVariable Long id, @Valid @RequestBody TypeBalanceInput input) {
        return service.associateTypeBalance(id, input.balanceKind());
    }

    @GetMapping("/requests")
    public List<RequestResponse> getRequests() { return service.getRequests(); }

    @GetMapping("/requests/{id}/preview")
    public DecisionPreview preview(@PathVariable Long id) { return service.preview(id); }

    @PostMapping("/requests/{id}/decision")
    public RequestResponse decide(@PathVariable Long id, Principal principal, @Valid @RequestBody DecisionInput input) {
        return service.decide(id, principal.getName(), input);
    }

    @GetMapping("/accounts")
    public List<AccountResponse> getAccounts() { return service.getAccounts(); }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse createAccount(@Valid @RequestBody AccountInput input) { return service.createAccount(input); }

    @PutMapping("/accounts/{id}/balance")
    public AccountResponse updateBalance(@PathVariable Long id, @Valid @RequestBody BalanceInput input) {
        return service.updateBalance(id, input);
    }
}

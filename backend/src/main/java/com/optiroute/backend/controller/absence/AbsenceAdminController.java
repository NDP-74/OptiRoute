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

    @GetMapping("/requests")
    public List<RequestResponse> getRequests() { return service.getRequests(); }

    @PostMapping("/requests/{id}/decision")
    public RequestResponse decide(@PathVariable Long id, Principal principal, @Valid @RequestBody DecisionInput input) {
        return service.decide(id, principal.getName(), input);
    }

}

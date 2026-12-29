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

    @PutMapping("/types/{id}")
    public TypeResponse updateType(@PathVariable Long id, @Valid @RequestBody TypeInput input) {
        return service.updateType(id, input);
    }

    @DeleteMapping("/types/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteType(@PathVariable Long id) {
        service.deleteType(id);
    }

    @GetMapping("/requests")
    public List<RequestResponse> getRequests() { return service.getRequests(); }

    @PostMapping("/requests/{id}/decision")
    public RequestResponse decide(@PathVariable Long id, Principal principal, @Valid @RequestBody DecisionInput input) {
        return service.decide(id, principal.getName(), input);
    }

}

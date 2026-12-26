package com.optiroute.backend.controller.absence;

import java.security.Principal;

import com.optiroute.backend.dto.absence.DriverAbsenceDtos.*;
import com.optiroute.backend.service.absence.DriverAbsenceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/mobile/absences")
public class DriverAbsenceController {
    private final DriverAbsenceService service;

    public DriverAbsenceController(DriverAbsenceService service) {
        this.service = service;
    }

    @GetMapping
    public Overview overview(Principal principal) {
        return service.overview(principal.getName());
    }

    @PostMapping("/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public Request create(Principal principal, @Valid @RequestBody Input input) {
        return service.create(principal.getName(), input);
    }
}

package com.optiroute.backend.controller.fee;

import java.security.Principal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

import com.optiroute.backend.dto.fee.DriverFeeDtos.*;
import com.optiroute.backend.service.fee.DriverFeeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/mobile/fees")
public class DriverFeeController {
    private final DriverFeeService service;

    public DriverFeeController(DriverFeeService service) { this.service = service; }

    @GetMapping
    public Overview overview(Principal principal, @RequestParam String month) {
        return service.overview(principal.getName(), parseMonth(month));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Fee create(Principal principal, @Valid @RequestBody Input input) {
        return service.create(principal.getName(), input);
    }

    @PostMapping("/{id}/decision")
    public Fee decide(Principal principal, @PathVariable Long id, @Valid @RequestBody Decision input) {
        return service.decide(principal.getName(), id, input);
    }

    static YearMonth parseMonth(String value) {
        try {
            return YearMonth.parse(value);
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mois invalide (AAAA-MM attendu).");
        }
    }
}

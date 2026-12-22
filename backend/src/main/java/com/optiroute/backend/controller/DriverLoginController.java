package com.optiroute.backend.controller;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.repository.driver.DriverRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(name = "app.mobile.driver-login.enabled", havingValue = "true")
public class DriverLoginController {

    private final DriverRepository drivers;

    public DriverLoginController(DriverRepository drivers) {
        this.drivers = drivers;
    }

    @PostMapping("/driver-login")
    public ResponseEntity<Void> login(@Valid @RequestBody DriverLoginRequest request) {
        if (!drivers.existsByLogin(request.login().strip())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return ResponseEntity.noContent().build();
    }

    public record DriverLoginRequest(@NotBlank @Size(max = 255) String login) {}
}

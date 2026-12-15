package com.optiroute.backend.controller.transport;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.optiroute.backend.dto.request.transport.UpdatePlanningSettingsRequest;
import com.optiroute.backend.dto.response.transport.PlanningSettingsResponse;
import com.optiroute.backend.service.transport.PlanningSettingsService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/planning-settings")
@RequiredArgsConstructor
public class PlanningSettingsController {
    private final PlanningSettingsService settings;

    @GetMapping
    public PlanningSettingsResponse get() {
        return settings.get();
    }

    @PutMapping
    public PlanningSettingsResponse update(@Valid @RequestBody UpdatePlanningSettingsRequest request) {
        return settings.update(request);
    }
}

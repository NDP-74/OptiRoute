package com.optiroute.backend.controller.driver;

import com.optiroute.backend.dto.response.driver.DriverRoutesResponse;
import com.optiroute.backend.dto.response.driver.DriverRouteDetailResponse;
import com.optiroute.backend.service.driver.DriverRoutesService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@RestController
@RequestMapping("/api/mobile/routes")
public class DriverRoutesController {
    private final DriverRoutesService service;

    public DriverRoutesController(DriverRoutesService service) {
        this.service = service;
    }

    @GetMapping
    public DriverRoutesResponse getRoutes(Principal principal) {
        return service.getRoutes(principal.getName());
    }

    @GetMapping("/{routeId}")
    public DriverRouteDetailResponse getRoute(Principal principal, @PathVariable Long routeId) {
        return service.getRoute(principal.getName(), routeId);
    }
}

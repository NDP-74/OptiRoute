package com.optiroute.backend.controller.route;

import com.optiroute.backend.dto.request.route.RouteRequest;
import com.optiroute.backend.dto.response.route.RoutesResponse;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/routes")
public class RouteController {

    private final RouteOptimizationService routeOptimizationService;

    public RouteController(RouteOptimizationService routeOptimizationService) {
        this.routeOptimizationService = routeOptimizationService;
    }

    @PostMapping("/calculate")
    public RoutesResponse calculateRoute(@RequestBody RouteRequest request,
            @RequestParam(name = "onlyMode", required = false) GpsModeType onlyMode) {
        return routeOptimizationService.calculateRoute(request, onlyMode);
    }
}
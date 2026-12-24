package com.optiroute.backend.dto.response.driver;

public record DriverRouteDetailResponse(
    String id,
    String title,
    String originAddress,
    double originLat,
    double originLng,
    String destinationAddress,
    double destinationLat,
    double destinationLng,
    Long durationSeconds,
    String polyline
) {}

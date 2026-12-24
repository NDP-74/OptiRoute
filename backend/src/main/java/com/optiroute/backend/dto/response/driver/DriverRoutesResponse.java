package com.optiroute.backend.dto.response.driver;

import java.time.LocalDate;
import java.util.List;

public record DriverRoutesResponse(Day today, Day tomorrow) {
    public record Day(LocalDate date, List<Route> routes) {}

    public record Route(String id, String title) {}
}

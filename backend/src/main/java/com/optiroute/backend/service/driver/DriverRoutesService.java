package com.optiroute.backend.service.driver;

import com.optiroute.backend.dto.response.driver.DriverRoutesResponse;
import com.optiroute.backend.dto.response.driver.DriverRouteDetailResponse;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.type.UserRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
public class DriverRoutesService {
    private static final ZoneId PLANNING_ZONE = ZoneId.of("Europe/Paris");

    private final UserRepository users;
    private final DriverRepository drivers;
    private final RouteRepository routes;
    private final Clock clock;

    @Autowired
    public DriverRoutesService(UserRepository users, DriverRepository drivers, RouteRepository routes) {
        this(users, drivers, routes, Clock.system(PLANNING_ZONE));
    }

    DriverRoutesService(UserRepository users, DriverRepository drivers, RouteRepository routes, Clock clock) {
        this.users = users;
        this.drivers = drivers;
        this.routes = routes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DriverRoutesResponse getRoutes(String login) {
        Driver driver = requireActiveDriver(login);

        LocalDate today = LocalDate.now(clock.withZone(PLANNING_ZONE));
        OffsetDateTime start = startOfDay(today);
        OffsetDateTime end = startOfDay(today.plusDays(2));
        List<Route> assignedRoutes = routes.findDriverRoutesOverlapping(driver.getId(), start, end);

        return new DriverRoutesResponse(day(today, assignedRoutes), day(today.plusDays(1), assignedRoutes));
    }

    @Transactional(readOnly = true)
    public DriverRouteDetailResponse getRoute(String login, Long routeId) {
        Driver driver = requireActiveDriver(login);
        Route route = routes.findByIdAndDriverId(routeId, driver.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Itinéraire introuvable."));

        return new DriverRouteDetailResponse(route.getId().toString(), title(route),
            route.getOriginAddress(), route.getOriginLat(), route.getOriginLng(),
            route.getDestinationAddress(), route.getDestinationLat(), route.getDestinationLng(),
            route.getDurationSeconds(), route.getPolyline());
    }

    private Driver requireActiveDriver(String login) {
        var user = users.findByLogin(login)
            .filter(account -> account.getRole() == UserRole.DRIVER)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte chauffeur introuvable."));
        return drivers.findByUserId(user.getId())
            .filter(value -> Boolean.TRUE.equals(value.getIsActive()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte chauffeur inactif."));
    }

    private DriverRoutesResponse.Day day(LocalDate date, List<Route> routes) {
        OffsetDateTime start = startOfDay(date);
        OffsetDateTime end = startOfDay(date.plusDays(1));
        var result = routes.stream()
            .filter(route -> route.getDepartureStart().isBefore(end))
            .filter(route -> !(route.getArrivalStart() == null ? route.getDepartureStart() : route.getArrivalStart())
                .isBefore(start))
            .map(route -> new DriverRoutesResponse.Route(route.getId().toString(), title(route)))
            .toList();
        return new DriverRoutesResponse.Day(date, result);
    }

    private String title(Route route) {
        return route.getService().getName() == null || route.getService().getName().isBlank()
            ? (route.isEmptyTrip() ? "Trajet à vide" : "Trajet sans titre")
            : route.getService().getName();
    }

    private OffsetDateTime startOfDay(LocalDate date) {
        return date.atStartOfDay(PLANNING_ZONE).toOffsetDateTime();
    }
}

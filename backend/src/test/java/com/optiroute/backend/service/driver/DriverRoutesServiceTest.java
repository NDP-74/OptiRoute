package com.optiroute.backend.service.driver;

import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.type.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class DriverRoutesServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final RouteRepository routes = mock(RouteRepository.class);
    private final DriverRoutesService service = new DriverRoutesService(
        users, drivers, routes, Clock.fixed(Instant.parse("2026-03-29T10:00:00Z"), ZoneOffset.UTC));

    @Test
    void selectsOwnRoutesAndGroupsOverlappingDaysAcrossDaylightSaving() {
        User user = new User();
        user.setId(7L);
        user.setRole(UserRole.DRIVER);
        Driver driver = new Driver();
        driver.setId(13L);
        when(users.findByLogin("chauffeur")).thenReturn(Optional.of(user));
        when(drivers.findByUserId(7L)).thenReturn(Optional.of(driver));

        OffsetDateTime start = OffsetDateTime.parse("2026-03-29T00:00:00+01:00");
        OffsetDateTime end = OffsetDateTime.parse("2026-03-31T00:00:00+02:00");
        when(routes.findDriverRoutesOverlapping(13L, start, end)).thenReturn(List.of(
            route(1L, "En cours", "2026-03-28T20:00:00+01:00", "2026-03-29T08:00:00+02:00"),
            route(2L, "Deux jours", "2026-03-29T12:00:00+02:00", "2026-03-30T12:00:00+02:00"),
            route(3L, "Demain", "2026-03-30T14:00:00+02:00", null)));

        var result = service.getRoutes("chauffeur");

        assertEquals("2026-03-29", result.today().date().toString());
        assertEquals(List.of("En cours", "Deux jours"), result.today().routes().stream().map(r -> r.title()).toList());
        assertEquals(List.of("Deux jours", "Demain"), result.tomorrow().routes().stream().map(r -> r.title()).toList());
        assertEquals("2", result.tomorrow().routes().getFirst().id());
        verify(routes).findDriverRoutesOverlapping(13L, start, end);
    }

    @Test
    void refusesInactiveOrNonDriverAccountsWithoutQueryingRoutes() {
        User operator = new User();
        operator.setRole(UserRole.OPERATOR);
        when(users.findByLogin("operator")).thenReturn(Optional.of(operator));
        assertEquals(HttpStatus.FORBIDDEN,
            assertThrows(ResponseStatusException.class, () -> service.getRoutes("operator")).getStatusCode());

        User user = new User();
        user.setId(2L);
        user.setRole(UserRole.DRIVER);
        Driver inactive = new Driver();
        inactive.setIsActive(false);
        when(users.findByLogin("driver")).thenReturn(Optional.of(user));
        when(drivers.findByUserId(2L)).thenReturn(Optional.of(inactive));
        assertEquals(HttpStatus.FORBIDDEN,
            assertThrows(ResponseStatusException.class, () -> service.getRoutes("driver")).getStatusCode());
        verifyNoInteractions(routes);
    }

    @Test
    void returnsEmptyListsWhenNoRoutesAreAssigned() {
        User user = new User();
        user.setId(7L);
        user.setRole(UserRole.DRIVER);
        Driver driver = new Driver();
        driver.setId(13L);
        when(users.findByLogin("chauffeur")).thenReturn(Optional.of(user));
        when(drivers.findByUserId(7L)).thenReturn(Optional.of(driver));

        var result = service.getRoutes("chauffeur");

        assertEquals(List.of(), result.today().routes());
        assertEquals(List.of(), result.tomorrow().routes());
    }

    @Test
    void returnsOnlyTheAssignedRouteDetails() {
        User user = new User();
        user.setId(7L);
        user.setRole(UserRole.DRIVER);
        Driver driver = new Driver();
        driver.setId(13L);
        Route assigned = route(42L, "Livraison", "2026-03-29T12:00:00+02:00", null);
        assigned.setOriginAddress("Départ");
        assigned.setOriginLat(45.75);
        assigned.setOriginLng(4.85);
        assigned.setDestinationAddress("Arrivée");
        assigned.setDestinationLat(48.85);
        assigned.setDestinationLng(2.35);
        assigned.setDurationSeconds(5400L);
        assigned.setPolyline("encoded");
        when(users.findByLogin("chauffeur")).thenReturn(Optional.of(user));
        when(drivers.findByUserId(7L)).thenReturn(Optional.of(driver));
        when(routes.findByIdAndDriverId(42L, 13L)).thenReturn(Optional.of(assigned));

        var result = service.getRoute("chauffeur", 42L);

        assertEquals("42", result.id());
        assertEquals("Livraison", result.title());
        assertEquals("Départ", result.originAddress());
        assertEquals(45.75, result.originLat());
        assertEquals(4.85, result.originLng());
        assertEquals("Arrivée", result.destinationAddress());
        assertEquals(48.85, result.destinationLat());
        assertEquals(2.35, result.destinationLng());
        assertEquals(5400L, result.durationSeconds());
        assertEquals("encoded", result.polyline());
        assertEquals(HttpStatus.NOT_FOUND,
            assertThrows(ResponseStatusException.class, () -> service.getRoute("chauffeur", 99L)).getStatusCode());
        verify(routes).findByIdAndDriverId(99L, 13L);
        verify(routes, never()).findById(anyLong());
    }

    private static Route route(Long id, String title, String start, String end) {
        Service service = new Service();
        service.setName(title);
        Route route = new Route();
        route.setId(id);
        route.setService(service);
        route.setDepartureStart(OffsetDateTime.parse(start));
        route.setArrivalStart(end == null ? null : OffsetDateTime.parse(end));
        return route;
    }
}

package com.optiroute.backend.repository.transport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;

@EnabledIfEnvironmentVariable(named = "DASHDOC_WEBHOOK_TEST_URL",
    matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/dashdoc_webhook_test")
@DataJpaTest(properties = {
    "spring.datasource.url=${DASHDOC_WEBHOOK_TEST_URL}",
    "spring.datasource.username=${DASHDOC_WEBHOOK_TEST_USER:}",
    "spring.datasource.password=${DASHDOC_WEBHOOK_TEST_PASSWORD:}",
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RouteRepositoryPostgresTest {
    @Autowired private RouteRepository routes;
    @Autowired private TestEntityManager entities;

    @Test
    void detectsOnlyConflictingEmptyTripsAndExcludesTheGeneratedService() {
        Service service = entities.persistAndFlush(new Service());
        long driver = Long.MIN_VALUE + Math.abs(UUID.randomUUID().getMostSignificantBits() / 2);
        long tractor = driver + 1;
        OffsetDateTime start = OffsetDateTime.parse("2026-12-16T10:00:00Z");
        OffsetDateTime end = start.plusHours(1);
        Route route = new Route();
        route.setService(service);
        route.setDriverId(driver);
        route.setTractorId(tractor);
        route.setEmptyTrip(true);
        route.setDepartureStart(start);
        route.setArrivalStart(end);
        route.setDistanceMeters(0L);
        route.setDurationSeconds(0L);
        route.setPolyline("");
        entities.persistAndFlush(route);

        assertTrue(routes.existsConflictingEmptyTrip(false, service.getId(), driver, tractor, start, end));
        assertTrue(routes.existsConflictingEmptyTrip(false, service.getId(), driver + 2, tractor, start, end));
        assertTrue(routes.existsConflictingEmptyTrip(false, service.getId(), driver, tractor + 2, start, end));
        assertFalse(routes.existsConflictingEmptyTrip(true, service.getId(), driver, tractor, start, end));
        assertFalse(routes.existsConflictingEmptyTrip(false, service.getId(), driver + 2, tractor + 2, start, end));
        assertFalse(routes.existsConflictingEmptyTrip(false, service.getId(), driver, tractor, start.minusSeconds(1), end));
        assertFalse(routes.existsConflictingEmptyTrip(false, service.getId(), driver, tractor, start, end.plusSeconds(1)));
        route.setEmptyTrip(false);
        entities.flush();
        assertFalse(routes.existsConflictingEmptyTrip(false, service.getId(), driver, tractor, start, end));
    }
}

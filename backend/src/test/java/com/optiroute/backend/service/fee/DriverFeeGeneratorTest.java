package com.optiroute.backend.service.fee;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import com.optiroute.backend.dto.response.cost.AppliedCostResponse;
import com.optiroute.backend.dto.response.cost.CostCategoryResponse;
import com.optiroute.backend.dto.response.cost.TransportCostDetailsResponse;
import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.fee.DriverFee;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.repository.cost.CostParameterRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.fee.DriverFeeRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.service.transport.TransportCostService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

class DriverFeeGeneratorTest {
    @Test
    void createsOnlyFlaggedAppliedCostsAndMarksRouteProcessed() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        RouteRepository routes = mock(RouteRepository.class);
        DriverRepository drivers = mock(DriverRepository.class);
        CostParameterRepository parameters = mock(CostParameterRepository.class);
        DriverFeeRepository fees = mock(DriverFeeRepository.class);
        TransportCostService costs = mock(TransportCostService.class);
        var generator = new DriverFeeGenerator(jdbc, mock(TransactionTemplate.class), routes, drivers, parameters, fees, costs,
            "2026-03-01T10:00:00+01:00");

        CostParameter meal = new CostParameter();
        meal.setId(4L);
        meal.setLabel("Repas");
        when(parameters.findByActiveTrueAndRequiresDriverConfirmationTrueOrderByLabelAscIdAsc()).thenReturn(List.of(meal));
        when(jdbc.queryForList(anyString(), eq(Long.class), any(OffsetDateTime.class), any(OffsetDateTime.class))).thenReturn(List.of(77L));
        Driver driver = new Driver();
        driver.setId(3L);
        Route route = new Route();
        route.setId(77L);
        route.setDriverId(3L);
        route.setDepartureStart(OffsetDateTime.parse("2026-03-27T23:30:00Z"));
        when(routes.findById(77L)).thenReturn(Optional.of(route));
        when(drivers.findById(3L)).thenReturn(Optional.of(driver));
        var category = CostCategoryResponse.of(List.of(
            new AppliedCostResponse("Salaire", BigDecimal.TEN),
            new AppliedCostResponse("Repas", BigDecimal.ONE, 4L),
            new AppliedCostResponse("Repas", BigDecimal.ONE, 4L),
            new AppliedCostResponse("Autre", BigDecimal.ONE, 5L)));
        when(costs.calculate(route)).thenReturn(TransportCostDetailsResponse.of(
            CostCategoryResponse.empty(), category, CostCategoryResponse.empty()));

        AtomicReference<Long> selected = new AtomicReference<>();
        assertTrue(generator.generateNext(selected));
        assertEquals(77L, selected.get());
        ArgumentCaptor<DriverFee> saved = ArgumentCaptor.forClass(DriverFee.class);
        verify(fees).save(saved.capture());
        assertEquals(DriverFee.Origin.ESTIMATED, saved.getValue().getOrigin());
        assertEquals(DriverFee.Status.PENDING, saved.getValue().getStatus());
        assertEquals("2026-03-28", saved.getValue().getActionDate().toString());
        assertEquals(77L, saved.getValue().getSourceRouteId());
        verify(jdbc).queryForList(contains("r.fees_processed_at is null"), eq(Long.class),
            eq(OffsetDateTime.parse("2026-03-01T10:00:00+01:00")), any(OffsetDateTime.class));
        verify(jdbc).update(startsWith("update route set fees_processed_at"), any(OffsetDateTime.class), eq(77L));
    }

    @Test
    void doesNotProcessRoutesWithoutFlaggedParameters() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var generator = new DriverFeeGenerator(jdbc, mock(TransactionTemplate.class), mock(RouteRepository.class),
            mock(DriverRepository.class), mock(CostParameterRepository.class), mock(DriverFeeRepository.class),
            mock(TransportCostService.class), "2026-03-01T10:00:00+01:00");
        assertFalse(generator.generateNext(new AtomicReference<>()));
        verifyNoInteractions(jdbc);
    }

    @Test
    void marksExaminedRouteEvenWhenNoFeeApplies() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        RouteRepository routes = mock(RouteRepository.class);
        DriverRepository drivers = mock(DriverRepository.class);
        CostParameterRepository parameters = mock(CostParameterRepository.class);
        DriverFeeRepository fees = mock(DriverFeeRepository.class);
        TransportCostService costs = mock(TransportCostService.class);
        var generator = new DriverFeeGenerator(jdbc, mock(TransactionTemplate.class), routes, drivers, parameters, fees, costs,
            "2026-03-01T10:00:00+01:00");
        CostParameter parameter = new CostParameter();
        parameter.setId(4L);
        when(parameters.findByActiveTrueAndRequiresDriverConfirmationTrueOrderByLabelAscIdAsc()).thenReturn(List.of(parameter));
        when(jdbc.queryForList(anyString(), eq(Long.class), any(OffsetDateTime.class), any(OffsetDateTime.class))).thenReturn(List.of(77L));
        Route route = new Route();
        route.setId(77L);
        route.setDriverId(3L);
        when(routes.findById(77L)).thenReturn(Optional.of(route));
        when(drivers.findById(3L)).thenReturn(Optional.of(new Driver()));
        when(costs.calculate(route)).thenReturn(TransportCostDetailsResponse.of(
            CostCategoryResponse.empty(), CostCategoryResponse.empty(), CostCategoryResponse.empty()));

        assertTrue(generator.generateNext(new AtomicReference<>()));

        verifyNoInteractions(fees);
        verify(jdbc).update(startsWith("update route set fees_processed_at"), any(OffsetDateTime.class), eq(77L));
    }

    @Test
    void missingActivationDisablesGenerationAndInvalidDateFailsExplicitly() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TransactionTemplate transactions = mock(TransactionTemplate.class);
        RouteRepository routes = mock(RouteRepository.class);
        DriverRepository drivers = mock(DriverRepository.class);
        CostParameterRepository parameters = mock(CostParameterRepository.class);
        DriverFeeRepository fees = mock(DriverFeeRepository.class);
        TransportCostService costs = mock(TransportCostService.class);
        var generator = new DriverFeeGenerator(jdbc, transactions, routes, drivers, parameters, fees, costs, "");
        generator.generate();
        verifyNoInteractions(jdbc, transactions, parameters);
        assertThrows(IllegalArgumentException.class,
            () -> new DriverFeeGenerator(jdbc, transactions, routes, drivers, parameters, fees, costs, "2026-03-01"));
    }

    @Test
    void failedRouteIsDeferredWithoutBlockingTheNextRoute() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TransactionTemplate transactions = mock(TransactionTemplate.class);
        RouteRepository routes = mock(RouteRepository.class);
        DriverRepository drivers = mock(DriverRepository.class);
        CostParameterRepository parameters = mock(CostParameterRepository.class);
        DriverFeeRepository fees = mock(DriverFeeRepository.class);
        TransportCostService costs = mock(TransportCostService.class);
        var generator = new DriverFeeGenerator(jdbc, transactions, routes, drivers, parameters, fees, costs,
            "2026-03-01T10:00:00+01:00");
        CostParameter parameter = new CostParameter();
        parameter.setId(4L);
        when(parameters.findByActiveTrueAndRequiresDriverConfirmationTrueOrderByLabelAscIdAsc()).thenReturn(List.of(parameter));
        when(jdbc.queryForList(anyString(), eq(Long.class), any(OffsetDateTime.class), any(OffsetDateTime.class)))
            .thenReturn(List.of(77L), List.of());
        Route route = new Route();
        route.setId(77L);
        route.setDriverId(3L);
        when(routes.findById(77L)).thenReturn(Optional.of(route));
        when(drivers.findById(3L)).thenReturn(Optional.of(new Driver()));
        when(costs.calculate(route)).thenThrow(new IllegalStateException("échec de calcul"));
        when(transactions.execute(any())).thenAnswer(invocation -> {
            org.springframework.transaction.support.TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(org.springframework.transaction.TransactionStatus.class));
        });

        generator.generate();

        verify(jdbc).update(contains("fees_retry_at = current_timestamp"), eq(77L));
        verify(jdbc, times(2)).queryForList(anyString(), eq(Long.class), any(OffsetDateTime.class), any(OffsetDateTime.class));
        verifyNoInteractions(fees);
    }
}

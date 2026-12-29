package com.optiroute.backend.service.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.optiroute.backend.dto.response.cost.CostCategoryResponse;
import com.optiroute.backend.dto.response.cost.AppliedCostResponse;
import com.optiroute.backend.dto.response.cost.TransportCostDetailsResponse;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.transport.Service;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.absence.AbsenceType;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.cost.DriverCostService;
import com.optiroute.backend.service.cost.VehicleCostService;
import com.optiroute.backend.service.cost.WorkingDaysService;
import com.optiroute.backend.service.cost.CostParameterEngine;
import com.optiroute.backend.service.dashdoc.DashdocSnapshotService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper.SegmentTiming;
import com.optiroute.backend.type.RouteTimeMode;
import com.optiroute.backend.type.driver.DriverCostType;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import com.optiroute.backend.utils.MoneyUtils;

class TransportPlanningServiceTest {

    @Test
    void dailyCostsMatchPlanningTotalsAcrossTransportDaysAndWeekend() {
        RouteRepository routes = mock(RouteRepository.class);
        DriverRepository drivers = mock(DriverRepository.class);
        TractorRepository tractors = mock(TractorRepository.class);
        TransportCostService transportCosts = mock(TransportCostService.class);
        Route route = route(11L, 100_000L);
        route.setDriverId(9L);
        Driver driver = new Driver();
        driver.setId(9L);
        driver.setFirstName("Alice");
        driver.setLastName("Martin");
        driver.setCostType(DriverCostType.FIXED);
        driver.setAnnualSalary(new BigDecimal("26100.00"));
        Tractor unused = new Tractor();
        unused.setId(2L);
        unused.setRegistration("UNUSED");
        unused.setPurchaseCost(new BigDecimal("100.00"));
        unused.setDepreciationStartDate(LocalDate.parse("2026-01-01"));
        unused.setDepreciationEndDate(LocalDate.parse("2026-12-31"));
        when(routes.findByDepartureStartGreaterThanEqualAndDepartureStartLessThan(any(), any())).thenReturn(List.of(route));
        when(routes.findByDriverIdInAndDepartureStartGreaterThanEqualAndDepartureStartLessThan(eq(List.of(9L)), any(), any()))
            .thenReturn(List.of(route));
        when(routes.findByServiceIdIn(List.of(1L))).thenReturn(List.of(route));
        when(drivers.findAll()).thenReturn(List.of(driver));
        when(drivers.findAllById(List.of(9L))).thenReturn(List.of(driver));
        when(tractors.findAll()).thenReturn(List.of(unused));
        var emptyCategory = new CostCategoryResponse(List.of(), BigDecimal.ZERO);
        when(transportCosts.calculateAll(List.of(route))).thenReturn(List.of(
            new TransportCostDetailsResponse(emptyCategory, emptyCategory, emptyCategory, new BigDecimal("50.00"))));
        var workingDays = new WorkingDaysService();
        var costParameters = mock(CostParameterEngine.class);
        var subject = new TransportPlanningService(routes, drivers, transportCosts,
            new DriverCostService(workingDays, costParameters), tractors, mock(SemiTrailerRepository.class),
            new VehicleCostService(costParameters, workingDays), mock(DashdocSnapshotService.class), mock(EmptyTripService.class),
            mock(AbsenceRequestRepository.class));

        var start = LocalDate.parse("2026-10-29");
        var end = LocalDate.parse("2026-11-03");
        var response = subject.getPlanning(start, end, null, true, true);
        var salaries = response.drivers().getFirst().salaryByDay();
        assertEquals(5, salaries.size());
        assertEquals(0, salaries.get(start).compareTo(BigDecimal.ZERO));
        assertTrue(salaries.get(start.plusDays(1)).signum() > 0);
        assertEquals(0, salaries.get(start.plusDays(2)).compareTo(BigDecimal.ZERO));
        assertEquals(0, salaries.get(start.plusDays(3)).compareTo(BigDecimal.ZERO));
        assertTrue(salaries.get(start.plusDays(4)).signum() > 0);
        assertEquals(0, salaries.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
            .compareTo(response.drivers().getFirst().salaryForNonTransportDays()));
        var depreciation = response.unassignedVehicles().depreciationByDay();
        assertEquals(5, depreciation.size());
        assertEquals(0, depreciation.get(start.plusDays(2)).compareTo(BigDecimal.ZERO));
        assertEquals(0, depreciation.get(start.plusDays(3)).compareTo(BigDecimal.ZERO));
        assertEquals(0, depreciation.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
            .compareTo(response.unassignedVehicles().depreciationCost()));
        assertEquals(new BigDecimal("1.19"), response.unassignedVehicles().depreciationCost());

        var filtered = subject.getPlanning(start, end, List.of(9L), false, true);
        assertEquals(salaries, filtered.drivers().getFirst().salaryByDay());
        assertTrue(filtered.unassignedVehicles().registrations().isEmpty());
        assertTrue(filtered.unassignedVehicles().depreciationByDay().isEmpty());

        var ordinaryPlanning = subject.getPlanning(start, end);
        assertTrue(ordinaryPlanning.drivers().getFirst().salaryByDay().isEmpty());
        assertTrue(ordinaryPlanning.unassignedVehicles().depreciationByDay().isEmpty());
    }

    @Test
    void shouldAllocateServiceRevenueAcrossRouteDistances() {
        RouteRepository routes = mock(RouteRepository.class);
        DriverRepository drivers = mock(DriverRepository.class);
        TransportCostService transportCosts = mock(TransportCostService.class);
        TractorRepository tractors = mock(TractorRepository.class);
        SemiTrailerRepository semiTrailers = mock(SemiTrailerRepository.class);
        Route first = route(11L, 300_000L);
        Route second = route(12L, 500_000L);
        first.getService().setExternalSource("DASHDOC");
        first.getService().setExternalId("transport");
        second.setService(first.getService());
        first.setSegmentUid("first");
        second.setSegmentUid("second");
        first.setDepartureStart(OffsetDateTime.parse("2026-10-29T04:00:00+01:00"));
        first.setArrivalStart(OffsetDateTime.parse("2026-10-29T10:00:00+01:00"));
        second.setDepartureStart(OffsetDateTime.parse("2026-10-29T04:30:00+01:00"));
        second.setArrivalStart(OffsetDateTime.parse("2026-10-29T11:00:00+01:00"));
        var snapshots = mock(DashdocSnapshotService.class);
        when(snapshots.latest("transport")).thenReturn(java.util.Map.of(
            "first", new SegmentTiming("first", 0, first.getArrivalStart(), RouteTimeMode.ARRIVAL,
                null, null, first.getArrivalStart().minusHours(1), false, false),
            "second", new SegmentTiming("second", 1, second.getArrivalStart(), RouteTimeMode.ARRIVAL,
                null, null, second.getArrivalStart().minusHours(1), false, false)));
        first.setDriverId(9L);
        Driver visible = new Driver();
        visible.setId(9L);
        visible.setFirstName("Alice");
        visible.setLastName("Martin");
        when(routes.findByDepartureStartGreaterThanEqualAndDepartureStartLessThan(any(), any()))
            .thenReturn(List.of(first, second));
        when(routes.findByServiceIdIn(List.of(1L))).thenReturn(List.of(first, second));
        when(drivers.findAll()).thenReturn(List.of(visible));
        when(drivers.findAllById(List.of(9L))).thenReturn(List.of(visible));
        when(tractors.findAll()).thenReturn(List.of());
        when(semiTrailers.findAll()).thenReturn(List.of());
        var emptyCategory = new CostCategoryResponse(List.of(), BigDecimal.valueOf(0));
        when(transportCosts.calculateAll(List.of(first, second))).thenReturn(List.of(
            new TransportCostDetailsResponse(emptyCategory, emptyCategory, emptyCategory, BigDecimal.valueOf(100)),
            new TransportCostDetailsResponse(emptyCategory, emptyCategory, emptyCategory, BigDecimal.valueOf(200))
        ));

        EmptyTripService emptyTrips = mock(EmptyTripService.class);
        when(emptyTrips.warningsFor(any())).thenReturn(java.util.Map.of(11L, List.of("Liaison à vide en retard.")));
        when(emptyTrips.shiftedRouteIds(any())).thenReturn(java.util.Set.of(11L));
        TransportPlanningService subject = new TransportPlanningService(routes, drivers, transportCosts,
            mock(DriverCostService.class), tractors, semiTrailers, mock(VehicleCostService.class), snapshots,
            emptyTrips, mock(AbsenceRequestRepository.class));

        var response = subject.getPlanning(LocalDate.parse("2026-10-29"), LocalDate.parse("2026-10-31"));

        assertEquals(375.0, response.transports().get(0).revenue().doubleValue());
        assertEquals(List.of("Liaison à vide en retard."), response.transports().getFirst().warnings());
        assertEquals(List.of(), response.transports().getLast().warnings());
        assertEquals(true, response.transports().getFirst().scheduleAdjusted());
        assertEquals(false, response.transports().getLast().scheduleAdjusted());
        assertEquals(625.0, response.transports().get(1).revenue().doubleValue());
        assertEquals(1, response.transports().get(0).routeNumber());
        assertEquals(2, response.transports().get(0).routeCount());
        assertEquals(2, response.transports().get(1).routeNumber());
        assertEquals(2, response.transports().get(1).routeCount());
        assertEquals(100.0, response.transports().get(0).totalCost().doubleValue());
        assertEquals(200.0, response.transports().get(1).totalCost().doubleValue());
        assertEquals(1000.0, response.transports().stream().mapToDouble(transport -> transport.revenue().doubleValue()).sum());

        when(routes.findByDriverIdInAndDepartureStartGreaterThanEqualAndDepartureStartLessThan(eq(List.of(9L)), any(), any()))
            .thenReturn(List.of(first));
        when(transportCosts.calculateAll(List.of(first))).thenReturn(List.of(
            new TransportCostDetailsResponse(emptyCategory, emptyCategory, emptyCategory, BigDecimal.valueOf(100))
        ));
        var filtered = subject.getPlanning(LocalDate.parse("2026-10-29"), LocalDate.parse("2026-10-31"), List.of(9L), false);
        assertEquals(response.transports().subList(0, 1), filtered.transports());
        assertEquals(response.drivers(), filtered.drivers());

        first.setDepartureStart(first.getDepartureStart().plusHours(5));
        first.setArrivalStart(first.getArrivalStart().plusHours(5));
        when(emptyTrips.hasOverlapCorrection(any())).thenReturn(true);
        var corrected = subject.getPlanning(LocalDate.parse("2026-10-29"), LocalDate.parse("2026-10-31"));
        assertEquals(2, corrected.transports().getFirst().routeNumber());
        assertEquals(1, corrected.transports().getLast().routeNumber());
        assertEquals(100.0, corrected.transports().getFirst().totalCost().doubleValue());
    }

    @Test
    void vehiclesOnlyViewDoesNotTreatHiddenDriversVehiclesAsUnused() {
        RouteRepository routes = mock(RouteRepository.class);
        TransportCostService costs = mock(TransportCostService.class);
        DriverRepository drivers = mock(DriverRepository.class);
        TractorRepository tractors = mock(TractorRepository.class);
        Tractor assigned = new Tractor();
        assigned.setId(1L);
        assigned.setRegistration("ASSIGNED");
        Tractor unused = new Tractor();
        unused.setId(2L);
        unused.setRegistration("UNUSED");
        Driver hidden = new Driver();
        hidden.setId(5L);
        hidden.setTractor(assigned);
        when(drivers.findAll()).thenReturn(List.of(hidden));
        when(tractors.findAll()).thenReturn(List.of(assigned, unused));
        var subject = new TransportPlanningService(routes, drivers, costs, mock(DriverCostService.class),
            tractors, mock(SemiTrailerRepository.class), mock(VehicleCostService.class), null,
            mock(EmptyTripService.class), mock(AbsenceRequestRepository.class));

        var filtered = subject.getPlanning(LocalDate.parse("2026-10-29"), LocalDate.parse("2026-10-31"), List.of(), true);

        assertEquals(List.of("UNUSED"), filtered.unassignedVehicles().registrations());
        assertEquals(List.of(), filtered.drivers());
        assertEquals(List.of(), filtered.transports());
        verifyNoInteractions(routes, costs);
    }

    @Test
    void unpaidLeaveReducesDailyAndPeriodSalaryWithClippedDatesAndCombinedHalfDays() {
        var routes = mock(RouteRepository.class);
        var drivers = mock(DriverRepository.class);
        var leave = mock(AbsenceRequestRepository.class);
        var salaryCosts = mock(DriverCostService.class);
        Driver driver = new Driver();
        driver.setId(9L);
        driver.setFirstName("Alice");
        driver.setLastName("Martin");
        when(drivers.findAll()).thenReturn(List.of(driver));
        when(salaryCosts.calculateSalaryForPeriodExcludingDates(eq(driver), any(), any(), any()))
            .thenReturn(new BigDecimal("100.01"));
        LocalDate start = LocalDate.parse("2026-10-26");
        LocalDate end = start.plusDays(5);
        List<AbsenceRequest> absences = List.of(
            absence(driver, 1L, false, start.minusDays(1), DayPart.AFTERNOON, start.plusDays(1), DayPart.MORNING),
            absence(driver, 2L, true, start.plusDays(2), DayPart.MORNING, start.plusDays(2), DayPart.AFTERNOON),
            absence(driver, 3L, false, start.plusDays(3), DayPart.MORNING, start.plusDays(3), DayPart.MORNING),
            absence(driver, 4L, false, start.plusDays(3), DayPart.AFTERNOON, start.plusDays(3), DayPart.AFTERNOON));
        when(leave.findForPlanning(List.of(9L), AbsenceStatus.APPROVED, start, end)).thenReturn(absences);
        var subject = new TransportPlanningService(routes, drivers, mock(TransportCostService.class), salaryCosts,
            mock(TractorRepository.class), mock(SemiTrailerRepository.class), mock(VehicleCostService.class),
            mock(DashdocSnapshotService.class), mock(EmptyTripService.class), leave);

        var response = subject.getPlanning(start, end, null, false, true);
        var salaries = response.drivers().getFirst().salaryByDay();
        assertEquals(MoneyUtils.ZERO, salaries.get(start));
        assertEquals(new BigDecimal("50.01"), salaries.get(start.plusDays(1)));
        assertEquals(new BigDecimal("100.01"), salaries.get(start.plusDays(2)));
        assertEquals(MoneyUtils.ZERO, salaries.get(start.plusDays(3)));
        assertEquals(new BigDecimal("100.01"), salaries.get(start.plusDays(4)));
        assertEquals(new BigDecimal("250.03"), response.drivers().getFirst().salaryForNonTransportDays());
        assertEquals(4, response.absences().size());
        assertTrue(response.absences().get(1).paid());
        assertEquals(start.minusDays(1), response.absences().getFirst().startDate());
        assertEquals("Alice Martin", response.absences().getFirst().driverName());
        verify(leave).findForPlanning(List.of(9L), AbsenceStatus.APPROVED, start, end);

        var withoutDailyCosts = subject.getPlanning(start, end, null, false, false);
        assertEquals(new BigDecimal("250.03"), withoutDailyCosts.drivers().getFirst().salaryForNonTransportDays());
        assertTrue(withoutDailyCosts.drivers().getFirst().salaryByDay().isEmpty());
        assertTrue(subject.getPlanning(start, end, List.of(), false, true).absences().isEmpty());
    }

    @Test
    void leaveOnTransportDaysReducesOnlySalaryAndPreservesOtherCostsAndRevenue() {
        for (int mode = 0; mode < 3; mode++) {
            var routes = mock(RouteRepository.class);
            var drivers = mock(DriverRepository.class);
            var costs = mock(TransportCostService.class);
            var leave = mock(AbsenceRequestRepository.class);
            Route route = route(11L, 100_000L);
            route.setDriverId(9L);
            route.setDepartureStart(OffsetDateTime.parse("2026-10-28T23:30:00Z"));
            Driver driver = new Driver();
            driver.setId(9L);
            when(drivers.findAll()).thenReturn(List.of(driver));
            when(routes.findByDepartureStartGreaterThanEqualAndDepartureStartLessThan(any(), any())).thenReturn(List.of(route));
            when(routes.findByServiceIdIn(List.of(1L))).thenReturn(List.of(route));
            var driverCosts = CostCategoryResponse.of(List.of(
                new AppliedCostResponse(DriverCostService.SALARY_LABEL, new BigDecimal("100.01")),
                new AppliedCostResponse(DriverCostService.SALARY_LABEL, new BigDecimal("20.00"))));
            var vehicleCosts = new CostCategoryResponse(List.of(), new BigDecimal("30.00"));
            var structureCosts = new CostCategoryResponse(List.of(), new BigDecimal("40.00"));
            when(costs.calculateAll(List.of(route))).thenReturn(List.of(
                TransportCostDetailsResponse.of(vehicleCosts, driverCosts, structureCosts)));
            LocalDate start = LocalDate.parse("2026-10-29");
            LocalDate end = start.plusDays(1);
            when(leave.findForPlanning(List.of(9L), AbsenceStatus.APPROVED, start, end)).thenReturn(List.of(
                absence(driver, 1L, mode == 2, start, DayPart.MORNING, start,
                    mode == 1 ? DayPart.MORNING : DayPart.AFTERNOON)));
            var salaryCosts = mock(DriverCostService.class);
            when(salaryCosts.calculateSalaryForPeriodExcludingDates(eq(driver), any(), any(), any())).thenReturn(MoneyUtils.ZERO);
            var subject = new TransportPlanningService(routes, drivers, costs, salaryCosts,
                mock(TractorRepository.class), mock(SemiTrailerRepository.class), mock(VehicleCostService.class),
                mock(DashdocSnapshotService.class), mock(EmptyTripService.class), leave);

            var transport = subject.getPlanning(start, end, null, false, true).transports().getFirst();
            BigDecimal expectedDriverCost = new BigDecimal(mode == 0 ? "20.00" : mode == 1 ? "70.01" : "120.01");
            assertEquals(expectedDriverCost, transport.driverCost());
            assertEquals(expectedDriverCost.add(new BigDecimal("70.00")), transport.totalCost());
            assertEquals(new BigDecimal("30.00"), transport.vehicleCost());
            assertEquals(new BigDecimal("40.00"), transport.structureCost());
            assertEquals(new BigDecimal("1000.00"), transport.revenue());
        }
    }

    private AbsenceRequest absence(Driver driver, Long id, boolean paid, LocalDate start, DayPart startPart,
        LocalDate end, DayPart endPart) {
        AbsenceType type = new AbsenceType();
        type.setId(id);
        type.setName(paid ? "Congé payé" : "Sans solde");
        type.setPaid(paid);
        AbsenceRequest absence = new AbsenceRequest();
        absence.setId(id);
        absence.setDriver(driver);
        absence.setAbsenceType(type);
        absence.setStartDate(start);
        absence.setStartPart(startPart);
        absence.setEndDate(end);
        absence.setEndPart(endPart);
        absence.setStatus(AbsenceStatus.APPROVED);
        absence.setCreatedAt(OffsetDateTime.parse("2026-10-01T08:00:00Z"));
        return absence;
    }

    private Route route(Long routeId, long distanceMeters) {
        Service service = new Service();
        service.setId(1L);
        service.setName("Mission multi-jours");
        service.setRevenue(new BigDecimal("1000.00"));
        Route route = new Route();
        route.setId(routeId);
        route.setService(service);
        route.setDistanceMeters(distanceMeters);
        route.setDriverId(null);
        route.setDepartureStart(OffsetDateTime.parse("2026-10-29T08:00:00+02:00"));
        route.setArrivalStart(OffsetDateTime.parse("2026-10-29T12:00:00+02:00"));
        return route;
    }
}

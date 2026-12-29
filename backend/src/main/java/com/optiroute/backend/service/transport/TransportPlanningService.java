package com.optiroute.backend.service.transport;

import com.optiroute.backend.utils.MoneyUtils;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.stream.Collectors;

import com.optiroute.backend.dto.response.cost.TransportCostDetailsResponse;
import com.optiroute.backend.dto.response.cost.AppliedCostResponse;
import com.optiroute.backend.dto.response.transport.PlanningAbsenceResponse;
import com.optiroute.backend.dto.response.transport.PlanningDriverResponse;
import com.optiroute.backend.dto.response.transport.PlanningResponse;
import com.optiroute.backend.dto.response.transport.PlanningUnassignedVehicleResponse;
import com.optiroute.backend.dto.response.transport.PlanningUnassignedVehiclesResponse;
import com.optiroute.backend.dto.response.transport.TransportPlanningResponse;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.absence.AbsenceRequestRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.service.cost.DriverCostService;
import com.optiroute.backend.service.cost.VehicleCostService;
import com.optiroute.backend.service.dashdoc.DashdocSnapshotService;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TransportPlanningService {

    private final RouteRepository routeRepository;
    private final DriverRepository driverRepository;
    private final TransportCostService transportCostService;
    private final DriverCostService driverCostService;
    private final TractorRepository tractorRepository;
    private final SemiTrailerRepository semiTrailerRepository;
    private final VehicleCostService vehicleCostService;
    private final DashdocSnapshotService dashdocSnapshots;
    private final EmptyTripService emptyTrips;
    private final AbsenceRequestRepository absenceRequestRepository;

    // Récupére le planning des transports pour une plage de date
    private static final ZoneId PLANNING_ZONE = ZoneId.of("Europe/Paris");

    public PlanningResponse getPlanning(LocalDate startDate, LocalDate endDate) {
        return getPlanning(startDate, endDate, null, true);
    }

    public PlanningResponse getPlanning(LocalDate startDate, LocalDate endDate, List<Long> driverIds, boolean includeUnusedVehicles) {
        return getPlanning(startDate, endDate, driverIds, includeUnusedVehicles, false);
    }

    public PlanningResponse getPlanning(LocalDate startDate, LocalDate endDate, List<Long> driverIds, boolean includeUnusedVehicles, boolean includeDailyCosts) {
        if (endDate.isBefore(startDate) || endDate.isEqual(startDate)) {
            throw new IllegalArgumentException("endDate must be after startDate");
        }

        OffsetDateTime start = startDate.atStartOfDay(PLANNING_ZONE).toOffsetDateTime();
        OffsetDateTime end = endDate.atStartOfDay(PLANNING_ZONE).toOffsetDateTime();

        List<Route> routes = driverIds == null
            ? routeRepository.findByDepartureStartGreaterThanEqualAndDepartureStartLessThan(start, end)
            : driverIds.isEmpty() ? List.of()
            : routeRepository.findByDriverIdInAndDepartureStartGreaterThanEqualAndDepartureStartLessThan(driverIds, start, end);
        Map<Long, List<Route>> routesByServiceId = new HashMap<>();
        if (!routes.isEmpty()) {
            List<Long> serviceIds = routes.stream().map(route -> route.getService().getId()).distinct().toList();
            routeRepository.findByServiceIdIn(serviceIds).stream()
                .forEach(route -> routesByServiceId.computeIfAbsent(route.getService().getId(), ignored -> new ArrayList<>()).add(route));
            routesByServiceId.replaceAll((serviceId, serviceRoutes) ->
                DashdocRouteOrder.sorted(serviceRoutes.getFirst().getService(), serviceRoutes, dashdocSnapshots, emptyTrips));
        }

        List<TransportCostDetailsResponse> routeCosts = routes.isEmpty() ? List.of() : transportCostService.calculateAll(routes);
        Map<Long, TransportCostDetailsResponse> costsByRouteId = new HashMap<>();
        for (int index = 0; index < routes.size(); index++) {
            costsByRouteId.put(routes.get(index).getId(), routeCosts.get(index));
        }

        List<Driver> availableDrivers = driverIds == null || includeUnusedVehicles ? driverRepository.findAll()
            : driverIds.isEmpty() ? List.of() : driverRepository.findAllById(driverIds);
        Map<Long, Driver> driversById = availableDrivers.stream().collect(Collectors.toMap(Driver::getId, driver -> driver));
        List<Long> visibleDriverIds = driverIds == null ? new ArrayList<>(driversById.keySet()) : driverIds;
        List<AbsenceRequest> absences = visibleDriverIds.isEmpty() ? List.of()
            : absenceRequestRepository.findForPlanning(visibleDriverIds, AbsenceStatus.APPROVED, startDate, endDate);
        Map<Long, Map<LocalDate, Integer>> unpaidDaysByDriver = unpaidDays(absences, startDate, endDate);
        List<Tractor> allTractors = includeUnusedVehicles ? tractorRepository.findAll()
            : routes.isEmpty() ? List.of() : tractorRepository.findAllById(routes.stream().map(Route::getTractorId).filter(java.util.Objects::nonNull).distinct().toList());
        Map<Long, Tractor> tractorsById = allTractors.stream().collect(Collectors.toMap(Tractor::getId, tractor -> tractor));
        List<SemiTrailer> allSemiTrailers = includeUnusedVehicles ? semiTrailerRepository.findAll()
            : routes.isEmpty() ? List.of() : semiTrailerRepository.findAllById(routes.stream().map(Route::getSemiTrailerId).filter(java.util.Objects::nonNull).distinct().toList());
        Map<Long, SemiTrailer> semiTrailersById = allSemiTrailers.stream()
            .collect(Collectors.toMap(SemiTrailer::getId, semiTrailer -> semiTrailer));

        Map<Long, List<String>> emptyTripWarnings = emptyTrips.warningsFor(routes);
        Set<Long> shiftedRouteIds = emptyTrips.shiftedRouteIds(routes);
        List<TransportPlanningResponse> transports = routes.stream().map(route -> {
            var service = route.getService();
            TransportCostDetailsResponse costs = costsByRouteId.get(route.getId());
            List<Route> serviceRoutes = routesByServiceId.getOrDefault(service.getId(), List.of());
            int routeNumber = 1;
            for (int index = 0; index < serviceRoutes.size(); index++) {
                if (serviceRoutes.get(index).getId().equals(route.getId())) {
                    routeNumber = index + 1;
                    break;
                }
            }
            BigDecimal routeRevenue = ServiceRouteRevenueAllocator.allocate(service.getRevenue(), serviceRoutes, route);
            BigDecimal revenue = routeRevenue == null ? MoneyUtils.ZERO : routeRevenue;

            Driver driver = route.getDriverId() == null ? null : driversById.get(route.getDriverId());
            Tractor tractor = route.getTractorId() == null ? null : tractorsById.get(route.getTractorId());
            SemiTrailer semiTrailer = route.getSemiTrailerId() == null ? null : semiTrailersById.get(route.getSemiTrailerId());
            String tractorRegistration = tractor == null ? null : tractor.getRegistration();
            String semiTrailerRegistration = semiTrailer == null ? null : semiTrailer.getRegistration();

            List<String> warnings = emptyTripWarnings.getOrDefault(route.getId(), List.of());
            LocalDate salaryDate = route.getDepartureStart().atZoneSameInstant(PLANNING_ZONE).toLocalDate();
            double salaryFactor = salaryFactor(unpaidDaysByDriver.getOrDefault(route.getDriverId(), Map.of()), salaryDate);
            BigDecimal salary = costs.driver().costs().stream()
                .filter(cost -> DriverCostService.SALARY_LABEL.equals(cost.label()))
                .findFirst().map(AppliedCostResponse::amount).orElse(MoneyUtils.ZERO);
            BigDecimal salaryReduction = salaryFactor == 1 ? BigDecimal.ZERO
                : salary.subtract(MoneyUtils.round(MoneyUtils.multiply(salary, salaryFactor)));
            return new TransportPlanningResponse(service.getId(), route.getId(), routeNumber, serviceRoutes.size(),
                service.getName(), driver != null ? driver.getId() : null,
                driver != null ? driver.getFirstName() + " " + driver.getLastName() : null, tractorRegistration, semiTrailerRegistration,
                route.getDepartureStart(), route.getArrivalStart(),
                route.getOriginName(), route.getDestinationName(), route.isEmptyTrip(), costs.totalCost().subtract(salaryReduction),
                costs.driver().totalCost().subtract(salaryReduction), costs.structure().totalCost(),
                costs.vehicle().totalCost(), revenue, warnings, shiftedRouteIds.contains(route.getId()));
        }).toList();

        Map<Long, Set<LocalDate>> transportDatesByDriver = routes.stream().filter(route -> route.getDriverId() != null && route.getDepartureStart() != null)
            .collect(Collectors.groupingBy(Route::getDriverId,Collectors.mapping(route -> route.getDepartureStart().atZoneSameInstant(PLANNING_ZONE).toLocalDate(),Collectors.toSet())));

        var visibleDrivers = driverIds == null ? availableDrivers.stream() : driverIds.stream().map(driversById::get).filter(java.util.Objects::nonNull);
        List<PlanningDriverResponse> drivers = visibleDrivers
            .map(driver -> {
                Map<LocalDate, Integer> unpaidDays = unpaidDaysByDriver.getOrDefault(driver.getId(), Map.of());
                Set<LocalDate> transportDates = transportDatesByDriver.getOrDefault(driver.getId(), Set.of());
                Map<LocalDate, BigDecimal> dailySalary = includeDailyCosts || !unpaidDays.isEmpty()
                    ? salaryByDay(driver, startDate, endDate, transportDates, unpaidDays) : Map.of();
                BigDecimal salary = unpaidDays.isEmpty()
                    ? driverCostService.calculateSalaryForPeriodExcludingDates(driver, startDate, endDate, transportDates)
                    : MoneyUtils.sum(dailySalary.values(), amount -> amount);
                return new PlanningDriverResponse(driver.getId(), driver.getFirstName() + " " + driver.getLastName(),
                driver.getTractor() != null ? driver.getTractor().getRegistration() : null, driver.getSemiTrailer() != null ? driver.getSemiTrailer().getRegistration() : null,
                salary,
                driver.getCostType(), driver.getDriverType(),
                includeDailyCosts ? dailySalary : Map.of());
            })
            .toList();

        PlanningUnassignedVehiclesResponse unassignedVehicles = includeUnusedVehicles
            ? buildUnassignedVehicles(availableDrivers, allTractors, allSemiTrailers, startDate, endDate, includeDailyCosts)
            : new PlanningUnassignedVehiclesResponse(List.of(), MoneyUtils.ZERO, List.of(), Map.of());

        List<PlanningAbsenceResponse> planningAbsences = absences.stream().map(absence -> new PlanningAbsenceResponse(
            absence.getId(), absence.getDriver().getId(),
            absence.getDriver().getFirstName() + " " + absence.getDriver().getLastName(),
            absence.getAbsenceType().getName(), absence.getAbsenceType().isPaid(),
            absence.getStartDate(), absence.getStartPart(), absence.getEndDate(), absence.getEndPart(),
            absence.getCreatedAt())).toList();
        return new PlanningResponse(transports, drivers, unassignedVehicles, planningAbsences);
    }

    private Map<Long, Map<LocalDate, Integer>> unpaidDays(List<AbsenceRequest> absences, LocalDate start, LocalDate end) {
        Map<Long, Map<LocalDate, Integer>> result = new HashMap<>();
        for (AbsenceRequest absence : absences) {
            if (absence.getAbsenceType().isPaid()) continue;
            Map<LocalDate, Integer> days = result.computeIfAbsent(absence.getDriver().getId(), ignored -> new HashMap<>());
            LocalDate first = absence.getStartDate().isBefore(start) ? start : absence.getStartDate();
            for (LocalDate day = first; day.isBefore(end) && !day.isAfter(absence.getEndDate()); day = day.plusDays(1)) {
                // Un bit par demi-journée permet de cumuler les congés sans compter deux fois la même moitié.
                int parts = 3;
                if (day.equals(absence.getStartDate()) && absence.getStartPart() == DayPart.AFTERNOON) parts &= 2;
                if (day.equals(absence.getEndDate()) && absence.getEndPart() == DayPart.MORNING) parts &= 1;
                days.merge(day, parts, (firstParts, secondParts) -> firstParts | secondParts);
            }
        }
        return result;
    }

    private double salaryFactor(Map<LocalDate, Integer> unpaidDays, LocalDate day) {
        return 1 - Integer.bitCount(unpaidDays.getOrDefault(day, 0)) / 2.0;
    }

    private Map<LocalDate, BigDecimal> salaryByDay(Driver driver, LocalDate start, LocalDate end,
        Set<LocalDate> excludedDates, Map<LocalDate, Integer> unpaidDays) {
        Map<LocalDate, BigDecimal> result = new LinkedHashMap<>();
        for (LocalDate day = start; day.isBefore(end); day = day.plusDays(1)) {
            BigDecimal salary = driverCostService.calculateSalaryForPeriodExcludingDates(driver, day, day.plusDays(1), excludedDates);
            double factor = salaryFactor(unpaidDays, day);
            result.put(day, factor == 1 ? salary : MoneyUtils.round(MoneyUtils.multiply(salary, factor)));
        }
        return result;
    }

    // Véhicules non affectés à un conducteur, avec leur coût d'amortissement cumulé
    // pour la période sélectionnée
    private PlanningUnassignedVehiclesResponse buildUnassignedVehicles(
        List<Driver> allDrivers,
        List<Tractor> allTractors,
        List<SemiTrailer> allSemiTrailers,
        LocalDate startDate,
        LocalDate endDate,
        boolean includeDailyCosts
    ) {
        Set<Long> assignedTractorIds = allDrivers.stream().map(Driver::getTractor).filter(java.util.Objects::nonNull).map(Tractor::getId).collect(Collectors.toSet());
        Set<Long> assignedSemiTrailerIds = allDrivers.stream().map(Driver::getSemiTrailer).filter(java.util.Objects::nonNull).map(SemiTrailer::getId).collect(Collectors.toSet());

        List<Tractor> unassignedTractors = allTractors.stream().filter(tractor -> !assignedTractorIds.contains(tractor.getId())).toList();
        List<SemiTrailer> unassignedSemiTrailers = allSemiTrailers.stream().filter(semiTrailer -> !assignedSemiTrailerIds.contains(semiTrailer.getId())).toList();

        List<PlanningUnassignedVehicleResponse> vehicles = new java.util.ArrayList<>();
        unassignedTractors.forEach(tractor -> vehicles.add(new PlanningUnassignedVehicleResponse(tractor.getRegistration(),
            vehicleCostService.calculateDepreciationForPeriod(tractor.getPurchaseCost(),tractor.getDepreciationStartDate(),tractor.getDepreciationEndDate(),startDate,endDate))));
        unassignedSemiTrailers.forEach(semiTrailer -> vehicles.add(new PlanningUnassignedVehicleResponse(semiTrailer.getRegistration(), vehicleCostService
            .calculateDepreciationForPeriod(semiTrailer.getPurchaseCost(),semiTrailer.getDepreciationStartDate(),semiTrailer.getDepreciationEndDate(),startDate,endDate))));

        List<String> registrations = vehicles.stream().map(PlanningUnassignedVehicleResponse::registration).toList();
        BigDecimal depreciationCost = MoneyUtils.sum(vehicles, PlanningUnassignedVehicleResponse::depreciationCost);

        Map<LocalDate, BigDecimal> depreciationByDay = new LinkedHashMap<>();
        BigDecimal previous = BigDecimal.ZERO;
        for (LocalDate day = startDate; includeDailyCosts && day.isBefore(endDate); day = day.plusDays(1)) {
            LocalDate nextDay = day.plusDays(1);
            BigDecimal cumulative = BigDecimal.ZERO;
            if (nextDay.equals(endDate)) {
                cumulative = depreciationCost;
            } else {
                for (Tractor tractor : unassignedTractors) {
                    cumulative = cumulative.add(vehicleCostService.calculateDepreciationForPeriod(tractor.getPurchaseCost(),
                        tractor.getDepreciationStartDate(), tractor.getDepreciationEndDate(), startDate, nextDay));
                }
                for (SemiTrailer semiTrailer : unassignedSemiTrailers) {
                    cumulative = cumulative.add(vehicleCostService.calculateDepreciationForPeriod(semiTrailer.getPurchaseCost(),
                        semiTrailer.getDepreciationStartDate(), semiTrailer.getDepreciationEndDate(), startDate, nextDay));
                }
            }
            depreciationByDay.put(day, cumulative.subtract(previous));
            previous = cumulative;
        }
        return new PlanningUnassignedVehiclesResponse(registrations, depreciationCost, vehicles, depreciationByDay);
    }

}
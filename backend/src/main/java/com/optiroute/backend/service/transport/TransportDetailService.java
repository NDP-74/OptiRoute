package com.optiroute.backend.service.transport;

import com.optiroute.backend.utils.MoneyUtils;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.math.BigDecimal;
import com.optiroute.backend.dto.request.transport.ServiceTiming;
import org.springframework.stereotype.Service;

import jakarta.persistence.EntityNotFoundException;
import com.optiroute.backend.dto.response.transport.TransportDetailResponse;
import com.optiroute.backend.dto.response.transport.TransportRouteDetailResponse;
import com.optiroute.backend.dto.response.cost.CostCategoryResponse;
import com.optiroute.backend.dto.response.cost.TransportCostDetailsResponse;
import com.optiroute.backend.dto.response.route.RouteCostDetailsDto;
import com.optiroute.backend.entity.Customer;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TractorRepository;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.repository.CustomerRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.repository.transport.ServiceRepository;
import com.optiroute.backend.service.dashdoc.DashdocSnapshotService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper.SegmentTiming;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class TransportDetailService {

    private final ServiceRepository serviceRepository;
    private final RouteRepository routeRepository;
    private final CustomerRepository customerRepository;
    private final DriverRepository driverRepository;
    private final TractorRepository tractorRepository;
    private final SemiTrailerRepository semiTrailerRepository;

    private final TransportCostService transportCostService;
    private final DashdocSnapshotService dashdocSnapshots;
    private final PlanningSettingsService planningSettings;
    private final EmptyTripService emptyTrips;

    public TransportDetailResponse getDetail(Long serviceId) {
        return getDetail(serviceId, null);
    }

    public TransportDetailResponse getDetail(Long serviceId, Long routeId) {
        var settings = planningSettings.current();
        com.optiroute.backend.entity.transport.Service service = serviceRepository.findById(serviceId).orElseThrow(() -> new EntityNotFoundException("Service not found"));
        List<Route> allServiceRoutes = routeRepository.findByServiceIdOrderByIdAsc(serviceId);
        Map<String, SegmentTiming> snapshot = "DASHDOC".equalsIgnoreCase(service.getExternalSource())
            && allServiceRoutes.stream().anyMatch(route -> route.getSegmentUid() != null)
                ? dashdocSnapshots.latest(service.getExternalId()) : Map.of();
        allServiceRoutes = allServiceRoutes.stream().sorted(emptyTrips.hasOverlapCorrection(allServiceRoutes)
            ? DashdocRouteWarnings.correctedOrder() : DashdocRouteWarnings.order(snapshot)).toList();
        if (allServiceRoutes.isEmpty()) {
            throw new EntityNotFoundException("Route not found");
        }
        int routeNumber = 1;
        List<Route> routes = allServiceRoutes;
        if (routeId != null) {
            routeNumber = -1;
            for (int index = 0; index < allServiceRoutes.size(); index++) {
                if (allServiceRoutes.get(index).getId().equals(routeId)) {
                    routeNumber = index + 1;
                    break;
                }
            }
            if (routeNumber < 1) {
                throw new EntityNotFoundException("Route " + routeId + " not found for service " + serviceId);
            }
            routes = List.of(allServiceRoutes.get(routeNumber - 1));
        }
        Route route = routes.getFirst();

        Driver driver = route.getDriverId() == null ? null : driverRepository.findById(route.getDriverId()).orElse(null);
        Tractor tractor = route.getTractorId() == null ? null : tractorRepository.findById(route.getTractorId()).orElse(null);
        SemiTrailer semiTrailer = route.getSemiTrailerId() == null ? null : semiTrailerRepository.findById(route.getSemiTrailerId()).orElse(null);

        Customer customer = null;
        if (service.getCustomerId() != null) {
            customer = customerRepository.findById(service.getCustomerId()).orElse(null);
        }
        List<Route> orderedRoutes = allServiceRoutes;
        Map<Long, List<String>> emptyTripWarnings = emptyTrips.warningsFor(allServiceRoutes);
        List<TransportRouteDetailResponse> routeDetails = allServiceRoutes.stream()
            .map(serviceRoute -> toRouteDetail(serviceRoute, service, orderedRoutes, snapshot, settings, emptyTripWarnings)).toList();
        TransportRouteDetailResponse selectedRouteDetail = routeDetails.stream()
            .filter(routeDetail -> Objects.equals(routeDetail.routeId(), route.getId())).findFirst().orElseThrow();
        TransportCostDetailsResponse costs = routeId == null
            ? aggregateCosts(routeDetails)
            : selectedRouteDetail.costs();
        BigDecimal revenue = ServiceRouteRevenueAllocator.allocate(service.getRevenue(), allServiceRoutes, route);

        return new TransportDetailResponse(

            service.getId(), route.getId(), routeNumber, allServiceRoutes.size(),
            service.getName(), service.getStatus(), route.isEmptyTrip(),

            driver != null ? driver.getId() : null, driver != null ? driver.getFirstName() + " " + driver.getLastName() : null, driver != null ? driver.getLogin() : null,

            tractor != null ? tractor.getId() : null, tractor != null ? tractor.getRegistration() : null,

            semiTrailer != null ? semiTrailer.getId() : null, semiTrailer != null ? semiTrailer.getRegistration() : null,

            customer != null ? customer.getId() : null, customer != null ? customer.getName() : null, customer != null ? customer.getAddress() : null,

            route.getOriginName(), route.getOriginAddress(), route.getOriginLat(), route.getOriginLng(),

            route.getDestinationName(), route.getDestinationAddress(), route.getDestinationLat(), route.getDestinationLng(),

            route.getDistanceMeters(), route.getDurationSeconds(),

            route.getPolyline(), route.getRouteType(),

            costs, selectedRouteDetail.routingCosts(), revenue,
            new ServiceTiming(route.getLoadingDuration(), route.getUnloadingDuration(),
                service.getDepartureStart(), service.getDepartureEnd(), service.getArrivalStart(), service.getArrivalEnd()),
            route.getDepartureStart(), route.getArrivalStart(),
            route.getWaypoints() == null ? List.of() : route.getWaypoints(),
            routeDetails);
    }

    private TransportRouteDetailResponse toRouteDetail(Route route,
        com.optiroute.backend.entity.transport.Service service, List<Route> serviceRoutes,
        Map<String, SegmentTiming> snapshot, PlanningSettingsService.PlanningSettingsValues settings,
        Map<Long, List<String>> emptyTripWarnings) {
        int routeNumber = 1;
        for (int index = 0; index < serviceRoutes.size(); index++) {
            if (Objects.equals(serviceRoutes.get(index).getId(), route.getId())) {
                routeNumber = index + 1;
                break;
            }
        }
        List<String> warnings = new java.util.ArrayList<>(DashdocRouteWarnings.forRoute(route, serviceRoutes, snapshot, settings));
        warnings.addAll(emptyTripWarnings.getOrDefault(route.getId(), List.of()));
        return new TransportRouteDetailResponse(route.getId(), routeNumber, serviceRoutes.size(), route.isEmptyTrip(),
            route.getDriverId(), route.getTractorId(), route.getSemiTrailerId(), route.getOriginName(),
            route.getOriginAddress(), route.getOriginLat(), route.getOriginLng(), route.getDestinationName(),
            route.getDestinationAddress(), route.getDestinationLat(), route.getDestinationLng(),
            route.getDistanceMeters(), route.getDurationSeconds(), route.getPolyline(), route.getRouteType(),
            route.getDepartureStart(), route.getArrivalStart(), route.getLoadingDuration(), route.getUnloadingDuration(),
            route.getWaypoints() == null ? List.of() : route.getWaypoints(), transportCostService.calculate(route),
            routingCosts(route),
            ServiceRouteRevenueAllocator.allocate(service.getRevenue(), serviceRoutes, route),
            warnings);
    }

    private RouteCostDetailsDto routingCosts(Route route) {
        BigDecimal fuel = MoneyUtils.orZero(route.getFuelCost());
        BigDecimal toll = MoneyUtils.orZero(route.getTollCost());
        RouteCostDetailsDto costs = new RouteCostDetailsDto();
        costs.setFuelCost(fuel);
        costs.setTollCost(toll);
        costs.setTotalCost(fuel.add(toll));
        return costs;
    }

    private TransportCostDetailsResponse aggregateCosts(List<TransportRouteDetailResponse> routes) {
        List<TransportCostDetailsResponse> costs = routes.stream().map(TransportRouteDetailResponse::costs).toList();
        CostCategoryResponse vehicle = aggregateCategory(costs, TransportCostDetailsResponse::vehicle);
        CostCategoryResponse driver = aggregateCategory(costs, TransportCostDetailsResponse::driver);
        CostCategoryResponse structure = aggregateCategory(costs, TransportCostDetailsResponse::structure);
        return TransportCostDetailsResponse.of(vehicle, driver, structure);
    }

    private CostCategoryResponse aggregateCategory(List<TransportCostDetailsResponse> routeCosts,
        Function<TransportCostDetailsResponse, CostCategoryResponse> categoryExtractor) {
        List<CostCategoryResponse> categories = routeCosts.stream().map(categoryExtractor).toList();
        return new CostCategoryResponse(categories.stream().flatMap(category -> category.costs().stream()).toList(),
            MoneyUtils.sum(categories, CostCategoryResponse::totalCost));
    }
}

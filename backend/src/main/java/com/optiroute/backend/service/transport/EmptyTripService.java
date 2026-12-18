package com.optiroute.backend.service.transport;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.dto.response.route.RouteDto;
import com.optiroute.backend.entity.transport.EmptyTripLink;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.exception.TransportPlanningException;
import com.optiroute.backend.mapper.RouteRequestFactory;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.transport.EmptyTripLinkRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.service.dashdoc.DashdocSnapshotService;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper.SegmentTiming;
import com.optiroute.backend.service.route.RouteOptimizationService;
import com.optiroute.backend.type.GpsModeType;
import com.optiroute.backend.type.RouteTimeMode;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class EmptyTripService {
    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    private final RouteRepository routes;
    private final EmptyTripLinkRepository links;
    private final EventRepository events;
    private final DashdocSnapshotService snapshots;
    private final RouteRequestFactory requests;
    private final RouteOptimizationService routing;
    private final ServiceRouteService transports;

    // Called in the queue transaction, under the same advisory lock as charged imports.
    public void reconcile() {
        List<Route> all = routes.findAll();
        Map<Long, Map<String, SegmentTiming>> timings = new HashMap<>();
        Map<String, Connection> desired = new LinkedHashMap<>();
        Map<Long, List<Route>> byDriver = all.stream().filter(route -> !route.isEmptyTrip() && route.getDriverId() != null
                && route.getDepartureStart() != null && route.getArrivalStart() != null)
            .collect(Collectors.groupingBy(Route::getDriverId));
        byDriver.values().forEach(driverRoutes -> {
            driverRoutes.sort(Comparator.comparing(Route::getDepartureStart).thenComparing(Route::getId));
            for (int i = 1; i < driverRoutes.size(); i++) {
                Route previous = driverRoutes.get(i - 1);
                Route next = driverRoutes.get(i);
                if (previous.getService().getId().equals(next.getService().getId())
                        || previous.getTractorId() == null || !previous.getTractorId().equals(next.getTractorId())
                        || !sameDay(previous.getArrivalStart(), next.getDepartureStart())
                        || previous.getArrivalStart().isAfter(next.getDepartureStart())
                        || all.stream().anyMatch(route -> sameSegment(route, previous) && route.getDepartureStart() != null
                            && route.getDepartureStart().isAfter(previous.getDepartureStart()))
                        || all.stream().anyMatch(route -> sameSegment(route, next) && route.getDepartureStart() != null
                            && route.getDepartureStart().isBefore(next.getDepartureStart()))) continue;
                var connection = connection(previous, next, timings);
                desired.put(connection.key(), connection);
            }
        });
        List<EmptyTripLink> existing = links.findAll();
        Map<String, EmptyTripLink> byPair = new HashMap<>();
        for (EmptyTripLink link : existing) {
            byPair.put(link.getConnectionKey(), link);
            if (!desired.containsKey(link.getConnectionKey())) retire(link, "Liaison à vide devenue obsolète.");
        }
        desired.forEach((pair, connection) -> {
            EmptyTripLink link = byPair.get(pair);
            if (connection.samePlace()) {
                if (link != null) retire(link, "Lieux identiques : liaison à vide devenue inutile.");
                return;
            }
            if (link == null) {
                link = new EmptyTripLink();
                link.setConnectionKey(pair);
            }
            link.setPreviousRouteId(connection.previous().getId());
            link.setNextRouteId(connection.next().getId());
            String signature = connection.signature();
            if (!signature.equals(link.getInputSignature()) || ("FAILED".equals(link.getStatus())
                    && link.getWarning() != null && link.getLastError() == null)
                    || ("DONE".equals(link.getStatus()) && link.getGeneratedServiceId() == null)) {
                link.setInputSignature(signature);
                link.setStatus("PENDING");
                link.setAttempts(0);
                link.setNextAttempt(OffsetDateTime.now());
                link.setLastError(null);
                link.setWarning(null);
            }
            links.save(link);
        });
    }

    public void generate(EmptyTripLink link) {
        Route previous = routes.findById(link.getPreviousRouteId()).orElseThrow(() ->
            new TransportPlanningException("Trajet précédent introuvable ; nouvelle réconciliation nécessaire."));
        Route next = routes.findById(link.getNextRouteId()).orElseThrow(() ->
            new TransportPlanningException("Trajet suivant introuvable ; nouvelle réconciliation nécessaire."));
        if (previous.isEmptyTrip() || next.isEmptyTrip() || previous.getDriverId() == null
                || !previous.getDriverId().equals(next.getDriverId()) || previous.getTractorId() == null
                || !previous.getTractorId().equals(next.getTractorId()) || previous.getArrivalStart() == null
                || next.getDepartureStart() == null || !sameDay(previous.getArrivalStart(), next.getDepartureStart())) {
            conflict(link, "La liaison ne relie plus deux trajets en charge du même conducteur et tracteur sur la même journée.");
            return;
        }
        if (previous.getArrivalStart().isAfter(next.getDepartureStart())) {
            conflict(link, "Liaison à vide non générée : les trajets en charge se chevauchent.");
            return;
        }
        Connection connection = connection(previous, next, new HashMap<>());
        if (!connection.signature().equals(link.getInputSignature())) {
            conflict(link, "Les trajets ont changé depuis la préparation de la liaison ; un nouvel import Dashdoc est nécessaire.");
            return;
        }
        if (connection.target() == null) {
            conflict(link, "Liaison à vide non générée : heure minimale de chargement suivante absente.");
            return;
        }
        List<Route> current = link.getGeneratedServiceId() == null ? List.of()
            : routes.findByServiceIdOrderByIdAsc(link.getGeneratedServiceId());
        boolean blocked = routes.findAll().stream().anyMatch(route -> route.isEmptyTrip()
            && !Objects.equals(route.getService().getId(), link.getGeneratedServiceId())
            && (Objects.equals(route.getDriverId(), next.getDriverId())
                || Objects.equals(route.getTractorId(), next.getTractorId()))
            && route.getDepartureStart() != null && route.getArrivalStart() != null
            && !route.getDepartureStart().isAfter(next.getDepartureStart())
            && !route.getArrivalStart().isBefore(previous.getArrivalStart()));
        if (blocked) {
            conflict(link, "Liaison à vide non générée : un trajet à vide existe déjà sur cet intervalle.");
            return;
        }
        TransportRequest request = connection.request(connection.target(), RouteTimeMode.ARRIVAL);
        boolean sameEndpoints = current.size() == 1 && sameEndpoints(current.getFirst(), request);
        if (!sameEndpoints && !current.isEmpty() && enriched(current)) {
            conflict(link, "Lieux modifiés : le trajet à vide contient des étapes ou événements internes ; modification manuelle nécessaire.");
            return;
        }
        RouteDto calculated = null;
        long duration;
        if (sameEndpoints) {
            duration = current.getFirst().getDurationSeconds();
        } else {
            var routeRequest = requests.fromTransport(request);
            routeRequest.setDriverId(request.driverId());
            GpsModeType mode = current.isEmpty() || current.getFirst().getRouteType() == null
                ? GpsModeType.FASTEST : current.getFirst().getRouteType();
            calculated = routing.calculateRoute(routeRequest, mode).getRoutes().stream()
                .filter(route -> route.getType() == mode).findFirst().orElseThrow(() ->
                    new TransportPlanningException("Aucun itinéraire disponible pour la liaison à vide."));
            duration = calculated.getDuration();
        }
        if (duration < 0) throw new TransportPlanningException("Durée négative pour la liaison à vide.");
        OffsetDateTime departure = connection.target().minusSeconds(duration);
        if (departure.isBefore(connection.available())) departure = connection.available();
        OffsetDateTime arrival = departure.plusSeconds(duration);
        if (!sameDay(departure, connection.target()) || !sameDay(arrival, connection.target())) {
            conflict(link, "Liaison à vide non générée : elle nécessite un trajet sur plusieurs journées.");
            return;
        }
        request = connection.request(departure, RouteTimeMode.DEPARTURE);
        com.optiroute.backend.entity.transport.Service saved;
        if (current.isEmpty()) {
            if (link.getGeneratedServiceId() != null) transports.delete(link.getGeneratedServiceId());
            saved = transports.create(request, calculated);
        } else if (sameEndpoints) {
            saved = transports.updateWithoutRouting(link.getGeneratedServiceId(), request);
        } else {
            saved = transports.update(link.getGeneratedServiceId(), request, calculated);
        }
        link.setGeneratedServiceId(saved.getId());
        link.setStatus("DONE");
        link.setLastError(null);
        link.setWarning(arrival.isAfter(connection.deadline())
            ? "Arrivée à vide après l'heure limite de chargement : départ décalé après le déchargement précédent." : null);
        links.save(link);
    }

    private Connection connection(Route previous, Route next, Map<Long, Map<String, SegmentTiming>> timings) {
        var service = next.getService();
        OffsetDateTime target;
        OffsetDateTime deadline;
        if ("DASHDOC".equalsIgnoreCase(service.getExternalSource()) && next.getSegmentUid() != null) {
            Map<String, SegmentTiming> snapshot = timings.computeIfAbsent(service.getId(), id -> snapshots.latest(service.getExternalId()));
            SegmentTiming timing = snapshot.get(next.getSegmentUid());
            target = timing == null ? null : timing.loadingStart();
            deadline = timing == null || timing.loadingEnd() == null ? target : timing.loadingEnd();
        } else {
            target = service.getDepartureStart();
            deadline = service.getDepartureEnd() == null ? target : service.getDepartureEnd();
        }
        int unloading = previous.getService().getUnloadingDurationMinutes() == null ? 0
            : previous.getService().getUnloadingDurationMinutes();
        return new Connection(previous, next, previous.getArrivalStart().plusMinutes(unloading), target, deadline);
    }

    private void retire(EmptyTripLink link, String reason) {
        List<Route> generated = link.getGeneratedServiceId() == null ? List.of()
            : routes.findByServiceIdOrderByIdAsc(link.getGeneratedServiceId());
        if (enriched(generated)) {
            conflict(link, reason + " Trajet conservé car il contient des étapes ou événements internes.");
        } else {
            if (link.getGeneratedServiceId() != null) transports.delete(link.getGeneratedServiceId());
            links.delete(link);
        }
    }

    private boolean enriched(List<Route> generated) {
        return generated.stream().anyMatch(route -> route.getWaypoints() != null && !route.getWaypoints().isEmpty())
            || (!generated.isEmpty() && events.existsByRouteIdIn(generated.stream().map(Route::getId).toList()));
    }

    private void conflict(EmptyTripLink link, String warning) {
        link.setStatus("FAILED");
        link.setWarning(warning);
        link.setLastError(null);
        links.save(link);
    }

    @Transactional(readOnly = true)
    public Map<Long, List<String>> warningsFor(List<Route> visible) {
        if (visible.isEmpty()) return Map.of();
        List<EmptyTripLink> anomalies = links.findWarnings(visible.stream().map(Route::getId).toList(),
            visible.stream().map(route -> route.getService().getId()).distinct().toList());
        Map<Long, List<String>> result = new HashMap<>();
        for (Route route : visible) {
            for (EmptyTripLink link : anomalies) {
                if (Objects.equals(route.getService().getId(), link.getGeneratedServiceId())
                        || (link.getGeneratedServiceId() == null && (Objects.equals(route.getId(), link.getPreviousRouteId())
                            || Objects.equals(route.getId(), link.getNextRouteId())))) {
                    List<String> warnings = result.computeIfAbsent(route.getId(), ignored -> new ArrayList<>());
                    if (link.getWarning() != null) warnings.add(link.getWarning());
                    if (link.getLastError() != null) warnings.add("Liaison à vide " + link.getStatus() + " : " + link.getLastError());
                }
            }
        }
        return result;
    }

    private static boolean sameDay(OffsetDateTime first, OffsetDateTime second) {
        return first.atZoneSameInstant(ZONE).toLocalDate().equals(second.atZoneSameInstant(ZONE).toLocalDate());
    }

    private static boolean sameSegment(Route first, Route second) {
        return !first.isEmptyTrip() && first.getService().getId().equals(second.getService().getId())
            && Objects.equals(first.getSegmentUid(), second.getSegmentUid());
    }

    private static boolean sameEndpoints(Route route, TransportRequest request) {
        return Double.compare(route.getOriginLat(), request.originLat()) == 0
            && Double.compare(route.getOriginLng(), request.originLng()) == 0
            && Double.compare(route.getDestinationLat(), request.destinationLat()) == 0
            && Double.compare(route.getDestinationLng(), request.destinationLng()) == 0;
    }

    private static String segmentKey(Route route) {
        String uid = route.getSegmentUid() == null ? "" : route.getSegmentUid();
        return route.getService().getId() + ":" + uid.length() + ":" + uid;
    }

    private record Connection(Route previous, Route next, OffsetDateTime available, OffsetDateTime target,
            OffsetDateTime deadline) {
        String key() {
            return segmentKey(previous) + "|" + segmentKey(next);
        }

        boolean samePlace() {
            return Double.compare(previous.getDestinationLat(), next.getOriginLat()) == 0
                && Double.compare(previous.getDestinationLng(), next.getOriginLng()) == 0;
        }

        TransportRequest request(OffsetDateTime time, RouteTimeMode mode) {
            return request(time, mode, previous.getDestinationName() + " - " + next.getOriginName());
        }

        private TransportRequest request(OffsetDateTime time, RouteTimeMode mode, String name) {
            return new TransportRequest(name, next.getDriverId(), next.getTractorId(), next.getSemiTrailerId(),
                null, true, null, "MANUAL", time, mode,
                previous.getDestinationName(), previous.getDestinationAddress(), previous.getDestinationLat(), previous.getDestinationLng(),
                next.getOriginName(), next.getOriginAddress(), next.getOriginLat(), next.getOriginLng(), BigDecimal.ZERO,
                new ServiceTiming(0, 0, null, null, null, null), null);
        }

        String signature() {
            // Preserve persisted signatures when changing only the generated service's display name.
            return request(target, RouteTimeMode.ARRIVAL, "Liaison à vide").toString() + "|" + available.toInstant()
                + "|" + (deadline == null ? "" : deadline.toInstant());
        }
    }
}

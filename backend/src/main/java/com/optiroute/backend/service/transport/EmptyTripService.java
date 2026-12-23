package com.optiroute.backend.service.transport;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private final OvernightEmptyTripPlanner overnight;

    @Transactional
    public void requestReconciliation() {
        if (routes.requestEmptyTripRefresh() != 1) {
            throw new IllegalStateException("État des liaisons à vide absent.");
        }
    }

    // Called in the queue transaction, under the same advisory lock as charged imports.
    public void reconcile() {
        List<Route> all = routes.findAll();
        List<EmptyTripLink> existing = links.findAll();
        Map<String, Long> shifts = overlapShifts(existing, all);
        Map<SegmentIdentity, DepartureBounds> bounds = departureBounds(all);
        Map<Long, Map<String, SegmentTiming>> timings = new HashMap<>();
        Map<String, Connection> desired = new LinkedHashMap<>();
        Map<Long, List<Route>> byDriver = all.stream().filter(route -> !route.isEmptyTrip() && route.getDriverId() != null
                && route.getDepartureStart() != null && route.getArrivalStart() != null)
            .collect(Collectors.groupingBy(Route::getDriverId));
        byDriver.values().forEach(driverRoutes -> {
            orderForOverlaps(driverRoutes, shifts);
            addConnections(driverRoutes, bounds, timings, shifts, desired, false);
            driverRoutes.stream().filter(route -> dashdoc(route) && route.getTractorId() != null)
                .collect(Collectors.groupingBy(Route::getTractorId)).values().forEach(assigned -> {
                    orderForOverlaps(assigned, shifts);
                    addConnections(assigned, bounds, timings, shifts, desired, true);
                });
        });
        Map<String, EmptyTripLink> byPair = new HashMap<>();
        for (EmptyTripLink link : existing) {
            byPair.put(link.getConnectionKey(), link);
            if (!desired.containsKey(link.getConnectionKey())) retire(link, "Liaison à vide devenue obsolète.");
        }
        Map<String, Long> activeShifts = overlapShifts(existing, all);
        desired.forEach((pair, prepared) -> {
            EmptyTripLink link = byPair.get(pair);
            if (link != null && link.isResolvesOverlap() && !prepared.overlap()) {
                restoreShift(link);
                activeShifts.remove(segmentKey(prepared.next()));
            }
            Connection connection = connection(prepared.previous(), prepared.next(), timings, activeShifts, prepared.overlap());
            if (connection.samePlace() && !connection.overlap() && !connection.overnight()) {
                if (link != null) retire(link, "Lieux identiques : liaison à vide devenue inutile.");
                return;
            }
            if (link == null) {
                link = new EmptyTripLink();
                link.setConnectionKey(pair);
            }
            link.setPreviousRouteId(connection.previous().getId());
            link.setNextRouteId(connection.next().getId());
            link.setResolvesOverlap(connection.overlap());
            String signature = signature(connection);
            if (!signature.equals(link.getInputSignature()) || ("FAILED".equals(link.getStatus())
                    && link.getWarning() != null && link.getLastError() == null)
                    || ("DONE".equals(link.getStatus()) && link.getGeneratedServiceId() == null && !connection.samePlace())) {
                link.setInputSignature(signature);
                markPending(link);
            }
            links.save(link);
        });
    }

    private static void markPending(EmptyTripLink link) {
        link.setStatus("PENDING");
        link.setAttempts(0);
        link.setNextAttempt(OffsetDateTime.now());
        link.setLastError(null);
        link.setWarning(null);
    }

    private void addConnections(List<Route> ordered, Map<SegmentIdentity, DepartureBounds> bounds, Map<Long, Map<String, SegmentTiming>> timings,
            Map<String, Long> shifts, Map<String, Connection> desired, boolean overlapsOnly) {
        for (int i = 1; i < ordered.size(); i++) {
            Route previous = ordered.get(i - 1);
            Route next = ordered.get(i);
            boolean overlap = dashdoc(previous) && dashdoc(next)
                && previous.getArrivalStart().isAfter(originalDeparture(next, shifts));
            boolean overnightConnection = !sameDay(previous.getArrivalStart(), next.getDepartureStart());
            if (overlap != overlapsOnly || (!overlap && !overnightConnection && previous.getService().getId().equals(next.getService().getId()))
                    || sameSegment(previous, next)
                    || previous.getTractorId() == null || !previous.getTractorId().equals(next.getTractorId())
                    || (!overlap && previous.getArrivalStart().isAfter(next.getDepartureStart()))
                    || bounds.get(segmentIdentity(previous)).last().isAfter(previous.getDepartureStart())
                    || bounds.get(segmentIdentity(next)).first().isBefore(next.getDepartureStart())) continue;
            boolean sequence = !overnightConnection && dashdoc(previous) && dashdoc(next)
                && (overlap || !previous.getService().getId().equals(next.getService().getId()));
            var connection = connection(previous, next, timings, shifts, sequence);
            desired.put(connection.key(), connection);
        }
    }

    public void generate(EmptyTripLink link) {
        Route previous = routes.findById(link.getPreviousRouteId()).orElseThrow(() ->
            new TransportPlanningException("Trajet précédent introuvable ; nouvelle réconciliation nécessaire."));
        Route next = routes.findById(link.getNextRouteId()).orElseThrow(() ->
            new TransportPlanningException("Trajet suivant introuvable ; nouvelle réconciliation nécessaire."));
        if (previous.isEmptyTrip() || next.isEmptyTrip() || previous.getDriverId() == null
                || !previous.getDriverId().equals(next.getDriverId()) || previous.getTractorId() == null
                || !previous.getTractorId().equals(next.getTractorId()) || previous.getArrivalStart() == null
                || next.getDepartureStart() == null) {
            conflict(link, "La liaison ne relie plus deux trajets en charge du même conducteur et tracteur.");
            return;
        }
        if (link.isResolvesOverlap() && (!dashdoc(previous) || !dashdoc(next))) {
            conflict(link, "Chevauchement non corrigé : seuls les trajets Dashdoc sont concernés.");
            return;
        }
        if (!link.isResolvesOverlap() && previous.getArrivalStart().isAfter(next.getDepartureStart())) {
            conflict(link, "Liaison à vide non générée : les trajets en charge se chevauchent.");
            return;
        }
        Map<String, Long> shifts = Map.of(segmentKey(next), link.getOverlapShiftSeconds());
        Connection connection = connection(previous, next, new HashMap<>(), shifts, link.isResolvesOverlap());
        if (!signature(connection).equals(link.getInputSignature())) {
            if (connection.overlap()) {
                if (routes.requestEmptyTripRefresh() != 1) throw new IllegalStateException("État des liaisons à vide absent.");
            } else {
                conflict(link, "Les trajets ont changé depuis la préparation de la liaison ; un nouvel import Dashdoc est nécessaire.");
            }
            return;
        }
        if (connection.target() == null) {
            conflict(link, "Liaison à vide non générée : heure minimale de chargement suivante absente.");
            return;
        }
        List<Route> current = link.getGeneratedServiceId() == null ? List.of()
            : routes.findByServiceIdOrderByIdAsc(link.getGeneratedServiceId());
        Long generatedServiceId = link.getGeneratedServiceId();
        boolean blocked = routes.existsConflictingEmptyTrip(generatedServiceId != null,
            generatedServiceId == null ? next.getService().getId() : generatedServiceId,
            next.getDriverId(), next.getTractorId(), next.getDepartureStart(), previous.getArrivalStart());
        if (blocked) {
            conflict(link, "Liaison à vide non générée : un trajet à vide existe déjà sur cet intervalle.");
            return;
        }
        if (connection.overnight()) {
            generateOvernight(link, connection, current);
            return;
        }
        TransportRequest request = connection.request(connection.target(),
            connection.overlap() ? RouteTimeMode.DEPARTURE : RouteTimeMode.ARRIVAL);
        boolean sameEndpoints = current.size() == 1 && sameEndpoints(current.getFirst(), request);
        if (!sameEndpoints && !current.isEmpty() && enriched(current)) {
            conflict(link, "Lieux modifiés : le trajet à vide contient des étapes ou événements internes ; modification manuelle nécessaire.");
            return;
        }
        RouteDto calculated = null;
        long duration;
        if (connection.samePlace()) {
            duration = 0;
        } else if (sameEndpoints) {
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
        OffsetDateTime departure = connection.overlap() ? connection.available() : connection.target().minusSeconds(duration);
        if (departure.isBefore(connection.available())) departure = connection.available();
        OffsetDateTime arrival = departure.plusSeconds(duration);
        if (!sameDay(departure, connection.target()) || !sameDay(arrival, connection.target())) {
            conflict(link, "Liaison à vide non générée : elle nécessite un trajet sur plusieurs journées.");
            return;
        }
        if (connection.overlap()) {
            List<Route> nextPortions = routes.findByServiceIdOrderByIdAsc(next.getService().getId()).stream()
                .filter(route -> sameSegment(route, next)).toList();
            OffsetDateTime businessDay = departure;
            int loading = next.getLoadingDuration() == null ? 0 : next.getLoadingDuration();
            OffsetDateTime readyToDepart = arrival.plusMinutes(loading);
            OffsetDateTime nextDeparture = readyToDepart.isAfter(connection.originalDeparture())
                ? readyToDepart : connection.originalDeparture();
            Duration shift = Duration.between(next.getDepartureStart(), nextDeparture);
            if (nextPortions.isEmpty() || nextPortions.stream().anyMatch(route -> route.getDepartureStart() == null
                    || route.getArrivalStart() == null || !sameDay(route.getDepartureStart().plus(shift), businessDay)
                    || !sameDay(route.getArrivalStart().plus(shift), businessDay))) {
                conflict(link, "Chevauchement non corrigé : le décalage nécessite plusieurs journées.");
                return;
            }
            if (!shift.isZero()) {
                transports.shiftDashdocRoutes(nextPortions, shift);
                link.setOverlapShiftSeconds(Duration.between(connection.originalDeparture(), nextDeparture).getSeconds());
                if (routes.requestEmptyTripRefresh() != 1) throw new IllegalStateException("État des liaisons à vide absent.");
            }
        }
        request = connection.request(departure, RouteTimeMode.DEPARTURE);
        com.optiroute.backend.entity.transport.Service saved;
        if (connection.samePlace()) {
            if (link.getGeneratedServiceId() != null) retireGenerated(link);
            saved = null;
        } else if (current.isEmpty()) {
            if (link.getGeneratedServiceId() != null) transports.delete(link.getGeneratedServiceId());
            saved = transports.create(request, calculated);
        } else if (sameEndpoints) {
            saved = transports.updateWithoutRouting(link.getGeneratedServiceId(), request);
        } else {
            saved = transports.update(link.getGeneratedServiceId(), request, calculated);
        }
        link.setGeneratedServiceId(saved == null ? null : saved.getId());
        link.setStatus("DONE");
        link.setLastError(null);
        link.setWarning(null);
        links.save(link);
    }

    private String signature(Connection connection) {
        return connection.signature() + (connection.overnight()
            ? overnight.signature(connection.next().getDriverId()) + "|" + connection.next().getDepartureStart().toInstant()
                + "|" + connection.next().getLoadingDuration()
                + (connection.previousDayLoading() ? "|next-day-loading" : "") : "");
    }

    private void generateOvernight(EmptyTripLink link, Connection connection, List<Route> current) {
        if (!current.isEmpty() && enriched(current)) {
            conflict(link, "Liaison entre journées modifiée : le trajet à vide contient des étapes ou événements internes.");
            return;
        }
        GpsModeType mode = current.isEmpty() || current.getFirst().getRouteType() == null
            ? GpsModeType.FASTEST : current.getFirst().getRouteType();
        int loading = connection.next().getLoadingDuration() == null ? 0 : connection.next().getLoadingDuration();
        OffsetDateTime latestForLoadedDeparture = connection.next().getDepartureStart().minusMinutes(loading);
        if (connection.previousDayLoading() && !sameDay(connection.target(), connection.next().getDepartureStart())) {
            conflict(link, "Liaison entre journées incompatible avec le chargement avant minuit.");
            return;
        }
        OffsetDateTime deadline = connection.deadline().isBefore(latestForLoadedDeparture)
            ? connection.deadline() : latestForLoadedDeparture;
        if (deadline.isBefore(connection.target())) {
            conflict(link, "Liaison entre journées incompatible avec le départ et le chargement du trajet suivant.");
            return;
        }
        TransportRequest request = connection.request(connection.available(), RouteTimeMode.DEPARTURE);
        List<TransportRouteSegment> segments;
        try {
            segments = overnight.plan(request, connection.previous(), connection.available(), connection.target(),
                deadline, mode);
        } catch (OvernightEmptyTripPlanner.Conflict ex) {
            conflict(link, ex.getMessage());
            return;
        }
        com.optiroute.backend.entity.transport.Service saved;
        if (segments.isEmpty()) {
            if (link.getGeneratedServiceId() != null) retireGenerated(link);
            saved = null;
        } else if (current.isEmpty()) {
            if (link.getGeneratedServiceId() != null) transports.delete(link.getGeneratedServiceId());
            saved = transports.create(request, segments);
        } else {
            saved = transports.update(link.getGeneratedServiceId(), request, segments);
        }
        link.setGeneratedServiceId(saved == null ? null : saved.getId());
        link.setStatus("DONE");
        link.setLastError(null);
        link.setWarning(null);
        links.save(link);
    }

    private Connection connection(Route previous, Route next, Map<Long, Map<String, SegmentTiming>> timings,
            Map<String, Long> shifts, boolean overlap) {
        var service = next.getService();
        OffsetDateTime target;
        OffsetDateTime deadline;
        if ("DASHDOC".equalsIgnoreCase(service.getExternalSource()) && next.getSegmentUid() != null) {
            Map<String, SegmentTiming> snapshot = timings.computeIfAbsent(service.getId(), id -> snapshots.latest(service.getExternalId()));
            SegmentTiming timing = snapshot.get(next.getSegmentUid());
            target = timing == null ? null : timing.loadingStart();
            deadline = timing == null || timing.loadingEnd() == null ? target : timing.loadingEnd();
            if (timing != null && (timing.breakingOrigin() || timing.dateOnlyLoading()) && !overlap
                    && !sameDay(previous.getArrivalStart(), next.getDepartureStart())) {
                int loading = next.getLoadingDuration() == null ? 0 : next.getLoadingDuration();
                target = next.getDepartureStart().minusMinutes(loading);
                deadline = target;
            }
        } else {
            target = service.getDepartureStart();
            deadline = service.getDepartureEnd() == null ? target : service.getDepartureEnd();
        }
        int unloading = previous.getUnloadingDuration() == null ? 0 : previous.getUnloadingDuration();
        OffsetDateTime available = previous.getArrivalStart().plusMinutes(unloading);
        var departureDay = next.getDepartureStart().atZoneSameInstant(ZONE).toLocalDate();
        boolean windowStartsEarlier = !overlap && !sameDay(previous.getArrivalStart(), next.getDepartureStart())
            && target != null && deadline != null && target.atZoneSameInstant(ZONE).toLocalDate().isBefore(departureDay);
        boolean previousDayLoading = windowStartsEarlier
            && deadline.atZoneSameInstant(ZONE).toLocalDate().isBefore(departureDay);
        if (previousDayLoading) {
            int loading = next.getLoadingDuration() == null ? 0 : next.getLoadingDuration();
            target = next.getDepartureStart().minusMinutes(loading);
            deadline = target;
        } else if (windowStartsEarlier) {
            target = departureDay.atStartOfDay(ZONE).toOffsetDateTime();
        }
        return new Connection(previous, next, available, overlap ? available : target, deadline,
            originalDeparture(next, shifts), next.getArrivalStart().minusSeconds(shifts.getOrDefault(segmentKey(next), 0L)),
            overlap, previousDayLoading);
    }

    private void retire(EmptyTripLink link, String reason) {
        restoreShift(link);
        List<Route> generated = link.getGeneratedServiceId() == null ? List.of()
            : routes.findByServiceIdOrderByIdAsc(link.getGeneratedServiceId());
        if (enriched(generated)) {
            conflict(link, reason + " Trajet conservé car il contient des étapes ou événements internes.");
        } else {
            if (link.getGeneratedServiceId() != null) transports.delete(link.getGeneratedServiceId());
            links.delete(link);
        }
    }

    private void retireGenerated(EmptyTripLink link) {
        List<Route> generated = routes.findByServiceIdOrderByIdAsc(link.getGeneratedServiceId());
        if (enriched(generated)) throw new TransportPlanningException("Le trajet à vide contient des étapes ou événements internes.");
        transports.delete(link.getGeneratedServiceId());
        link.setGeneratedServiceId(null);
    }

    public void restoreBeforeImport(Long serviceId) {
        for (EmptyTripLink link : links.findAll()) {
            if (link.getOverlapShiftSeconds() == 0) continue;
            Route next = routes.findById(link.getNextRouteId()).orElse(null);
            if (next != null && Objects.equals(serviceId, next.getService().getId())) {
                restoreShift(link);
                markPending(link);
                links.save(link);
            }
        }
    }

    private void restoreShift(EmptyTripLink link) {
        if (link.getOverlapShiftSeconds() == 0) return;
        Route next = routes.findById(link.getNextRouteId()).orElse(null);
        if (next != null) {
            List<Route> portions = routes.findByServiceIdOrderByIdAsc(next.getService().getId()).stream()
                .filter(route -> sameSegment(route, next)).toList();
            transports.shiftDashdocRoutes(portions, Duration.ofSeconds(-link.getOverlapShiftSeconds()));
        }
        link.setOverlapShiftSeconds(0);
        links.save(link);
    }

    private static Map<String, Long> overlapShifts(List<EmptyTripLink> links, List<Route> all) {
        Map<Long, Route> byId = all.stream().collect(Collectors.toMap(Route::getId, route -> route));
        Map<String, Long> result = new HashMap<>();
        for (EmptyTripLink link : links) {
            Route next = byId.get(link.getNextRouteId());
            if (next != null && link.getOverlapShiftSeconds() != 0)
                result.merge(segmentKey(next), link.getOverlapShiftSeconds(), Long::sum);
        }
        return result;
    }

    private static OffsetDateTime originalDeparture(Route route, Map<String, Long> shifts) {
        return route.getDepartureStart().minusSeconds(shifts.getOrDefault(segmentKey(route), 0L));
    }

    // Compare the schedules before our own correction, so a refresh cannot reverse a resolved pair.
    private static void orderForOverlaps(List<Route> ordered, Map<String, Long> shifts) {
        ordered.sort(Comparator.comparing((Route route) -> originalDeparture(route, shifts)).thenComparing(Route::getId));
        for (int start = 0; start < ordered.size();) {
            int end = start + 1;
            Route first = ordered.get(start);
            OffsetDateTime latestArrival = first.getArrivalStart().minusSeconds(shifts.getOrDefault(segmentKey(first), 0L));
            while (end < ordered.size() && originalDeparture(ordered.get(end), shifts).isBefore(latestArrival)) {
                Route route = ordered.get(end++);
                OffsetDateTime arrival = route.getArrivalStart().minusSeconds(shifts.getOrDefault(segmentKey(route), 0L));
                if (arrival.isAfter(latestArrival)) latestArrival = arrival;
            }
            List<Route> group = ordered.subList(start, end);
            if (group.size() > 1 && first.getTractorId() != null && group.stream().allMatch(route -> dashdoc(route)
                    && first.getTractorId().equals(route.getTractorId())
                    && sameDay(originalDeparture(route, shifts), latestArrivalFor(first, shifts))
                    && sameDay(originalDeparture(route, shifts), latestArrivalFor(route, shifts)))
                    && group.stream().map(EmptyTripService::segmentKey).distinct().count() == group.size()) {
                group.sort(Comparator.comparing((Route route) -> latestArrivalFor(route, shifts)).thenComparing(Route::getId));
            }
            start = end;
        }
    }

    private static OffsetDateTime latestArrivalFor(Route route, Map<String, Long> shifts) {
        return route.getArrivalStart().minusSeconds(shifts.getOrDefault(segmentKey(route), 0L));
    }

    private static boolean dashdoc(Route route) {
        return "DASHDOC".equalsIgnoreCase(route.getService().getExternalSource()) && route.getSegmentUid() != null;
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
    public boolean hasOverlapCorrection(List<Route> visible) {
        return !visible.isEmpty() && links.existsByResolvesOverlapTrueAndOverlapShiftSecondsNotAndNextRouteIdIn(
            0L, visible.stream().map(Route::getId).toList());
    }

    @Transactional(readOnly = true)
    public Set<Long> shiftedRouteIds(List<Route> visible) {
        return visible.isEmpty() ? Set.of()
            : Set.copyOf(links.findShiftedRouteIds(visible.stream().map(Route::getId).toList()));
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
                        || (link.isResolvesOverlap() && Objects.equals(route.getId(), link.getNextRouteId()))
                        || (link.getGeneratedServiceId() == null && (Objects.equals(route.getId(), link.getPreviousRouteId())
                            || Objects.equals(route.getId(), link.getNextRouteId())))) {
                    String warning = link.getWarning();
                    if (warning != null && !hiddenWarning(warning)) {
                        result.computeIfAbsent(route.getId(), ignored -> new ArrayList<>()).add(warning);
                    }
                    if (link.getLastError() != null) {
                        result.computeIfAbsent(route.getId(), ignored -> new ArrayList<>())
                            .add("Liaison à vide " + link.getStatus() + " : " + link.getLastError());
                    }
                }
            }
        }
        return result;
    }

    private static boolean hiddenWarning(String warning) {
        return warning.startsWith("Arrivée à vide après l'heure ")
            || warning.startsWith("Départ du trajet suivant décalé ")
            || warning.startsWith("Chevauchement corrigé")
            || warning.startsWith("Chevauchement non corrigé")
            || warning.equals("Liaison à vide non générée : les trajets en charge se chevauchent.");
    }

    private static boolean sameDay(OffsetDateTime first, OffsetDateTime second) {
        return first.atZoneSameInstant(ZONE).toLocalDate().equals(second.atZoneSameInstant(ZONE).toLocalDate());
    }

    private static boolean sameSegment(Route first, Route second) {
        return !first.isEmptyTrip() && first.getService().getId().equals(second.getService().getId())
            && Objects.equals(first.getSegmentUid(), second.getSegmentUid());
    }

    private static Map<SegmentIdentity, DepartureBounds> departureBounds(List<Route> routes) {
        Map<SegmentIdentity, DepartureBounds> result = new HashMap<>();
        for (Route route : routes) {
            if (route.isEmptyTrip() || route.getDepartureStart() == null) continue;
            OffsetDateTime departure = route.getDepartureStart();
            result.compute(segmentIdentity(route), (key, current) -> current == null
                ? new DepartureBounds(departure, departure)
                : new DepartureBounds(departure.isBefore(current.first()) ? departure : current.first(),
                    departure.isAfter(current.last()) ? departure : current.last()));
        }
        return result;
    }

    private static SegmentIdentity segmentIdentity(Route route) {
        return new SegmentIdentity(route.getService().getId(), route.getSegmentUid());
    }

    private record SegmentIdentity(Long serviceId, String segmentUid) {}
    private record DepartureBounds(OffsetDateTime first, OffsetDateTime last) {}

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
            OffsetDateTime deadline, OffsetDateTime originalDeparture, OffsetDateTime originalArrival,
            boolean overlap, boolean previousDayLoading) {
        String key() {
            return segmentKey(previous) + "|" + segmentKey(next);
        }

        boolean samePlace() {
            return Double.compare(previous.getDestinationLat(), next.getOriginLat()) == 0
                && Double.compare(previous.getDestinationLng(), next.getOriginLng()) == 0;
        }

        boolean overnight() {
            return !sameDay(previous.getArrivalStart(), next.getDepartureStart());
        }

        TransportRequest request(OffsetDateTime time, RouteTimeMode mode) {
            return request(time, mode, previous.getDestinationName() + " - " + next.getOriginName());
        }

        private TransportRequest request(OffsetDateTime time, RouteTimeMode mode, String name) {
            return new TransportRequest(name, next.getDriverId(), next.getTractorId(), next.getSemiTrailerId(),
                true, null, "MANUAL", time, mode,
                previous.getDestinationName(), previous.getDestinationAddress(), previous.getDestinationLat(), previous.getDestinationLng(),
                next.getOriginName(), next.getOriginAddress(), next.getOriginLat(), next.getOriginLng(), BigDecimal.ZERO,
                new ServiceTiming(0, 0, null, null, null, null), null);
        }

        String signature() {
            // Preserve persisted signatures when changing only the generated service's display name.
            return request(target, RouteTimeMode.ARRIVAL, "Liaison à vide").toString() + "|" + available.toInstant()
                + "|" + (deadline == null ? "" : deadline.toInstant())
                + (overlap ? "|sequence|" + originalDeparture.toInstant() + "|" + originalArrival.toInstant()
                    + "|" + (next.getLoadingDuration() == null ? 0 : next.getLoadingDuration()) : "");
        }
    }
}

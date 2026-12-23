package com.optiroute.backend.service.dashdoc;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.optiroute.backend.dto.request.transport.ServiceTiming;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.type.RouteTimeMode;

@Component
public class DashdocTransportMapper {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^\\p{Alnum}]");

    public record Segment(String uid, int order, TransportRequest request, OffsetDateTime loadingStart) {}
    public record SegmentTiming(String uid, int order, OffsetDateTime reference, RouteTimeMode mode,
            OffsetDateTime loadingStart, OffsetDateTime loadingEnd, OffsetDateTime arrivalEnd,
            boolean breakingOrigin, boolean dateOnlyLoading) {}

    public static class IgnoredException extends DashdocTransportMappingException {
        IgnoredException(String message) { super(message); }
    }

    public static class MissingDateException extends DashdocTransportMappingException {
        MissingDateException(String message) { super(message); }
    }

    boolean hasAbsentOrUnknownDriver(JsonNode transport, List<Driver> drivers) {
        List<JsonNode> segments = sortedSegments(transport);
        for (JsonNode segment : segments) {
            if (!segment.isObject()) {
                throw new DashdocTransportMappingException("Segment Dashdoc invalide");
            }
            JsonNode trucker = segment.path("trucker");
            if (!trucker.isMissingNode() && !trucker.isNull() && !trucker.isObject()) {
                throw new DashdocTransportMappingException("Conducteur Dashdoc invalide");
            }
            JsonNode name = trucker.path("display_name");
            if (!name.isMissingNode() && !name.isNull() && !name.isTextual()) {
                throw new DashdocTransportMappingException("Nom du conducteur Dashdoc invalide");
            }
        }
        return segments.stream().anyMatch(segment ->
            matchingDrivers(text(segment.path("trucker"), "display_name"), drivers).isEmpty());
    }

    public List<Segment> mapSegments(JsonNode transport, List<Driver> drivers, List<Tractor> tractors,
            List<SemiTrailer> trailers) {
        String transportId = externalId(transport);
        List<JsonNode> sorted = sortedSegments(transport);
        List<Assignment> assignments = new ArrayList<>();
        for (JsonNode node : sorted) {
            Driver driver;
            Tractor tractor;
            try {
                driver = findDriver(text(node.path("trucker"), "display_name"), drivers);
                tractor = findTractor(text(node.path("vehicle"), "license_plate"), tractors);
            } catch (DashdocTransportMappingException ex) {
                throw new IgnoredException(ex.getMessage());
            }
            SemiTrailer trailer = findSemiTrailer(node.path("trailers"), trailers);
            if (trailer == null || trailer.getTrailerType() == null) {
                throw new IgnoredException("Semi-remorque ou type de semi-remorque absent pour un segment Dashdoc.");
            }
            if (trailer.getTrailerType().getLoadingDuration() == null
                    || trailer.getTrailerType().getUnloadingDuration() == null) {
                throw new DashdocTransportMappingException("Durées du type de semi-remorque non renseignées.");
            }
            assignments.add(new Assignment(driver, tractor, trailer));
        }
        List<SegmentTiming> times = readTimings(sorted);
        JsonNode shipper = transport.path("deliveries").path(0).path("shipper_address");
        String name = text(shipper, "name");
        if (name == null) name = text(shipper.path("company"), "name");
        JsonNode revenueNode = transport.path("pricing_total_price");
        String revenueText = revenueNode.asText(null);
        BigDecimal revenue = revenueNode.isNumber() ? revenueNode.decimalValue()
            : revenueText == null || revenueText.isBlank() ? null : parseDecimal(revenueText);
        List<Segment> result = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            JsonNode node = sorted.get(i);
            Address origin = readAddress(node.path("origin").path("address"), "chargement");
            Address destination = readAddress(node.path("destination").path("address"), "livraison");
            TimeWindow start = siteWindow(node.path("origin"), node.path("scheduled_start_range"),
                text(node, "scheduled_start"), "départ");
            TimeWindow end = siteWindow(node.path("destination"), node.path("scheduled_end_range"),
                text(node, "scheduled_end"), "arrivée");
            SegmentTiming time = times.get(i);
            Assignment assignment = assignments.get(i);
            ServiceTiming timing = new ServiceTiming(i == 0 ? assignment.semiTrailer().getTrailerType().getLoadingDuration() : 0,
                i == sorted.size() - 1 ? assignment.semiTrailer().getTrailerType().getUnloadingDuration() : 0,
                start == null ? null : start.start(), start == null ? null : start.end(),
                end == null ? null : end.start(), end == null ? null : end.end());
            String segmentName = name == null ? origin.name() + " - " + destination.name() : name;
            TransportRequest request = new TransportRequest(segmentName, assignment.driver().getId(),
                assignment.tractor().getId(), assignment.semiTrailer() == null ? null : assignment.semiTrailer().getId(),
                false, transportId, "DASHDOC", time.reference(), time.mode(),
                origin.name(), origin.address(), origin.latitude(), origin.longitude(),
                destination.name(), destination.address(), destination.latitude(), destination.longitude(),
                revenue, timing, List.of());
            result.add(new Segment(time.uid(), i, request, time.loadingStart()));
        }
        return result;
    }

    List<SegmentTiming> snapshotTimings(JsonNode transport) {
        return readTimings(sortedSegments(transport), false);
    }

    private static List<JsonNode> sortedSegments(JsonNode transport) {
        JsonNode nodes = transport.path("segments");
        if (!nodes.isArray() || nodes.isEmpty()) {
            throw new DashdocTransportMappingException("Segments Dashdoc absents");
        }
        List<JsonNode> sorted = new ArrayList<>();
        nodes.forEach(sorted::add);
        sorted.sort(Comparator.comparingInt(node -> node.path("sort_order").asInt(Integer.MAX_VALUE)));
        return sorted;
    }

    private static List<SegmentTiming> readTimings(List<JsonNode> sorted) {
        return readTimings(sorted, true);
    }

    private static List<SegmentTiming> readTimings(List<JsonNode> sorted, boolean requireReference) {
        List<TimeWindow> starts = new ArrayList<>();
        List<TimeWindow> ends = new ArrayList<>();
        List<OffsetDateTime> loadingStarts = new ArrayList<>();
        List<OffsetDateTime> loadingEnds = new ArrayList<>();
        List<OffsetDateTime> departures = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (JsonNode node : sorted) {
            String uid = text(node, "uid");
            if (uid == null || ids.contains(uid)) {
                throw new DashdocTransportMappingException("Identifiant de segment Dashdoc absent ou dupliqué");
            }
            ids.add(uid);
        }
        for (JsonNode node : sorted) {
            TimeWindow start = siteWindow(node.path("origin"), node.path("scheduled_start_range"),
                text(node, "scheduled_start"), "départ");
            starts.add(start);
            ends.add(siteWindow(node.path("destination"), node.path("scheduled_end_range"),
                text(node, "scheduled_end"), "arrivée"));
            boolean loading = "loading".equalsIgnoreCase(text(node.path("origin"), "category"));
            OffsetDateTime departure = start == null ? null : start.start();
            departures.add(departure);
            loadingStarts.add(loading ? departure : null);
            loadingEnds.add(loading && start != null ? start.end() : null);
        }
        List<SegmentTiming> result = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            TimeWindow end = ends.get(i);
            OffsetDateTime reference;
            RouteTimeMode mode;
            if (end != null && end.start() != null) {
                reference = end.start();
                mode = RouteTimeMode.ARRIVAL;
            } else if (departures.get(i) != null) {
                reference = departures.get(i);
                mode = RouteTimeMode.DEPARTURE;
            } else if (i + 1 < sorted.size() && departures.get(i + 1) != null) {
                reference = departures.get(i + 1);
                mode = RouteTimeMode.ARRIVAL;
            } else if (i > 0 && ends.get(i - 1) != null && ends.get(i - 1).start() != null) {
                reference = ends.get(i - 1).start();
                mode = RouteTimeMode.DEPARTURE;
            } else {
                if ((starts.get(i) != null && starts.get(i).start() == null && starts.get(i).end() == null)
                        || (end != null && end.start() == null && end.end() == null)) {
                    if (requireReference) {
                        throw new IgnoredException("Créneaux sans heure précise : aucune référence horaire pour le segment Dashdoc "
                            + ids.get(i));
                    }
                    reference = null;
                    mode = null;
                } else {
                    throw new MissingDateException("Aucune date de référence pour le segment Dashdoc " + ids.get(i));
                }
            }
            result.add(new SegmentTiming(ids.get(i), i, reference, mode, loadingStarts.get(i), loadingEnds.get(i),
                end == null ? null : end.end(),
                "breaking".equalsIgnoreCase(text(sorted.get(i).path("origin"), "category")),
                "loading".equalsIgnoreCase(text(sorted.get(i).path("origin"), "category"))
                    && starts.get(i) != null && starts.get(i).start() == null && starts.get(i).end() == null));
        }
        return result;
    }

    private static TimeWindow siteWindow(JsonNode site, JsonNode scheduled, String point, String label) {
        JsonNode slots = site.path("slots");
        JsonNode range = slots.isArray() && !slots.isEmpty() ? slots.get(0) : scheduled;
        OffsetDateTime start = optionalDate(text(range, "start"), label);
        OffsetDateTime end = optionalDate(text(range, "end"), label);
        if (start == null && end == null && range != scheduled) {
            start = optionalDate(text(scheduled, "start"), label);
            end = optionalDate(text(scheduled, "end"), label);
        }
        if (start == null && end == null) {
            start = optionalDate(point, label);
        }
        if (start != null && end != null && start.isAfter(end)) {
            throw new DashdocTransportMappingException("Plage horaire Dashdoc invalide (" + label + ")");
        }
        if (start != null && end != null) {
            var localStart = start.atZoneSameInstant(ZoneId.of("Europe/Paris"));
            var localEnd = end.atZoneSameInstant(ZoneId.of("Europe/Paris"));
            if (localStart.toLocalDate().equals(localEnd.toLocalDate())
                    && localStart.toLocalTime().equals(LocalTime.MIDNIGHT)
                    && localEnd.toLocalTime().equals(LocalTime.of(23, 59))) {
                // Une date seule ne doit pas être réintroduite par le planning de secours du segment.
                return new TimeWindow(null, null);
            }
        }
        return start == null && end == null ? null : new TimeWindow(start, end);
    }

    private static OffsetDateTime optionalDate(String value, String label) {
        if (value == null) return null;
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException ex) {
            throw new DashdocTransportMappingException("Date Dashdoc invalide (" + label + ")");
        }
    }

    public String externalId(JsonNode transport) {
        String uid = text(transport, "uid");
        String remoteId = text(transport, "remote_id");
        String externalId = uid != null ? uid : remoteId;
        if (externalId == null) {
            throw new DashdocTransportMappingException("Identifiant Dashdoc absent");
        }
        return externalId;
    }

    private static Address readAddress(JsonNode address, String label) {
        JsonNode latitude = address.path("latitude");
        JsonNode longitude = address.path("longitude");
        if (!latitude.isNumber() || !longitude.isNumber()) {
            throw new DashdocTransportMappingException("Coordonnées absentes pour le " + label);
        }

        double lat = latitude.asDouble();
        double lng = longitude.asDouble();
        if (!Double.isFinite(lat) || lat < -90 || lat > 90 || !Double.isFinite(lng) || lng < -180 || lng > 180) {
            throw new DashdocTransportMappingException("Coordonnées invalides pour le " + label);
        }

        String name = text(address, "name");
        String addressLine = text(address, "address");
        String city = text(address, "city");
        String postcode = text(address, "postcode");
        StringBuilder fullAddress = new StringBuilder();
        appendAddressPart(fullAddress, addressLine);
        appendAddressPart(fullAddress, postcode);
        appendAddressPart(fullAddress, city);

        return new Address(
            name == null ? fullAddress.toString() : name,
            fullAddress.isEmpty() ? null : fullAddress.toString(),
            lat,
            lng);
    }

    private static Driver findDriver(String displayName, List<Driver> drivers) {
        List<Driver> matches = matchingDrivers(displayName, drivers);
        if (matches.size() != 1) {
            throw new DashdocTransportMappingException("Correspondance conducteur introuvable ou ambiguë");
        }
        return matches.getFirst();
    }

    private static List<Driver> matchingDrivers(String displayName, List<Driver> drivers) {
        String normalizedName = normalizeName(displayName);
        if (normalizedName.isEmpty()) return List.of();
        return drivers.stream()
            .filter(driver -> normalizeName(driver.getFirstName() + " " + driver.getLastName()).equals(normalizedName))
            .toList();
    }

    private static Tractor findTractor(String registration, List<Tractor> tractors) {
        String normalizedRegistration = normalizeRegistration(registration);
        List<Tractor> matches = tractors.stream()
            .filter(tractor -> normalizeRegistration(tractor.getRegistration()).equals(normalizedRegistration))
            .toList();
        if (normalizedRegistration.isEmpty() || matches.size() != 1) {
            throw new DashdocTransportMappingException("Correspondance tracteur introuvable ou ambiguë");
        }
        return matches.getFirst();
    }

    private static SemiTrailer findSemiTrailer(JsonNode trailerNodes, List<SemiTrailer> semiTrailers) {
        if (trailerNodes.isMissingNode() || trailerNodes.isNull()
                || (trailerNodes.isArray() && trailerNodes.isEmpty())) {
            return null;
        }
        if (!trailerNodes.isArray() || trailerNodes.size() != 1) {
            throw new DashdocTransportMappingException("Le transport contient plusieurs remorques");
        }

        String registration = text(trailerNodes.get(0), "license_plate");
        String normalizedRegistration = normalizeRegistration(registration);
        List<SemiTrailer> matches = semiTrailers.stream()
            .filter(trailer -> normalizeRegistration(trailer.getRegistration()).equals(normalizedRegistration))
            .toList();
        if (normalizedRegistration.isEmpty() || matches.size() != 1) {
            throw new DashdocTransportMappingException("Correspondance semi-remorque introuvable ou ambiguë");
        }
        return matches.getFirst();
    }

    private static String normalizeName(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD);
        return DIACRITICS.matcher(normalized).replaceAll("")
            .trim()
            .replaceAll("\\s+", " ")
            .toLowerCase(java.util.Locale.ROOT);
    }

    private static String normalizeRegistration(String value) {
        return value == null ? "" : NON_ALPHANUMERIC.matcher(value).replaceAll("").toUpperCase(java.util.Locale.ROOT);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isValueNode()) {
            return null;
        }
        String text = value.asText().trim();
        return text.isEmpty() ? null : text;
    }

    private static BigDecimal parseDecimal(String value) {
        if (value == null || value.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException exception) {
            throw new DashdocTransportMappingException("Chiffre d’affaires Dashdoc invalide");
        }
    }

    private static void appendAddressPart(StringBuilder target, String value) {
        if (value == null) {
            return;
        }
        if (!target.isEmpty()) {
            target.append(", ");
        }
        target.append(value);
    }

    private record Address(String name, String address, double latitude, double longitude) {
    }

    private record Assignment(Driver driver, Tractor tractor, SemiTrailer semiTrailer) {
    }

    private record TimeWindow(OffsetDateTime start, OffsetDateTime end) {
    }
}

package com.optiroute.backend.service.dashdoc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.optiroute.backend.dto.request.transport.TransportRequest;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.Tractor;
import com.optiroute.backend.entity.vehicle.TrailerType;
import com.optiroute.backend.type.RouteTimeMode;

class DashdocTransportMapperTest {

    private final DashdocTransportMapper mapper = new DashdocTransportMapper();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void mapsSegmentsIndependentlyAndUsesSiteSlotsInsteadOfRealLoading() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode first = (ObjectNode) transport.withArray("segments").get(0);
        first.put("uid", "one");
        first.put("sort_order", 0);
        ObjectNode origin = (ObjectNode) first.path("origin");
        origin.put("category", "loading");
        origin.put("real_start", "2026-11-20T09:39:00+01:00");
        origin.put("real_end", "2026-11-20T10:31:00+01:00");
        origin.putArray("slots").addObject()
            .put("start", "2026-11-20T09:30:00+01:00").put("end", "2026-11-20T11:00:00+01:00");
        ((ObjectNode) first.path("destination")).putArray("slots").addObject()
            .put("start", "2026-11-20T12:00:00+01:00").put("end", "2026-11-20T15:00:00+01:00");
        ObjectNode second = first.deepCopy();
        second.put("uid", "two");
        second.put("sort_order", 1);
        ((ObjectNode) second.path("origin")).put("category", "breaking");
        ((ObjectNode) second.path("trucker")).put("display_name", "Alex Durand");
        ((ObjectNode) second.path("vehicle")).put("license_plate", "ZZ999YY");
        transport.withArray("segments").add(second);
        Driver driver = new Driver();
        driver.setId(7L); driver.setFirstName("Camille"); driver.setLastName("Martin");
        Driver secondDriver = new Driver();
        secondDriver.setId(8L); secondDriver.setFirstName("Alex"); secondDriver.setLastName("Durand");
        Tractor tractor = new Tractor();
        tractor.setId(9L); tractor.setRegistration("AB123CD");
        Tractor secondTractor = new Tractor();
        secondTractor.setId(10L); secondTractor.setRegistration("ZZ999YY");

        var segments = mapper.mapSegments(transport, List.of(driver, secondDriver), List.of(tractor, secondTractor), List.of(trailer(1L, "XY456ZZ")));

        assertEquals(2, segments.size());
        assertEquals(OffsetDateTime.parse("2026-11-20T09:30:00+01:00"), segments.getFirst().loadingStart());
        var timing = mapper.snapshotTimings(transport).getFirst();
        assertEquals(OffsetDateTime.parse("2026-11-20T09:30:00+01:00"), timing.loadingStart());
        assertEquals(OffsetDateTime.parse("2026-11-20T11:00:00+01:00"), timing.loadingEnd());
        assertFalse(timing.breakingOrigin());
        assertTrue(mapper.snapshotTimings(transport).getLast().breakingOrigin());
        assertNull(segments.getLast().loadingStart());
        assertEquals(8L, segments.getLast().request().driverId());
        assertEquals(10L, segments.getLast().request().tractorId());
        assertEquals(OffsetDateTime.parse("2026-11-20T12:00:00+01:00"), segments.getFirst().request().routeTime());
        assertEquals(OffsetDateTime.parse("2026-11-20T15:00:00+01:00"), segments.getFirst().request().serviceTiming().arrivalEnd());
    }

    @Test
    void ignoresRealLoadingWhenNoScheduledLoadingTimeExists() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode segment = (ObjectNode) transport.withArray("segments").get(0);
        segment.remove(List.of("scheduled_start_range", "scheduled_start"));
        ((ObjectNode) segment.path("origin")).put("category", "loading")
            .put("real_start", "2026-11-20T09:39:00+01:00");

        var request = mapWebhook(transport, List.of());
        assertEquals(RouteTimeMode.ARRIVAL, request.timeMode());
        var snapshot = mapper.snapshotTimings(transport).getFirst();
        assertNull(snapshot.loadingStart());
        assertFalse(snapshot.dateOnlyLoading());

        segment.remove(List.of("scheduled_end_range", "scheduled_end"));
        assertThrows(DashdocTransportMapper.MissingDateException.class, () -> mapWebhook(transport, List.of()));
    }

    @Test
    void usesNeighbouringDatesOrFailsImmediatelyWhenNoReferenceExists() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode first = (ObjectNode) transport.withArray("segments").get(0);
        first.put("uid", "one");
        first.remove(List.of("scheduled_start_range", "scheduled_end_range"));
        ObjectNode second = first.deepCopy();
        second.put("uid", "two");
        second.putObject("scheduled_start_range").put("start", "2026-11-20T14:00:00Z");
        transport.withArray("segments").add(second);
        Driver driver = new Driver();
        driver.setId(7L); driver.setFirstName("Camille"); driver.setLastName("Martin");
        Tractor tractor = new Tractor();
        tractor.setId(9L); tractor.setRegistration("AB123CD");
        var segments = mapper.mapSegments(transport, List.of(driver), List.of(tractor), List.of(trailer(1L, "XY456ZZ")));
        assertEquals(RouteTimeMode.ARRIVAL, segments.getFirst().request().timeMode());
        assertEquals(OffsetDateTime.parse("2026-11-20T14:00:00Z"), segments.getFirst().request().routeTime());
        assertEquals(RouteTimeMode.DEPARTURE, segments.getLast().request().timeMode());
        second.remove("scheduled_start_range");
        assertThrows(DashdocTransportMapper.MissingDateException.class,
            () -> mapper.mapSegments(transport, List.of(driver), List.of(tractor), List.of(trailer(1L, "XY456ZZ"))));
    }

    @Test
    void missingAssignmentOnAnySegmentIsIgnored() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode second = ((ObjectNode) transport.withArray("segments").get(0)).deepCopy();
        second.put("uid", "two");
        second.remove("vehicle");
        transport.withArray("segments").add(second);
        Driver driver = new Driver();
        driver.setId(7L); driver.setFirstName("Camille"); driver.setLastName("Martin");
        Tractor tractor = new Tractor();
        tractor.setId(9L); tractor.setRegistration("AB123CD");
        assertThrows(DashdocTransportMapper.IgnoredException.class,
            () -> mapper.mapSegments(transport, List.of(driver), List.of(tractor), List.of(trailer(1L, "XY456ZZ"))));
    }

    @Test
    void detectsAbsentOrUnknownDriverOnAnySegmentUsingNormalizedNames() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode first = (ObjectNode) transport.withArray("segments").get(0);
        ((ObjectNode) first.path("trucker")).put("display_name", " CAMILLE  MARTIN ");
        ObjectNode second = first.deepCopy();
        second.put("uid", "two");
        transport.withArray("segments").add(second);
        Driver driver = new Driver();
        driver.setFirstName("Camille"); driver.setLastName("Martin");

        assertFalse(mapper.hasAbsentOrUnknownDriver(transport, List.of(driver)));
        ((ObjectNode) second.path("trucker")).put("display_name", "Conducteur inconnu");
        assertTrue(mapper.hasAbsentOrUnknownDriver(transport, List.of(driver)));
        second.remove("trucker");
        assertTrue(mapper.hasAbsentOrUnknownDriver(transport, List.of(driver)));
        second.putNull("trucker");
        assertTrue(mapper.hasAbsentOrUnknownDriver(transport, List.of(driver)));
    }

    @Test
    void ambiguousDriverDoesNotTriggerDeletionAndRemainsIgnored() throws Exception {
        ObjectNode transport = webhookTransport();
        Driver first = new Driver();
        first.setFirstName("Camille"); first.setLastName("Martin");
        Driver second = new Driver();
        second.setFirstName("Camille"); second.setLastName("Martin");

        assertFalse(mapper.hasAbsentOrUnknownDriver(transport, List.of(first, second)));
        assertThrows(DashdocTransportMapper.IgnoredException.class,
            () -> mapper.mapSegments(transport, List.of(first, second), List.of(), List.of()));
    }

    @Test
    void malformedSegmentsDoNotTriggerDeletion() throws Exception {
        ObjectNode transport = webhookTransport();
        ((ObjectNode) transport.withArray("segments").get(0)).remove("trucker");
        transport.withArray("segments").add("invalid");
        assertThrows(DashdocTransportMappingException.class,
            () -> mapper.hasAbsentOrUnknownDriver(transport, List.of()));

        transport.withArray("segments").remove(1);
        ((ObjectNode) transport.withArray("segments").get(0)).put("trucker", "invalid");
        assertThrows(DashdocTransportMappingException.class,
            () -> mapper.hasAbsentOrUnknownDriver(transport, List.of()));
    }

    @Test
    void emptyFirstSiteSlotFallsBackToSegmentSchedule() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode segment = (ObjectNode) transport.withArray("segments").get(0);
        ((ObjectNode) segment.path("destination")).putArray("slots").addObject();
        assertEquals(OffsetDateTime.parse("2026-11-20T15:00:00Z"),
            mapWebhook(transport, List.of()).routeTime());
    }

    @ParameterizedTest
    @CsvSource({
        "2026-12-10T23:00:00Z,2026-12-11T22:59:00Z",
        "2026-07-10T22:00:00Z,2026-07-11T21:59:00Z",
        "2026-03-28T23:00:00Z,2026-03-29T21:59:00Z"
    })
    void dateOnlyDeliveryUsesLoadingInsteadOfMidnight(String start, String end) throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode segment = (ObjectNode) transport.withArray("segments").get(0);
        ((ObjectNode) segment.path("origin")).put("category", "loading");
        ((ObjectNode) segment.path("destination")).putArray("slots").addObject()
            .put("start", start).put("end", end);
        segment.put("scheduled_end", start);

        var request = mapWebhook(transport, List.of());

        assertEquals(RouteTimeMode.DEPARTURE, request.timeMode());
        assertEquals(request.serviceTiming().departureStart(), request.routeTime());
        assertNull(request.serviceTiming().arrivalStart());
        assertNull(request.serviceTiming().arrivalEnd());
    }

    @Test
    void dateOnlyLoadingKeepsTheDeliveryTargetWithoutLoadingConstraint() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode segment = (ObjectNode) transport.withArray("segments").get(0);
        ((ObjectNode) segment.path("origin")).put("category", "loading").putArray("slots").addObject()
            .put("start", "2026-12-10T23:00:00Z").put("end", "2026-12-11T22:59:00Z");

        var request = mapWebhook(transport, List.of());

        assertEquals(RouteTimeMode.ARRIVAL, request.timeMode());
        assertNull(request.serviceTiming().departureStart());
        assertNull(request.serviceTiming().departureEnd());
        var snapshot = mapper.snapshotTimings(transport).getFirst();
        assertNull(snapshot.loadingStart());
        assertTrue(snapshot.dateOnlyLoading());
    }

    @Test
    void onlyDateWindowsAreIgnoredAndDoNotFallBackToScheduledPoint() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode segment = (ObjectNode) transport.withArray("segments").get(0);
        segment.putObject("scheduled_start_range")
            .put("start", "2026-12-10T23:00:00Z").put("end", "2026-12-11T22:59:00Z");
        segment.putObject("scheduled_end_range")
            .put("start", "2026-12-10T23:00:00Z").put("end", "2026-12-11T22:59:00Z");
        segment.put("scheduled_start", "2026-12-10T23:00:00Z");
        segment.put("scheduled_end", "2026-12-10T23:00:00Z");

        assertThrows(DashdocTransportMapper.IgnoredException.class,
            () -> mapWebhook(transport, List.of()));
    }

    @Test
    void midnightWithAPreciseEndRemainsAnArrivalTarget() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode segment = (ObjectNode) transport.withArray("segments").get(0);
        ((ObjectNode) segment.path("destination")).putArray("slots").addObject()
            .put("start", "2026-12-11T00:00:00+01:00").put("end", "2026-12-11T08:00:00+01:00");

        var request = mapWebhook(transport, List.of());

        assertEquals(RouteTimeMode.ARRIVAL, request.timeMode());
        assertEquals(OffsetDateTime.parse("2026-12-11T00:00:00+01:00"), request.routeTime());
    }

    @Test
    void usesShipperNameAndMatchesTrailerByNormalizedPlate() throws Exception {
        ObjectNode transport = webhookTransport();
        ((ObjectNode) transport.withArray("deliveries").get(0))
            .putObject("shipper_address").put("name", "Donneur d'ordre");
        ((ObjectNode) transport.withArray("segments").get(0))
            .putArray("trailers").addObject().put("license_plate", " xy 456 zz ");
        SemiTrailer trailer = trailer(4L, "XY-456-ZZ");

        var request = mapWebhook(transport, List.of(trailer));

        assertEquals("Donneur d'ordre", request.name());
        assertEquals(4L, request.semiTrailerId());
    }

    @Test
    void fallsBackToShipperCompanyOrLocationsForName() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode shipper = ((ObjectNode) transport.withArray("deliveries").get(0))
            .putObject("shipper_address");
        shipper.put("name", " ");
        shipper.putObject("company").put("name", "Entreprise");
        assertEquals("Entreprise", mapWebhook(transport, List.of()).name());

        shipper.remove("company");
        assertEquals("Dépôt - Client", mapWebhook(transport, List.of()).name());
    }

    @Test
    void rejectsUnmatchedOrAmbiguousTrailer() throws Exception {
        ObjectNode transport = webhookTransport();
        ((ObjectNode) transport.withArray("segments").get(0))
            .putArray("trailers").addObject().put("license_plate", "xy456zz");

        var missing = assertThrows(DashdocTransportMappingException.class,
            () -> mapWebhook(transport, List.of(trailer(1L, "AB-123-CD"))));
        assertEquals("Correspondance semi-remorque introuvable ou ambiguë", missing.getMessage());
        assertThrows(DashdocTransportMappingException.class,
            () -> mapWebhook(transport, List.of(trailer(1L, "XY-456-ZZ"), trailer(2L, "XY456ZZ"))));
    }

    @Test
    void missingTrailerOrTypeIgnoresTheWholeTransport() throws Exception {
        ObjectNode transport = webhookTransport();
        ((ObjectNode) transport.withArray("segments").get(0)).putArray("trailers");
        assertThrows(DashdocTransportMapper.IgnoredException.class, () -> mapWebhook(transport, List.of()));

        ((ObjectNode) transport.withArray("segments").get(0))
            .putArray("trailers").addObject().put("license_plate", "XY456ZZ");
        SemiTrailer trailer = trailer(1L, "XY456ZZ");
        trailer.setTrailerType(null);
        assertThrows(DashdocTransportMapper.IgnoredException.class, () -> mapWebhook(transport, List.of(trailer)));
    }

    @Test
    void onlyFirstAndLastSegmentsUseTheirOwnTrailerTypeDurations() throws Exception {
        ObjectNode transport = webhookTransport();
        ObjectNode first = (ObjectNode) transport.withArray("segments").get(0);
        first.put("sort_order", 0);
        ObjectNode second = first.deepCopy();
        second.put("uid", "second");
        second.put("sort_order", 1);
        ObjectNode third = first.deepCopy();
        third.put("uid", "third");
        third.put("sort_order", 2);
        third.putArray("trailers").addObject().put("license_plate", "ZZ999YY");
        second.putArray("trailers").addObject().put("license_plate", "ZZ999YY");
        transport.withArray("segments").add(second);
        transport.withArray("segments").add(third);
        Driver driver = new Driver();
        driver.setId(7L); driver.setFirstName("Camille"); driver.setLastName("Martin");
        Tractor tractor = new Tractor();
        tractor.setId(9L); tractor.setRegistration("AB123CD");
        SemiTrailer firstTrailer = trailer(1L, "XY456ZZ");
        firstTrailer.getTrailerType().setLoadingDuration(15);
        firstTrailer.getTrailerType().setUnloadingDuration(20);
        SemiTrailer secondTrailer = trailer(2L, "ZZ999YY");
        secondTrailer.getTrailerType().setLoadingDuration(45);
        secondTrailer.getTrailerType().setUnloadingDuration(60);

        var segments = mapper.mapSegments(transport, List.of(driver), List.of(tractor), List.of(firstTrailer, secondTrailer));

        assertEquals(15, segments.getFirst().request().serviceTiming().loadingDurationMinutes());
        assertEquals(0, segments.getFirst().request().serviceTiming().unloadingDurationMinutes());
        assertEquals(0, segments.get(1).request().serviceTiming().loadingDurationMinutes());
        assertEquals(0, segments.get(1).request().serviceTiming().unloadingDurationMinutes());
        assertEquals(0, segments.getLast().request().serviceTiming().loadingDurationMinutes());
        assertEquals(60, segments.getLast().request().serviceTiming().unloadingDurationMinutes());

        third.put("sort_order", -1);
        var reordered = mapper.mapSegments(transport, List.of(driver), List.of(tractor), List.of(firstTrailer, secondTrailer));
        assertEquals(45, reordered.getFirst().request().serviceTiming().loadingDurationMinutes());
        assertEquals(0, reordered.get(1).request().serviceTiming().loadingDurationMinutes());
        assertEquals(0, reordered.get(1).request().serviceTiming().unloadingDurationMinutes());
        assertEquals(60, reordered.getLast().request().serviceTiming().unloadingDurationMinutes());
    }

    @Test
    void singleSegmentUsesBothDurationsOfItsTrailerType() throws Exception {
        ObjectNode transport = webhookTransport();
        SemiTrailer trailer = trailer(1L, "XY456ZZ");
        trailer.getTrailerType().setLoadingDuration(15);
        trailer.getTrailerType().setUnloadingDuration(60);

        var timing = mapWebhook(transport, List.of(trailer)).serviceTiming();
        assertEquals(15, timing.loadingDurationMinutes());
        assertEquals(60, timing.unloadingDurationMinutes());
    }

    private ObjectNode webhookTransport() throws Exception {
        return (ObjectNode) jsonMapper.readTree("""
            {
              "uid": "dashdoc-test",
              "deliveries": [{}],
              "segments": [{
                "uid": "segment-1",
                "trucker": {"display_name": "Camille Martin"},
                "vehicle": {"license_plate": "AB123CD"},
                "trailers": [{"license_plate":"XY456ZZ"}],
                "origin": {"address": {"name": "Dépôt", "latitude": 45, "longitude": 4}},
                "destination": {"address": {"name": "Client", "latitude": 48, "longitude": 2}},
                "scheduled_start_range": {"start": "2026-11-20T07:00:00Z", "end": "2026-11-20T08:00:00Z"},
                "scheduled_end_range": {"start": "2026-11-20T15:00:00Z", "end": "2026-11-20T16:00:00Z"}
              }]
            }
            """);
    }

    private TransportRequest mapWebhook(
            JsonNode transport, List<SemiTrailer> trailers) {
        Driver driver = new Driver();
        driver.setId(7L);
        driver.setFirstName("Camille");
        driver.setLastName("Martin");
        Tractor tractor = new Tractor();
        tractor.setId(9L);
        tractor.setRegistration("AB-123-CD");
        List<SemiTrailer> available = trailers.isEmpty() ? List.of(trailer(99L, "XY456ZZ")) : trailers;
        return mapper.mapSegments(transport, List.of(driver), List.of(tractor), available).getFirst().request();
    }

    private SemiTrailer trailer(Long id, String registration) {
        SemiTrailer trailer = new SemiTrailer();
        trailer.setId(id);
        trailer.setRegistration(registration);
        trailer.setTrailerType(new TrailerType());
        return trailer;
    }

    @Test
    void mapsSingleDeliveryUsingNormalizedDriverAndVehicleIdentity() throws Exception {
        JsonNode transport = jsonMapper.readTree("""
            {
              "uid": "dashdoc-uid-1",
              "sequential_id": 1234,
              "agreed_price_total": 875.50,
              "pricing_total_price": "912.34",
              "deliveries": [{
                "origin": {
                  "address": {"name": "Entrepôt", "address": "1 rue A", "city": "Lyon", "latitude": 45.75, "longitude": 4.85},
                  "slots": [{"start": "2026-11-20T07:00:00+01:00", "end": "2026-11-20T09:00:00+01:00"}]
                },
                "destination": {
                  "address": {"name": "Client", "address": "2 rue B", "city": "Paris", "latitude": 48.85, "longitude": 2.35},
                  "slots": [{"start": "2026-11-20T15:00:00+01:00", "end": "2026-11-20T18:00:00+01:00"}]
                }
              }],
              "segments": [{
                "uid": "segment-1",
                "trucker": {"display_name": " ELODIE  DUPONT "},
                "vehicle": {"license_plate": "ab 123 cd"},
                "trailers": [{"license_plate":"XY456ZZ"}],
                "sort_order": 0,
                "origin": {
                  "address": {"name": "Origine segment", "address": "3 rue C", "city": "Avignon", "latitude": 44.12312, "longitude": 5.18025}
                },
                "destination": {
                  "address": {"name": "Destination segment", "address": "4 rue D", "city": "Marseille", "latitude": 43.2965, "longitude": 5.3698}
                },
                "scheduled_start_range": {"start": "2026-11-20T08:00:00Z", "end": "2026-11-20T09:00:00Z"},
                "scheduled_start": "2026-11-20T08:00:00Z",
                "scheduled_end_range": {"start": "2026-11-20T10:00:00Z", "end": "2026-11-20T10:00:00Z"}
              }]
            }
            """);
        Driver driver = new Driver();
        driver.setId(7L);
        driver.setFirstName("Élodie");
        driver.setLastName("Dupont");
        Tractor tractor = new Tractor();
        tractor.setId(9L);
        tractor.setRegistration("AB-123-CD");

        var request = mapper.mapSegments(
            transport,
            List.of(driver),
            List.of(tractor),
            List.of(trailer(1L, "XY456ZZ"))).getFirst().request();

        assertEquals("dashdoc-uid-1", request.externalId());
        assertEquals("DASHDOC", request.externalSource());
        assertEquals(7L, request.driverId());
        assertEquals(9L, request.tractorId());
        assertEquals(1L, request.semiTrailerId());
        assertEquals(RouteTimeMode.ARRIVAL, request.timeMode());
        assertEquals(OffsetDateTime.parse("2026-11-20T10:00:00Z"), request.routeTime());
        assertEquals(912.34, request.revenue().doubleValue());
        assertEquals("3 rue C, Avignon", request.originAddress());
        assertEquals(44.12312, request.originLat());
        assertEquals(5.18025, request.originLng());
        assertEquals("4 rue D, Marseille", request.destinationAddress());
        assertEquals(43.2965, request.destinationLat());
        assertEquals(5.3698, request.destinationLng());
        assertEquals(30, request.serviceTiming().loadingDurationMinutes());
        assertEquals(OffsetDateTime.parse("2026-11-20T08:00:00Z"), request.serviceTiming().departureStart());
        assertEquals(OffsetDateTime.parse("2026-11-20T09:00:00Z"), request.serviceTiming().departureEnd());
        assertEquals(OffsetDateTime.parse("2026-11-20T10:00:00Z"), request.serviceTiming().arrivalStart());
        assertEquals(request.serviceTiming().arrivalStart(), request.serviceTiming().arrivalEnd());
    }

    @Test
    void skipsWhenNoDriverMappingExists() throws Exception {
        JsonNode transport = jsonMapper.readTree("""
            {
              "uid": "dashdoc-uid-2",
              "deliveries": [{
                "origin": {"address": {"latitude": 45, "longitude": 4}, "slots": [{"start": "2026-11-20T07:00:00Z", "end": "2026-11-20T08:00:00Z"}]},
                "destination": {"address": {"latitude": 48, "longitude": 2}, "slots": [{"start": "2026-11-20T15:00:00Z", "end": "2026-11-20T16:00:00Z"}]}
              }],
              "segments": [{
                "uid": "segment-1",
                "trucker": {"display_name": "Inconnu"},
                "vehicle": {"license_plate": "AB123CD"},
                "trailers": [],
                "origin": {"address": {"latitude": 45, "longitude": 4}},
                "destination": {"address": {"latitude": 48, "longitude": 2}},
                "scheduled_start_range": {"start": "2026-11-20T07:00:00Z", "end": "2026-11-20T08:00:00Z"},
                "scheduled_end_range": {"start": "2026-11-20T15:00:00Z", "end": "2026-11-20T16:00:00Z"}
              }]
            }
            """);
        Tractor tractor = new Tractor();
        tractor.setId(9L);
        tractor.setRegistration("AB123CD");

        DashdocTransportMappingException exception = assertThrows(
            DashdocTransportMappingException.class,
            () -> mapper.mapSegments(transport,
                List.of(), List.of(tractor), List.of()));

        assertEquals("Correspondance conducteur introuvable ou ambiguë", exception.getMessage());
    }

    @Test
    void acceptsTransportsWithMultipleDeliveries() throws Exception {
        ObjectNode transport = webhookTransport();
        transport.withArray("deliveries").addObject();
        assertEquals("dashdoc-test", mapWebhook(transport, List.of()).externalId());
    }

    @Test
    void preservesArrivalInstantAcrossDaylightSavingChanges() throws Exception {
        JsonNode transport = jsonMapper.readTree("""
            {
              "uid": "dashdoc-dst",
              "deliveries": [{
                "origin": {"address": {"latitude": 45, "longitude": 4}},
                "destination": {"address": {"latitude": 48, "longitude": 2}}
              }],
              "segments": [{
                "uid": "segment-1",
                "sort_order": 0,
                "origin": {"address": {"latitude": 45, "longitude": 4}},
                "destination": {"address": {"latitude": 48, "longitude": 2}},
                "scheduled_start_range": {"start": "2026-03-28T23:30:00Z", "end": "2026-03-29T01:30:00Z"},
                "scheduled_start": "2026-03-29T01:15:00Z",
                "scheduled_end_range": {"start": "2026-03-29T02:00:00Z", "end": "2026-03-29T02:30:00Z"},
                "trucker": {"display_name": "Camille Martin"},
                "vehicle": {"license_plate": "AB123CD"},
                "trailers": [{"license_plate":"XY456ZZ"}]
              }]
            }
            """);
        Driver driver = new Driver();
        driver.setId(7L);
        driver.setFirstName("Camille");
        driver.setLastName("Martin");
        Tractor tractor = new Tractor();
        tractor.setId(9L);
        tractor.setRegistration("AB123CD");

        var request = mapper.mapSegments(
            transport,
            List.of(driver),
            List.of(tractor),
            List.of(trailer(1L, "XY456ZZ"))).getFirst().request();

        assertEquals(OffsetDateTime.parse("2026-03-29T02:00:00Z"), request.routeTime());
        assertEquals(OffsetDateTime.parse("2026-03-29T04:00+02:00"), request.routeTime().atZoneSameInstant(
            java.time.ZoneId.of("Europe/Paris")).toOffsetDateTime());
    }
}

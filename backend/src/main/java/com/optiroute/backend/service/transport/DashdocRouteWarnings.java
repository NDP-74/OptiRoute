package com.optiroute.backend.service.transport;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.time.ZoneId;

import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.service.dashdoc.DashdocTransportMapper.SegmentTiming;
import com.optiroute.backend.service.transport.PlanningSettingsService.PlanningSettingsValues;

final class DashdocRouteWarnings {
    static Comparator<Route> correctedOrder() {
        return Comparator.comparing(Route::getDepartureStart, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Route::getId);
    }

    static Comparator<Route> order(Map<String, SegmentTiming> snapshot) {
        return Comparator.comparingInt((Route route) -> {
            SegmentTiming segment = route.getSegmentUid() == null ? null : snapshot.get(route.getSegmentUid());
            return segment == null ? Integer.MAX_VALUE : segment.order();
        }).thenComparing(Route::getId);
    }

    private DashdocRouteWarnings() {}

    static List<String> forRoute(Route route, List<Route> ordered, Map<String, SegmentTiming> snapshot,
            PlanningSettingsValues settings) {
        List<String> warnings = new ArrayList<>();
        if (route.getSegmentUid() == null) return warnings;
        int index = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (java.util.Objects.equals(ordered.get(i).getId(), route.getId())) {
                index = i;
                break;
            }
        }
        SegmentTiming segment = snapshot.get(route.getSegmentUid());
        boolean lastPart = index >= 0 && (index == ordered.size() - 1
            || !java.util.Objects.equals(ordered.get(index + 1).getSegmentUid(), route.getSegmentUid()));
        if (lastPart && segment != null && segment.arrivalEnd() != null && route.getArrivalStart() != null
                && route.getArrivalStart().isAfter(segment.arrivalEnd())) {
            warnings.add("Arrivée après la fin du créneau de livraison.");
        }
        if (index > 0) {
            Route previous = ordered.get(index - 1);
            if (previous.getArrivalStart() != null && route.getDepartureStart() != null
                    && previous.getArrivalStart().isAfter(route.getDepartureStart())) {
                warnings.add("Départ avant l'arrivée du trajet précédent.");
            }
        }
        if (route.getDepartureStart() != null && route.getArrivalStart() != null) {
            var start = route.getDepartureStart().atZoneSameInstant(ZoneId.of("Europe/Paris"));
            var end = route.getArrivalStart().atZoneSameInstant(ZoneId.of("Europe/Paris"));
            if (start.toLocalTime().isBefore(settings.dayStartTime())
                    || end.toLocalTime().isAfter(settings.dayEndTime())
                    || !start.toLocalDate().equals(end.toLocalDate())) {
                warnings.add("Horaires hors de la plage habituelle de " + settings.dayStartTime()
                    + " à " + settings.dayEndTime() + ".");
            }
        }
        return warnings;
    }
}

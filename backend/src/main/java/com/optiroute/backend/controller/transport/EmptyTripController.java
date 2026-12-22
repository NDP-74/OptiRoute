package com.optiroute.backend.controller.transport;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.entity.transport.EmptyTripLink;
import com.optiroute.backend.repository.transport.EmptyTripLinkRepository;
import com.optiroute.backend.service.transport.EmptyTripService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/dashdoc/empty-trips")
@RequiredArgsConstructor
public class EmptyTripController {
    private final EmptyTripLinkRepository links;
    private final JdbcTemplate jdbc;
    private final EmptyTripService emptyTrips;

    @PostMapping("/reconcile")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestReconciliation() {
        emptyTrips.requestReconciliation();
    }

    @GetMapping
    public LinkPage list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) LinkStatus status,
            @RequestParam(defaultValue = "ID_DESC") LinkSort sort) {
        if (page < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page invalide.");
        var pageable = PageRequest.of(page, 20, sort.sort);
        var result = status == null ? links.findAll(pageable) : links.findByStatus(status.name(), pageable);
        String refreshError = jdbc.queryForObject("select last_error from empty_trip_refresh where id = 1", String.class);
        return new LinkPage(result.getContent().stream().map(LinkResponse::from).toList(), result.hasNext(), refreshError);
    }

    public enum LinkStatus { PENDING, DONE, FAILED }

    public enum LinkSort {
        ID_DESC(Sort.by(Sort.Order.desc("id"))),
        ID_ASC(Sort.by(Sort.Order.asc("id"))),
        ROUTES(Sort.by(Sort.Order.asc("previousRouteId"), Sort.Order.asc("nextRouteId"), Sort.Order.desc("id"))),
        STATUS(Sort.by(Sort.Order.asc("status"), Sort.Order.desc("id")));

        private final Sort sort;

        LinkSort(Sort sort) {
            this.sort = sort;
        }
    }

    public record LinkPage(List<LinkResponse> links, boolean hasNext, String refreshError) {}
    public record LinkResponse(String id, Long previousRouteId, Long nextRouteId, Long generatedServiceId,
            String status, int attempts, OffsetDateTime nextAttempt, String warning, String lastError) {
        static LinkResponse from(EmptyTripLink link) {
            return new LinkResponse(link.getId().toString(), link.getPreviousRouteId(), link.getNextRouteId(),
                link.getGeneratedServiceId(), link.getStatus(), link.getAttempts(), link.getNextAttempt(),
                link.getWarning(), link.getLastError());
        }
    }
}

package com.optiroute.backend.entity.transport;

import java.time.OffsetDateTime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "empty_trip_link", uniqueConstraints = @UniqueConstraint(columnNames = {"previous_route_id", "next_route_id"}))
@Getter
@Setter
public class EmptyTripLink {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long previousRouteId;
    @Column(nullable = false)
    private Long nextRouteId;
    @Column(nullable = false, unique = true, columnDefinition = "text")
    private String connectionKey;
    @Column(unique = true)
    private Long generatedServiceId;

    private boolean resolvesOverlap;
    private long overlapShiftSeconds;

    @Column(nullable = false, columnDefinition = "text")
    private String inputSignature;
    @Column(nullable = false)
    private String status = "PENDING";
    private int attempts;
    @Column(nullable = false)
    private OffsetDateTime nextAttempt = OffsetDateTime.now();
    @Column(columnDefinition = "text")
    private String warning;
    @Column(columnDefinition = "text")
    private String lastError;
}

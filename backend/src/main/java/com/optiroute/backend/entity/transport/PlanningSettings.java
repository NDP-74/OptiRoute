package com.optiroute.backend.entity.transport;

import java.time.LocalTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
@Table(name = "planning_settings")
public class PlanningSettings {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "day_start_time", nullable = false)
    private LocalTime dayStartTime;

    @Column(name = "day_end_time", nullable = false)
    private LocalTime dayEndTime;

    @Column(name = "short_distance_parking_max_distance_km", nullable = false)
    private Integer shortDistanceParkingMaxDistanceKm;

    @Column(name = "dashdoc_webhook_paused", nullable = false)
    private Boolean dashdocWebhookPaused;
}

package com.optiroute.backend.entity.fee;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.entity.driver.Driver;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "driver_fee")
@Getter
@Setter
public class DriverFee {
    public enum Origin { ESTIMATED, DRIVER }
    public enum Status { PENDING, CONFIRMED, DENIED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "driver_id", nullable = false)
    private Driver driver;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cost_parameter_id", nullable = false)
    private CostParameter costParameter;

    @Column(name = "label_snapshot", nullable = false, length = 100)
    private String labelSnapshot;

    @Column(name = "action_date", nullable = false)
    private LocalDate actionDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Origin origin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "source_route_id")
    private Long sourceRouteId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "due_at", nullable = false)
    private OffsetDateTime dueAt;

    @Column(name = "responded_at")
    private OffsetDateTime respondedAt;
}

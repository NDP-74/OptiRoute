package com.optiroute.backend.entity.absence;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "absence_request")
@Getter
@Setter
public class AbsenceRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "driver_id", nullable = false)
    private Driver driver;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "absence_type_id", nullable = false)
    private AbsenceType absenceType;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "start_part", nullable = false, length = 20)
    private DayPart startPart = DayPart.MORNING;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_part", nullable = false, length = 20)
    private DayPart endPart = DayPart.AFTERNOON;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AbsenceStatus status = AbsenceStatus.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
    }
}

package com.optiroute.backend.entity.absence;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.math.BigDecimal;

import com.optiroute.backend.entity.EntityUtils;
import com.optiroute.backend.entity.User;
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
public class AbsenceRequest extends EntityUtils {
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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by_user_id")
    private User decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "debited_account_id")
    private LeaveAccount debitedAccount;

    @Column(name = "debited_days", precision = 9, scale = 2)
    private BigDecimal debitedDays;
}

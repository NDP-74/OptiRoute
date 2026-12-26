package com.optiroute.backend.entity.absence;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.optiroute.backend.entity.EntityUtils;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.type.absence.BalanceKind;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "leave_account")
@Getter
@Setter
public class LeaveAccount extends EntityUtils {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "driver_id", nullable = false)
    private Driver driver;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private BalanceKind kind;

    @Column(name = "period_start")
    private LocalDate periodStart;

    @Column(name = "period_end")
    private LocalDate periodEnd;

    @Column(nullable = false, precision = 9, scale = 2)
    private BigDecimal balance;

    @Version
    @Column(nullable = false)
    private Long version;
}

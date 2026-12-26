package com.optiroute.backend.entity.absence;

import com.optiroute.backend.entity.EntityUtils;
import com.optiroute.backend.type.absence.BalanceKind;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "absence_type")
@Getter
@Setter
public class AbsenceType extends EntityUtils {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private boolean active = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "balance_kind", length = 10)
    private BalanceKind balanceKind;
}

package com.optiroute.backend.service.fee;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import com.optiroute.backend.dto.fee.DriverFeeDtos.*;
import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.fee.DriverFee;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.cost.CostParameterRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.fee.DriverFeeRepository;
import com.optiroute.backend.service.driver.DriverAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DriverFeeService {
    static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    private final DriverFeeRepository fees;
    private final CostParameterRepository parameters;
    private final UserRepository users;
    private final DriverRepository drivers;
    private final Clock clock;

    @Autowired
    public DriverFeeService(DriverFeeRepository fees, CostParameterRepository parameters,
            UserRepository users, DriverRepository drivers) {
        this(fees, parameters, users, drivers, Clock.system(ZONE));
    }

    DriverFeeService(DriverFeeRepository fees, CostParameterRepository parameters,
            UserRepository users, DriverRepository drivers, Clock clock) {
        this.fees = fees;
        this.parameters = parameters;
        this.users = users;
        this.drivers = drivers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Overview overview(String login, YearMonth month) {
        Driver driver = DriverAccess.requireActive(login, users, drivers);
        return new Overview(LocalDate.now(clock.withZone(ZONE)),
            parameters.findByActiveTrueAndRequiresDriverConfirmationTrueOrderByLabelAscIdAsc().stream()
                .map(p -> new Type(p.getId(), p.getLabel())).toList(),
            fees.findByDriverIdAndStatusOrderByActionDateAscIdAsc(driver.getId(), DriverFee.Status.PENDING)
                .stream().map(this::response).toList(),
            month(driver.getId(), month));
    }

    @Transactional(readOnly = true)
    public List<Fee> month(Long driverId, YearMonth month) {
        return fees.findByDriverIdAndActionDateGreaterThanEqualAndActionDateLessThanOrderByActionDateAscIdAsc(
            driverId, month.atDay(1), month.plusMonths(1).atDay(1)).stream().map(this::response).toList();
    }

    @Transactional
    public Fee create(String login, Input input) {
        Driver driver = DriverAccess.requireActive(login, users, drivers);
        if (input.actionDate().isAfter(LocalDate.now(clock.withZone(ZONE)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La date ne peut pas être future.");
        }
        CostParameter parameter = parameters.findById(input.costParameterId())
            .filter(p -> p.isActive() && p.isRequiresDriverConfirmation())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Ce type de frais n'est plus disponible."));
        OffsetDateTime now = OffsetDateTime.now(clock.withZone(ZONE));
        DriverFee fee = new DriverFee();
        fee.setDriver(driver);
        fee.setCostParameter(parameter);
        fee.setLabelSnapshot(parameter.getLabel());
        fee.setActionDate(input.actionDate());
        fee.setOrigin(DriverFee.Origin.DRIVER);
        fee.setStatus(DriverFee.Status.CONFIRMED);
        fee.setCreatedAt(now);
        fee.setDueAt(now.atZoneSameInstant(ZONE).plusMonths(1).toOffsetDateTime());
        fee.setRespondedAt(now);
        return response(fees.saveAndFlush(fee));
    }

    @Transactional
    public Fee decide(String login, Long id, Decision decision) {
        Driver driver = DriverAccess.requireActive(login, users, drivers);
        if (decision.status() != DriverFee.Status.CONFIRMED && decision.status() != DriverFee.Status.DENIED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Décision invalide.");
        }
        DriverFee fee = fees.findOwnedForUpdate(id, driver.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Frais introuvable."));
        if (fee.getStatus() != DriverFee.Status.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce frais a déjà été traité.");
        }
        fee.setStatus(decision.status());
        fee.setRespondedAt(OffsetDateTime.now(clock.withZone(ZONE)));
        return response(fee);
    }

    private Fee response(DriverFee fee) {
        return new Fee(fee.getId(), fee.getDriver().getId(), fee.getCostParameter().getId(),
            fee.getLabelSnapshot(), fee.getActionDate(), fee.getOrigin(), fee.getStatus(), fee.getCreatedAt(),
            fee.getDueAt(), fee.getRespondedAt(), fee.getStatus() == DriverFee.Status.PENDING
                && OffsetDateTime.now(clock.withZone(ZONE)).isAfter(fee.getDueAt()));
    }
}

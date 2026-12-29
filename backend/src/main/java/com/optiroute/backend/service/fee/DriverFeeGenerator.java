package com.optiroute.backend.service.fee;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import com.optiroute.backend.dto.response.cost.AppliedCostResponse;
import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.fee.DriverFee;
import com.optiroute.backend.entity.transport.Route;
import com.optiroute.backend.repository.cost.CostParameterRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.fee.DriverFeeRepository;
import com.optiroute.backend.repository.transport.RouteRepository;
import com.optiroute.backend.service.transport.TransportCostService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Slf4j
public class DriverFeeGenerator {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final RouteRepository routes;
    private final DriverRepository drivers;
    private final CostParameterRepository parameters;
    private final DriverFeeRepository fees;
    private final TransportCostService costs;
    private final OffsetDateTime activatedAt;

    public DriverFeeGenerator(JdbcTemplate jdbc, TransactionTemplate transactions, RouteRepository routes,
            DriverRepository drivers, CostParameterRepository parameters, DriverFeeRepository fees,
            TransportCostService costs, @Value("${driver-fees.activated-at:}") String activation) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.routes = routes;
        this.drivers = drivers;
        this.parameters = parameters;
        this.fees = fees;
        this.costs = costs;
        if (activation == null || activation.isBlank()) {
            activatedAt = null;
            log.warn("Génération automatique des frais désactivée : DRIVER_FEES_ACTIVATED_AT n'est pas configuré.");
        } else {
            try {
                activatedAt = OffsetDateTime.parse(activation.trim());
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("DRIVER_FEES_ACTIVATED_AT doit être une date ISO avec décalage horaire.", ex);
            }
        }
    }

    @Scheduled(fixedDelayString = "${driver-fees.generation-delay-ms:300000}")
    public void generate() {
        if (activatedAt == null) return;
        for (int i = 0; i < 100; i++) {
            AtomicReference<Long> selected = new AtomicReference<>();
            try {
                if (!Boolean.TRUE.equals(transactions.execute(status -> generateNext(selected)))) return;
            } catch (RuntimeException ex) {
                log.error("Impossible de générer les confirmations de frais pour le trajet {} ; nouvelle tentative dans 30 minutes.", selected.get(), ex);
                if (selected.get() == null) return;
                try {
                    jdbc.update("""
                        update route set fees_retry_at = current_timestamp + interval '30 minutes'
                        where id = ? and fees_processed_at is null
                        """, selected.get());
                } catch (RuntimeException failure) {
                    log.error("Impossible d'enregistrer l'échec de génération des frais.", failure);
                    return;
                }
            }
        }
    }

    boolean generateNext(AtomicReference<Long> selectedRoute) {
        List<CostParameter> selected = parameters.findByActiveTrueAndRequiresDriverConfirmationTrueOrderByLabelAscIdAsc();
        if (selected.isEmpty()) return false;
        OffsetDateTime today = LocalDate.now(DriverFeeService.ZONE).atStartOfDay(DriverFeeService.ZONE).toOffsetDateTime();
        List<Long> ids = jdbc.queryForList("""
            select r.id from route r
            where r.driver_id is not null and r.start_date is not null
              and r.end_date >= ? and r.end_date < ?
              and r.fees_processed_at is null
              and (r.fees_retry_at is null or r.fees_retry_at <= current_timestamp)
            order by r.end_date, r.id limit 1 for update of r skip locked
            """, Long.class, activatedAt, today);
        if (ids.isEmpty()) return false;

        Long routeId = ids.getFirst();
        selectedRoute.set(routeId);
        Route route = routes.findById(routeId).orElseThrow();
        Driver driver = drivers.findById(route.getDriverId()).orElseThrow();
        var result = costs.calculate(route);
        List<AppliedCostResponse> applied = new ArrayList<>();
        applied.addAll(result.driver().costs());
        applied.addAll(result.vehicle().costs());
        applied.addAll(result.structure().costs());
        Map<Long, CostParameter> byId = selected.stream().collect(Collectors.toMap(CostParameter::getId, p -> p));
        var seen = new HashSet<Long>();
        OffsetDateTime now = OffsetDateTime.now(DriverFeeService.ZONE);
        for (AppliedCostResponse cost : applied) {
            CostParameter parameter = byId.get(cost.costParameterId());
            if (parameter == null || !seen.add(parameter.getId())) continue;
            DriverFee fee = new DriverFee();
            fee.setDriver(driver);
            fee.setCostParameter(parameter);
            fee.setLabelSnapshot(parameter.getLabel());
            fee.setActionDate(route.getDepartureStart().atZoneSameInstant(DriverFeeService.ZONE).toLocalDate());
            fee.setOrigin(DriverFee.Origin.ESTIMATED);
            fee.setStatus(DriverFee.Status.PENDING);
            fee.setSourceRouteId(routeId);
            fee.setCreatedAt(now);
            fee.setDueAt(now.atZoneSameInstant(DriverFeeService.ZONE).plusMonths(1).toOffsetDateTime());
            fees.save(fee);
        }
        jdbc.update("update route set fees_processed_at = ?, fees_retry_at = null where id = ?", now, routeId);
        return true;
    }
}

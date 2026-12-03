package com.optiroute.backend.service.route;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;

import com.optiroute.backend.dto.response.route.RouteCostDetailsDto;
import com.optiroute.backend.utils.MoneyUtils;

@Service
public class RouteCostService {

    private static final BigDecimal DIESEL_TAX_PER_LITRE = new BigDecimal("0.6075");

    public RouteCostDetailsDto calculateCosts(double distanceKm, double fuelConsumptionPer100Km, double fuelPrice, double tollCost) {

        double fuelUsed = (distanceKm / 100.0) * fuelConsumptionPer100Km;
        BigDecimal fuelPriceExcludingTax = MoneyUtils.divide(MoneyUtils.of(fuelPrice), 1.20).subtract(DIESEL_TAX_PER_LITRE);
        BigDecimal fuelCost = MoneyUtils.multiply(fuelPriceExcludingTax, fuelUsed);

        RouteCostDetailsDto dto = new RouteCostDetailsDto();
        dto.setFuelCost(fuelCost);
        dto.setTollCost(MoneyUtils.divide(MoneyUtils.of(tollCost), 1.20));
        dto.setTotalCost(dto.getFuelCost().add(dto.getTollCost()));

        return dto;
    }
}

package com.optiroute.backend.service.cost;

import java.util.ArrayList;
import java.util.List;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.optiroute.backend.dto.request.cost.CostCalculationContext;
import com.optiroute.backend.dto.response.cost.AppliedCostResponse;
import com.optiroute.backend.dto.response.cost.CostCategoryResponse;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.type.cost.CostParameterCategoryType;
import com.optiroute.backend.type.driver.DriverCostType;
import com.optiroute.backend.utils.MoneyUtils;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DriverCostService {
    public static final String SALARY_LABEL = "Salaire";

    private final WorkingDaysService workingDaysService;
    private final CostParameterEngine costParameterEngine;

    public CostCategoryResponse calculateCosts(Driver driver, CostCalculationContext context) {
        return calculateCosts(driver,context,List.of(context));
    }

    public CostCategoryResponse calculateCosts(Driver driver, CostCalculationContext context, List<CostCalculationContext> dailyContexts) {
        return calculateCosts(driver, context, dailyContexts, null);
    }

    public CostCategoryResponse calculateCosts(
        Driver driver,
        CostCalculationContext context,
        List<CostCalculationContext> dailyContexts,
        CostParameterSnapshot snapshot
    ) {

        List<AppliedCostResponse> costs = new ArrayList<>();

        // Salaire conducteur
        BigDecimal salaryCost = BigDecimal.ZERO;
        int workingDays = workingDaysService.getWorkingDaysInYear(context.date().getYear());
        if (driver.getAnnualSalary() != null && workingDays > 0 && context.dailyDriverDurationHours() > 0) {
            BigDecimal dailySalary = MoneyUtils.divide(driver.getAnnualSalary(), workingDays);
            salaryCost = MoneyUtils.multiply(dailySalary, context.driverWorkDurationHours() / context.dailyDriverDurationHours());
        }

        costs.add(new AppliedCostResponse(SALARY_LABEL, salaryCost));

        // CostParameters DRIVER
        costs.addAll(snapshot == null
            ? costParameterEngine.calculateCosts(CostParameterCategoryType.DRIVER,context,dailyContexts)
            : costParameterEngine.calculateCosts(CostParameterCategoryType.DRIVER,context,dailyContexts,snapshot));

        return CostCategoryResponse.of(costs);
    }

    public BigDecimal calculateSalaryForPeriod(Driver driver, LocalDate startDate, LocalDate endDateExclusive) {
        return calculateSalaryForPeriodExcludingDates(driver,startDate,endDateExclusive,Set.of());
    }

    public BigDecimal calculateSalaryForPeriodExcludingDates(Driver driver, LocalDate startDate, LocalDate endDateExclusive, Set<LocalDate> excludedDates) {
        BigDecimal annualSalary = driver.getAnnualSalary();
        if (driver.getCostType() != DriverCostType.FIXED || annualSalary == null || !startDate.isBefore(endDateExclusive)) {
            return BigDecimal.ZERO;
        }

        BigDecimal salary = BigDecimal.ZERO;
        LocalDate date = startDate;

        while (date.isBefore(endDateExclusive)) {
            if (!excludedDates.contains(date) && workingDaysService.isWorkingDay(date)) {
                int workingDaysInYear = workingDaysService.getWorkingDaysInYear(date.getYear());
                salary = salary.add(annualSalary.divide(BigDecimal.valueOf(workingDaysInYear),2,java.math.RoundingMode.HALF_UP));
            }
            date = date.plusDays(1);
        }

        return salary;
    }
}
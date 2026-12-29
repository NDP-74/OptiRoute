package com.optiroute.backend.service.cost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.optiroute.backend.dto.request.cost.CostCalculationContext;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.type.driver.DriverCostType;

class DriverCostServiceTest {
    @Test
    void excludesHolidaysFromSalaryWithoutTripsButKeepsSalaryForTripsOnHolidays() {
        CostParameterEngine parameters = mock(CostParameterEngine.class);
        when(parameters.calculateCosts(any(), any(), anyList())).thenReturn(List.of());
        DriverCostService service = new DriverCostService(new WorkingDaysService(), parameters);
        Driver driver = new Driver();
        driver.setCostType(DriverCostType.FIXED);
        driver.setAnnualSalary(new BigDecimal("25200"));

        LocalDate start = LocalDate.parse("2026-04-03");
        LocalDate end = LocalDate.parse("2026-04-08");
        assertEquals(new BigDecimal("200.00"), service.calculateSalaryForPeriod(driver, start, end));
        assertEquals(new BigDecimal("100.00"),
            service.calculateSalaryForPeriodExcludingDates(driver, start, end, Set.of(LocalDate.parse("2026-04-07"))));

        CostCalculationContext holidayTrip = new CostCalculationContext(LocalDate.parse("2026-04-06"),
            100, 100, 8, 1, false, null, null, null, null, null, 8);
        assertEquals(new BigDecimal("100.00"), service.calculateCosts(driver, holidayTrip).totalCost());
    }
}

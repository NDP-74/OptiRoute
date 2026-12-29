package com.optiroute.backend.service.cost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkingDaysServiceTest {
    private final WorkingDaysService service = new WorkingDaysService();

    @ParameterizedTest
    @ValueSource(strings = {
        "2026-01-01", "2026-04-06", "2026-05-01", "2026-05-08", "2026-05-14",
        "2026-05-25", "2026-07-14", "2024-08-15", "2024-11-01", "2026-11-11", "2026-12-25"
    })
    void excludesNationalHolidays(String date) {
        assertFalse(service.isWorkingDay(LocalDate.parse(date)));
    }

    @Test
    void countsWeekdaysExcludingHolidaysForEachYearAndMonth() {
        assertEquals(252, service.getWorkingDaysInYear(2026));
        assertEquals(251, service.getWorkingDaysInYear(2025));
        assertEquals(17, service.getWorkingDaysInMonth(YearMonth.of(2026, 5)));
        assertEquals(252, service.getWorkingDaysInYear(2026));
        assertTrue(service.isWorkingDay(LocalDate.parse("2026-05-04")));
        assertFalse(service.isWorkingDay(LocalDate.parse("2026-05-02")));
    }

    @Test
    void handlesOverlappingHolidaysAndInclusiveRangesAcrossYears() {
        assertEquals(1, service.getWorkingDaysBetween(LocalDate.parse("2008-05-01"), LocalDate.parse("2008-05-02")));
        assertEquals(7, service.getWorkingDaysBetween(LocalDate.parse("2026-12-24"), LocalDate.parse("2027-01-05")));
        assertEquals(0, service.getWorkingDaysBetween(LocalDate.parse("2026-05-01"), LocalDate.parse("2026-05-01")));
        assertEquals(0, service.getWorkingDaysBetween(LocalDate.parse("2026-05-02"), LocalDate.parse("2026-05-01")));
        assertEquals(0, service.getWorkingDaysBetween(null, LocalDate.parse("2026-05-01")));
    }
}

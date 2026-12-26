package com.optiroute.backend.service.absence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.optiroute.backend.type.absence.DayPart;
import org.junit.jupiter.api.Test;

class WorkingDaysTest {
    private BigDecimal count(String start, DayPart startPart, String end, DayPart endPart) {
        return WorkingDays.count(LocalDate.parse(start), startPart, LocalDate.parse(end), endPart);
    }

    @Test
    void countsHalfDaysAndExcludesWeekends() {
        assertEquals(0, new BigDecimal("1").compareTo(count("2027-01-08", DayPart.AFTERNOON, "2027-01-11", DayPart.MORNING)));
        assertEquals(0, new BigDecimal("0.5").compareTo(count("2027-01-11", DayPart.MORNING, "2027-01-11", DayPart.MORNING)));
        assertEquals(0, BigDecimal.ZERO.compareTo(count("2027-01-09", DayPart.MORNING, "2027-01-10", DayPart.AFTERNOON)));
    }

    @Test
    void excludesFixedAndMovableHolidaysIncludingOverlappingHolidays() {
        assertEquals(0, new BigDecimal("2").compareTo(count("2026-12-24", DayPart.MORNING, "2026-12-28", DayPart.AFTERNOON)));
        assertEquals(0, BigDecimal.ZERO.compareTo(count("2027-03-29", DayPart.MORNING, "2027-03-29", DayPart.AFTERNOON)));
        assertEquals(0, BigDecimal.ZERO.compareTo(count("2026-05-14", DayPart.MORNING, "2026-05-14", DayPart.AFTERNOON)));
        assertEquals(0, new BigDecimal("1").compareTo(count("2008-05-01", DayPart.MORNING, "2008-05-02", DayPart.AFTERNOON)));
    }

    @Test
    void doesNotSubtractHalfDaysOnNonWorkingBoundariesAndHandlesYearEnd() {
        assertEquals(0, new BigDecimal("1").compareTo(count("2027-01-09", DayPart.AFTERNOON, "2027-01-11", DayPart.AFTERNOON)));
        assertEquals(0, new BigDecimal("1").compareTo(count("2026-12-31", DayPart.MORNING, "2027-01-03", DayPart.MORNING)));
    }
}

package com.optiroute.backend.service.cost;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.stereotype.Service;

@Service
public class WorkingDaysService {
    // Each entry contains cumulative working-day counts indexed by day of year.
    private final ConcurrentMap<Integer, int[]> workingDaysByYear = new ConcurrentHashMap<>();

    public boolean isWorkingDay(LocalDate date) {
        int[] days = workingDaysByYear.computeIfAbsent(date.getYear(), this::calculateWorkingDays);
        return days[date.getDayOfYear()] != days[date.getDayOfYear() - 1];
    }

    public int getWorkingDaysInYear(int year) {
        int[] days = workingDaysByYear.computeIfAbsent(year, this::calculateWorkingDays);
        return days[days.length - 1];
    }

    public int getWorkingDaysInMonth(YearMonth month) {
        return getWorkingDaysBetween(month.atDay(1), month.atEndOfMonth());
    }

    public int getWorkingDaysBetween(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            return 0;
        }

        int count = 0;
        for (int year = startDate.getYear(); ; year++) {
            int[] days = workingDaysByYear.computeIfAbsent(year, this::calculateWorkingDays);
            int start = year == startDate.getYear() ? startDate.getDayOfYear() : 1;
            int end = year == endDate.getYear() ? endDate.getDayOfYear() : days.length - 1;
            count += days[end] - days[start - 1];
            if (year == endDate.getYear()) {
                return count;
            }
        }
    }

    private int[] calculateWorkingDays(int year) {
        LocalDate easter = easterSunday(year);
        Set<LocalDate> holidays = new HashSet<>();
        holidays.add(LocalDate.of(year, 1, 1));
        holidays.add(easter.plusDays(1));
        holidays.add(LocalDate.of(year, 5, 1));
        holidays.add(LocalDate.of(year, 5, 8));
        holidays.add(easter.plusDays(39));
        holidays.add(easter.plusDays(50));
        holidays.add(LocalDate.of(year, 7, 14));
        holidays.add(LocalDate.of(year, 8, 15));
        holidays.add(LocalDate.of(year, 11, 1));
        holidays.add(LocalDate.of(year, 11, 11));
        holidays.add(LocalDate.of(year, 12, 25));

        int length = Year.isLeap(year) ? 366 : 365;
        int[] days = new int[length + 1];
        for (int day = 1; day <= length; day++) {
            LocalDate date = LocalDate.ofYearDay(year, day);
            DayOfWeek weekday = date.getDayOfWeek();
            days[day] = days[day - 1]
                + (weekday != DayOfWeek.SATURDAY && weekday != DayOfWeek.SUNDAY && !holidays.contains(date) ? 1 : 0);
        }
        return days;
    }

    private LocalDate easterSunday(int year) {
        // Gregorian computus (Meeus/Jones/Butcher).
        int a = Math.floorMod(year, 19);
        int b = Math.floorDiv(year, 100);
        int c = Math.floorMod(year, 100);
        int d = Math.floorDiv(b, 4);
        int e = Math.floorMod(b, 4);
        int f = Math.floorDiv(b + 8, 25);
        int g = Math.floorDiv(b - f + 1, 3);
        int h = Math.floorMod(19 * a + b - d - g + 15, 30);
        int i = c / 4;
        int k = c % 4;
        int l = Math.floorMod(32 + 2 * e + 2 * i - h - k, 7);
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }
}

package com.optiroute.backend.service.absence;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.optiroute.backend.type.absence.DayPart;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class WorkingDays {
    private WorkingDays() {}

    static BigDecimal count(LocalDate start, DayPart startPart, LocalDate end, DayPart endPart) {
        if (start.getYear() < 1583 || end.getYear() > 9999 || start.isAfter(end)
                || (start.equals(end) && startPart == DayPart.AFTERNOON && endPart == DayPart.MORNING)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "La période ne peut pas être décomptée.");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        long workdays = (days / 7) * 5;
        for (int i = 0; i < days % 7; i++) {
            if (isWeekday(start.plusDays(i))) workdays++;
        }
        for (int year = start.getYear(); year <= end.getYear(); year++) {
            for (LocalDate holiday : holidays(year).stream().distinct().toList()) {
                if (!holiday.isBefore(start) && !holiday.isAfter(end) && isWeekday(holiday)) workdays--;
            }
        }
        long halves = workdays * 2;
        if (startPart == DayPart.AFTERNOON && isWorkingDay(start)) halves--;
        if (endPart == DayPart.MORNING && isWorkingDay(end)) halves--;
        return BigDecimal.valueOf(halves).divide(BigDecimal.valueOf(2));
    }

    private static boolean isWeekday(LocalDate date) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    private static boolean isWorkingDay(LocalDate date) {
        return isWeekday(date) && !holidays(date.getYear()).contains(date);
    }

    private static List<LocalDate> holidays(int year) {
        LocalDate easter = easterSunday(year);
        return List.of(LocalDate.of(year, 1, 1), easter.plusDays(1), LocalDate.of(year, 5, 1),
            LocalDate.of(year, 5, 8), easter.plusDays(39), easter.plusDays(50), LocalDate.of(year, 7, 14),
            LocalDate.of(year, 8, 15), LocalDate.of(year, 11, 1), LocalDate.of(year, 11, 11),
            LocalDate.of(year, 12, 25));
    }

    private static LocalDate easterSunday(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }
}

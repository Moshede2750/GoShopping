package com.goshopping;

import java.time.*;
import java.time.temporal.TemporalAdjusters;

enum Periods {
    DAY, WEEK, MONTH;
    record Window(String key, long start, long next) {}

    Window at(Clock clock, ZoneId zone) {
        LocalDate d = clock.instant().atZone(zone).toLocalDate();
        LocalDate start = switch (this) {
            case DAY -> d;
            case WEEK -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> d.withDayOfMonth(1);
        };
        LocalDate next = switch (this) {
            case DAY -> start.plusDays(1);
            case WEEK -> start.plusWeeks(1);
            case MONTH -> start.plusMonths(1);
        };
        return new Window(name() + "/" + start, start.atStartOfDay(zone).toInstant().toEpochMilli(),
            next.atStartOfDay(zone).toInstant().toEpochMilli());
    }
}

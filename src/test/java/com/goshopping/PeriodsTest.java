package com.goshopping;

import java.time.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.goshopping.Periods.*;

class PeriodsTest {
    Periods.Window window(Periods period, String time, String zone) {
        return period.at(Clock.fixed(Instant.parse(time),ZoneOffset.UTC),ZoneId.of(zone));
    }
    @Test void shortAndLongDays() {
        var spring = window(DAY,"2024-03-10T13:00:00Z","America/New_York");
        var fall = window(DAY,"2024-11-03T13:00:00Z","America/New_York");
        assertEquals(23*3600000L,spring.next()-spring.start());
        assertEquals(25*3600000L,fall.next()-fall.start());
        assertEquals("DAY/2024-11-03",fall.key());
    }
    @Test void leapAndYearCrossing() {
        var month = window(MONTH,"2024-02-29T23:59:59Z","UTC");
        assertEquals(29*86400000L,month.next()-month.start());
        var week = window(WEEK,"2025-01-01T12:00:00Z","UTC");
        assertEquals("WEEK/2024-12-30",week.key());
        assertEquals(Instant.parse("2025-01-06T00:00:00Z").toEpochMilli(),week.next());
    }
    @Test void fixedOffsetAndCalendarBoundary() {
        var month = window(MONTH,"2024-12-31T18:15:00Z","+05:45");
        assertEquals("MONTH/2025-01-01",month.key());
        assertEquals(Instant.parse("2025-01-31T18:15:00Z").toEpochMilli(),month.next());
    }
}

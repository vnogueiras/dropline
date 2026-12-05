package dev.dropline.catalog.calendar;

import java.time.DayOfWeek;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

public record CalendarMonth(YearMonth month, ZoneId zone, DayOfWeek firstDayOfWeek, List<CalendarWeek> weeks) {

    public CalendarMonth {
        weeks = List.copyOf(weeks);
    }
}

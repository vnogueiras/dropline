package dev.dropline.catalog.calendar;

import java.util.List;

public record CalendarWeek(int isoWeek, List<CalendarDay> days) {

    public CalendarWeek {
        if (days.size() != 7) {
            throw new IllegalArgumentException("a week has 7 days, got " + days.size());
        }
        days = List.copyOf(days);
    }
}

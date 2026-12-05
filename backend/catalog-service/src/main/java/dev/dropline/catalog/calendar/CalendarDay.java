package dev.dropline.catalog.calendar;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;
import java.util.List;

public record CalendarDay(
        LocalDate date,
        boolean inMonth,
        @JsonProperty("isToday") boolean today,
        List<CalendarEvent> events) {

    public CalendarDay {
        events = List.copyOf(events);
    }
}

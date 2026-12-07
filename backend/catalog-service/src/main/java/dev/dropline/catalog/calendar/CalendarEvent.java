package dev.dropline.catalog.calendar;

import com.fasterxml.jackson.annotation.JsonFormat;
import dev.dropline.catalog.domain.entity.EventStatus;
import java.time.LocalTime;
import java.time.Period;
import java.util.UUID;

public record CalendarEvent(
        UUID id,
        String title,
        @JsonFormat(pattern = "HH:mm") LocalTime localTime,
        long durationMinutes,
        String city,
        EventStatus saleState,
        Period startsIn) {}

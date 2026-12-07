package dev.dropline.catalog.api.controller;

import dev.dropline.catalog.api.exception.InvalidRequestException;
import dev.dropline.catalog.calendar.CalendarMonth;
import dev.dropline.catalog.service.CalendarService;
import io.micrometer.core.annotation.Timed;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/calendar")
@RequiredArgsConstructor
public class CalendarController {

    private final CalendarService calendarService;

    @Timed(value = "catalog.calendar.month", histogram = true)
    @GetMapping
    public CalendarMonth month(
            @RequestParam(required = false) String month,
            @RequestParam(defaultValue = "UTC") String zone,
            @RequestParam(required = false) String city) {
        ZoneId zoneId = parseZone(zone);
        // no month (or ?month=) → the current month as seen in the requested zone
        YearMonth yearMonth =
                month == null || month.isBlank() ? calendarService.currentMonth(zoneId) : parseMonth(month);
        return calendarService.month(yearMonth, zoneId, city);
    }

    private static ZoneId parseZone(String zone) {
        String id = zone.strip();
        if (!ZoneId.getAvailableZoneIds().contains(id)) {
            // also rejects fixed offsets like +02:00: they have no DST rules, so events would land on the wrong day
            throw new InvalidRequestException(
                    "zone must be a time-zone region like Europe/Amsterdam, got '" + zone + "'");
        }
        return ZoneId.of(id);
    }

    private static YearMonth parseMonth(String month) {
        try {
            return YearMonth.parse(month.strip());
        } catch (DateTimeParseException e) {
            throw new InvalidRequestException("month must look like 2026-12, got '" + month + "'");
        }
    }
}

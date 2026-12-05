package dev.dropline.catalog.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.stereotype.Service;

@Service
class CalendarService {
    private final Clock clock;

    CalendarService(Clock clock) {
        this.clock = clock;
    }

    LocalDate today(ZoneId zone) {
        return LocalDate.now(clock.withZone(zone));
    }
}

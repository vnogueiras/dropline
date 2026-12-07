package dev.dropline.catalog.service;

import dev.dropline.catalog.calendar.CalendarDay;
import dev.dropline.catalog.calendar.CalendarEvent;
import dev.dropline.catalog.calendar.CalendarMonth;
import dev.dropline.catalog.calendar.CalendarWeek;
import dev.dropline.catalog.calendar.EventRef;
import dev.dropline.catalog.calendar.EventTimelineIndex;
import dev.dropline.catalog.config.CacheNames;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Builds the month calendar: whole ISO weeks (Monday to Sunday) around the month, every event on its local date in the
 * requested zone. Reads only the in-memory {@link EventTimelineIndex}, never the database.
 */
@Service
public class CalendarService {

    private final Clock clock;
    private final EventTimelineIndex index;

    public CalendarService(Clock clock, EventTimelineIndex index) {
        this.clock = clock;
        this.index = index;
    }

    /**
     * Cached in Redis for 5 minutes (P1-21). The key includes "today" in the requested zone, because the response marks
     * today and counts {@code startsIn} from it: after midnight a new key is used, so yesterday's grid is never served
     * as today's. Index changes evict the whole cache ({@link EventTimelineIndex}).
     *
     * @param city optional; blank means all cities, otherwise matched case-insensitively
     */
    @Cacheable(cacheNames = CacheNames.CALENDAR_MONTH, key = "#root.target.cacheKey(#month, #zone, #city)")
    public CalendarMonth month(YearMonth month, ZoneId zone, String city) {
        // once per request, in the user's zone: at 23:30 UTC it is already tomorrow in Amsterdam
        LocalDate today = LocalDate.now(clock.withZone(zone));

        // the grid: Monday on or before the 1st, Sunday on or after the last day (4, 5 or 6 weeks)
        LocalDate gridStart = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate gridEnd = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));

        // the instants the grid covers in that zone; atStartOfDay(zone) also handles zones where midnight is skipped
        Instant from = gridStart.atStartOfDay(zone).toInstant();
        Instant to = gridEnd.plusDays(1).atStartOfDay(zone).toInstant(); // exclusive

        String cityFilter = normalizeCity(city);
        List<EventRef> events = index.between(from, to).stream()
                .filter(event -> cityFilter.isEmpty() || event.city().equalsIgnoreCase(cityFilter))
                .toList();

        // each event on its LOCAL date in the requested zone (01:30 UTC can be yesterday in New York)
        Map<LocalDate, List<CalendarEvent>> byDay = events.stream()
                .collect(Collectors.groupingBy(
                        event -> event.startsAt().atZone(zone).toLocalDate(),
                        TreeMap::new,
                        Collectors.mapping(event -> toCalendarEvent(event, zone, today), Collectors.toList())));

        // every day of the grid: datesUntil (Java 9) excludes its end, so go one day past the last Sunday
        List<CalendarDay> days = gridStart
                .datesUntil(gridEnd.plusDays(1))
                .map(date -> new CalendarDay(
                        date,
                        YearMonth.from(date).equals(month), // false for the grey days of the months around it
                        date.equals(today),
                        byDay.getOrDefault(date, List.of()))) // most days have no events
                .toList();

        // cut into rows of 7; the grid always starts on a Monday, so each row is one ISO week
        List<CalendarWeek> weeks = IntStream.range(0, days.size() / 7)
                .mapToObj(i -> days.subList(i * 7, i * 7 + 7))
                .map(week -> new CalendarWeek(week.getFirst().date().get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), week))
                .toList();

        return new CalendarMonth(month, zone, DayOfWeek.MONDAY, weeks);
    }

    /**
     * Cache key for {@link #month}: {@code 2026-12|Europe/Amsterdam|barcelona|2026-12-05}. Public only so the
     * {@code @Cacheable} SpEL can call it ({@code #root.target} is this bean).
     */
    public String cacheKey(YearMonth month, ZoneId zone, String city) {
        return String.join(
                "|",
                month.toString(),
                zone.getId(),
                normalizeCity(city),
                LocalDate.now(clock.withZone(zone)).toString());
    }

    // "  Barcelona " and "barcelona" are the same filter, so they must give the same cache key
    private static String normalizeCity(String city) {
        return city == null ? "" : city.strip().toLowerCase(Locale.ROOT);
    }

    private static CalendarEvent toCalendarEvent(EventRef event, ZoneId zone, LocalDate today) {
        ZonedDateTime start = event.startsAt().atZone(zone); // the start as seen in the user's zone
        long durationMinutes =
                Duration.between(event.startsAt(), event.endsAt()).toMinutes();
        // calendar days from today to the event's date; null once the event's day has passed ("starts in -3 days"
        // means nothing to a visitor, and a null is easy for the frontend to skip)
        Period startsIn = start.toLocalDate().isBefore(today) ? null : Period.between(today, start.toLocalDate());

        return new CalendarEvent(
                event.id(),
                event.title(),
                start.toLocalTime(),
                durationMinutes,
                event.city(),
                event.status(),
                startsIn);
    }

    public YearMonth currentMonth(ZoneId zoneId) {
        return YearMonth.now(clock.withZone(zoneId));
    }
}

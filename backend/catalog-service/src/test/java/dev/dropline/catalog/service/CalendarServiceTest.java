package dev.dropline.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import dev.dropline.catalog.calendar.CalendarDay;
import dev.dropline.catalog.calendar.CalendarEvent;
import dev.dropline.catalog.calendar.CalendarMonth;
import dev.dropline.catalog.calendar.CalendarWeek;
import dev.dropline.catalog.calendar.EventRef;
import dev.dropline.catalog.calendar.EventTimelineIndex;
import dev.dropline.catalog.domain.entity.EventStatus;
import dev.dropline.catalog.persistence.repository.EventRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Plain unit test with a FIXED clock: "now" is 2026-12-04T23:30Z, which is already 5 December in Amsterdam but still
 * 4 December in New York. A real EventTimelineIndex (the repository is only a mock for its constructor), filled
 * through onEventChanged.
 */
class CalendarServiceTest {

    private static final ZoneId AMSTERDAM = ZoneId.of("Europe/Amsterdam");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final Instant NOW = Instant.parse("2026-12-04T23:30:00Z");

    private final EventTimelineIndex index = new EventTimelineIndex(mock(EventRepository.class));
    private final CalendarService service = new CalendarService(Clock.fixed(NOW, ZoneOffset.UTC), index);

    private EventRef addEvent(String title, String city, Instant startsAt) {
        EventRef event = new EventRef(
                UUID.randomUUID(), title, startsAt, startsAt.plus(Duration.ofMinutes(150)), city, EventStatus.ON_SALE);
        index.onEventChanged(null, event);
        return event;
    }

    private static List<CalendarDay> allDays(CalendarMonth month) {
        return month.weeks().stream().flatMap(week -> week.days().stream()).toList();
    }

    private static CalendarDay day(CalendarMonth month, LocalDate date) {
        return allDays(month).stream()
                .filter(d -> d.date().equals(date))
                .findFirst()
                .orElseThrow(() -> new AssertionError(date + " is not in the grid"));
    }

    @Nested
    class Grid {

        @Test
        void december2026StartsOnTheMondayBeforeAndEndsOnTheSundayAfter() {
            // 1 December 2026 is a Tuesday, 31 December a Thursday
            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(december.month()).isEqualTo(YearMonth.of(2026, 12));
            assertThat(december.zone()).isEqualTo(AMSTERDAM);
            assertThat(december.firstDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
            assertThat(december.weeks()).hasSize(5);
            assertThat(allDays(december).getFirst().date()).isEqualTo(LocalDate.of(2026, 11, 30));
            assertThat(allDays(december).getLast().date()).isEqualTo(LocalDate.of(2027, 1, 3));
        }

        @Test
        void everyRowIsAMondayToSundayIsoWeek() {
            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(december.weeks()).extracting(CalendarWeek::isoWeek).containsExactly(49, 50, 51, 52, 53);
            assertThat(december.weeks()).allSatisfy(week -> {
                assertThat(week.days().getFirst().date().getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
                assertThat(week.days().getLast().date().getDayOfWeek()).isEqualTo(DayOfWeek.SUNDAY);
            });
        }

        @Test
        void daysOutsideTheMonthAreMarked() {
            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(day(december, LocalDate.of(2026, 11, 30)).inMonth()).isFalse();
            assertThat(day(december, LocalDate.of(2026, 12, 1)).inMonth()).isTrue();
            assertThat(day(december, LocalDate.of(2026, 12, 31)).inMonth()).isTrue();
            assertThat(day(december, LocalDate.of(2027, 1, 1)).inMonth()).isFalse();
            assertThat(allDays(december)).filteredOn(CalendarDay::inMonth).hasSize(31);
        }

        // the card's cases, and the shortest grid; dates checked against java.time while writing this test
        @ParameterizedTest(name = "{0}: {1} weeks, {2} .. {3}, {4} days in the month")
        @CsvSource({
            "2026-11, 6, 2026-10-26, 2026-12-06, 30", // starts on a Sunday: a whole extra row before it
            "2027-08, 6, 2027-07-26, 2027-09-05, 31", // starts on a Sunday and has 31 days: 6 rows
            "2028-02, 5, 2028-01-31, 2028-03-05, 29", // leap year: 29 February is in the grid
            "2027-02, 4, 2027-02-01, 2027-02-28, 28", // 28 days starting on a Monday: exactly 4 rows
        })
        void gridSizeDependsOnTheFirstWeekdayAndTheLength(
                YearMonth month, int weeks, LocalDate first, LocalDate last, int daysInMonth) {
            CalendarMonth calendar = service.month(month, AMSTERDAM, null);

            assertThat(calendar.weeks()).hasSize(weeks);
            assertThat(allDays(calendar).getFirst().date()).isEqualTo(first);
            assertThat(allDays(calendar).getLast().date()).isEqualTo(last);
            assertThat(allDays(calendar)).filteredOn(CalendarDay::inMonth).hasSize(daysInMonth);
        }
    }

    @Nested
    class Today {

        @Test
        void todayIsMarkedInTheRequestedZone() {
            // 23:30 UTC on the 4th = 00:30 on the 5th in Amsterdam, 18:30 on the 4th in New York
            CalendarMonth amsterdam = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);
            CalendarMonth newYork = service.month(YearMonth.of(2026, 12), NEW_YORK, null);

            assertThat(allDays(amsterdam))
                    .filteredOn(CalendarDay::today)
                    .extracting(CalendarDay::date)
                    .containsExactly(LocalDate.of(2026, 12, 5));
            assertThat(allDays(newYork))
                    .filteredOn(CalendarDay::today)
                    .extracting(CalendarDay::date)
                    .containsExactly(LocalDate.of(2026, 12, 4));
        }

        @Test
        void noDayIsTodayInAnotherMonth() {
            CalendarMonth february = service.month(YearMonth.of(2027, 2), AMSTERDAM, null);

            assertThat(allDays(february)).noneMatch(CalendarDay::today);
        }
    }

    @Nested
    class Events {

        @Test
        void anEventIsShownOnItsLocalDateWithLocalTimeAndDuration() {
            // 18:00 UTC = 19:00 in Amsterdam (CET, UTC+1 in December)
            EventRef concert = addEvent("Concert", "Barcelona", Instant.parse("2026-12-10T18:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(day(december, LocalDate.of(2026, 12, 10)).events())
                    .singleElement()
                    .satisfies(event -> {
                        assertThat(event.id()).isEqualTo(concert.id());
                        assertThat(event.title()).isEqualTo("Concert");
                        assertThat(event.localTime()).isEqualTo(LocalTime.of(19, 0));
                        assertThat(event.durationMinutes()).isEqualTo(150);
                        assertThat(event.city()).isEqualTo("Barcelona");
                        assertThat(event.saleState()).isEqualTo(EventStatus.ON_SALE);
                    });
        }

        @Test
        void daysWithoutEventsHaveAnEmptyListNotNull() {
            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(allDays(december))
                    .allSatisfy(day -> assertThat(day.events()).isEmpty());
        }

        @Test
        void eventsOnTheGreyDaysAroundTheMonthAreIncluded() {
            addEvent("Late November", "Barcelona", Instant.parse("2026-11-30T19:00:00Z"));
            addEvent("Early January", "Barcelona", Instant.parse("2027-01-03T19:00:00Z"));
            addEvent("Outside the grid", "Barcelona", Instant.parse("2027-01-04T19:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(allDays(december))
                    .flatExtracting(CalendarDay::events)
                    .extracting(CalendarEvent::title)
                    .containsExactly("Late November", "Early January");
        }

        @Test
        void severalEventsOnOneDayStayInStartOrder() {
            addEvent("Evening", "Barcelona", Instant.parse("2026-12-10T19:00:00Z"));
            addEvent("Afternoon", "Barcelona", Instant.parse("2026-12-10T14:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(day(december, LocalDate.of(2026, 12, 10)).events())
                    .extracting(CalendarEvent::title)
                    .containsExactly("Afternoon", "Evening");
        }
    }

    /** The card's DST case: the same instant falls on different dates depending on the zone. */
    @Nested
    class DaylightSavingTime {

        // 25 October 2026: Europe switches back from summer time at 01:00 UTC; New York only on 1 November
        private static final Instant DST_NIGHT = Instant.parse("2026-10-25T01:30:00Z");

        @Test
        void amsterdamShowsItOnThe25thAt0230WinterTime() {
            addEvent("Night show", "Amsterdam", DST_NIGHT);

            CalendarMonth october = service.month(YearMonth.of(2026, 10), AMSTERDAM, null);

            assertThat(day(october, LocalDate.of(2026, 10, 25)).events())
                    .singleElement()
                    .extracting(CalendarEvent::localTime)
                    .isEqualTo(LocalTime.of(2, 30)); // already CET (UTC+1): 01:30 UTC = 02:30
            assertThat(day(october, LocalDate.of(2026, 10, 24)).events()).isEmpty();
        }

        @Test
        void newYorkShowsTheSameInstantOnThe24thAt2130() {
            addEvent("Night show", "Amsterdam", DST_NIGHT);

            CalendarMonth october = service.month(YearMonth.of(2026, 10), NEW_YORK, null);

            assertThat(day(october, LocalDate.of(2026, 10, 24)).events())
                    .singleElement()
                    .extracting(CalendarEvent::localTime)
                    .isEqualTo(LocalTime.of(21, 30)); // still EDT (UTC-4)
            assertThat(day(october, LocalDate.of(2026, 10, 25)).events()).isEmpty();
        }
    }

    @Nested
    class StartsIn {

        @Test
        void countsCalendarDaysFromTodayInTheRequestedZone() {
            // today is 5 December in Amsterdam; the event is on the 8th
            addEvent("Soon", "Barcelona", Instant.parse("2026-12-08T19:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(day(december, LocalDate.of(2026, 12, 8))
                            .events()
                            .getFirst()
                            .startsIn())
                    .isEqualTo(Period.ofDays(3));
        }

        @Test
        void isZeroForAnEventLaterToday() {
            addEvent("Tonight", "Barcelona", Instant.parse("2026-12-05T19:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(day(december, LocalDate.of(2026, 12, 5))
                            .events()
                            .getFirst()
                            .startsIn())
                    .isEqualTo(Period.ZERO);
        }

        @Test
        void isNullOncePast() {
            addEvent("Last week", "Barcelona", Instant.parse("2026-12-01T19:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, null);

            assertThat(day(december, LocalDate.of(2026, 12, 1))
                            .events()
                            .getFirst()
                            .startsIn())
                    .isNull();
        }
    }

    @Nested
    class CityFilter {

        @ParameterizedTest(name = "city = \"{0}\"")
        @CsvSource({"Barcelona", "barcelona", "'  BARCELONA  '"})
        void matchesIgnoringCaseAndSpaces(String city) {
            addEvent("Here", "Barcelona", Instant.parse("2026-12-10T19:00:00Z"));
            addEvent("Elsewhere", "Budapest", Instant.parse("2026-12-10T19:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, city);

            assertThat(allDays(december))
                    .flatExtracting(CalendarDay::events)
                    .extracting(CalendarEvent::title)
                    .containsExactly("Here");
        }

        @ParameterizedTest(name = "city = [{0}]")
        @CsvSource(
                value = {"NULL", "''", "'   '"},
                nullValues = "NULL")
        void blankOrMissingCityShowsEverything(String city) {
            addEvent("Here", "Barcelona", Instant.parse("2026-12-10T19:00:00Z"));
            addEvent("Elsewhere", "Budapest", Instant.parse("2026-12-11T19:00:00Z"));

            CalendarMonth december = service.month(YearMonth.of(2026, 12), AMSTERDAM, city);

            assertThat(allDays(december)).flatExtracting(CalendarDay::events).hasSize(2);
        }
    }
}

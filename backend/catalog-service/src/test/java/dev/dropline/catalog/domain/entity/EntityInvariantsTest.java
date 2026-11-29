package dev.dropline.catalog.domain.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The entities protect their own invariants in the constructor: invalid data never becomes an entity, so it
 * can't reach the database. Plain unit tests, no Spring.
 */
class EntityInvariantsTest {

    private static final Instant STARTS = Instant.parse("2027-06-15T19:00:00Z");
    private static final Instant ENDS = Instant.parse("2027-06-15T23:00:00Z");
    private static final Instant SALE = Instant.parse("2027-05-01T10:00:00Z");

    private static Venue venue() {
        return new Venue("Ziggo Dome", "Amsterdam", "Europe/Amsterdam", JsonNodeFactory.instance.objectNode());
    }

    private static Event event() {
        return new Event(venue(), "Concert", "Live music", "image.jpg", STARTS, ENDS, SALE);
    }

    private static Venue venueNamed(String name, String city, String timezone) {
        return new Venue(name, city, timezone, JsonNodeFactory.instance.objectNode());
    }

    /** description, the constructor call that must fail, the expected message */
    static Stream<Arguments> invalidEntities() {
        Event event = event();
        Event otherEvent = event();
        PriceTier otherEventsTier = new PriceTier(otherEvent, "VIP", 10000, "EUR");

        return Stream.of(
                // Venue
                invalid("venue without name", () -> venueNamed(" ", "Amsterdam", "UTC"), "Venue name cannot be blank"),
                invalid(
                        "venue name too long",
                        () -> venueNamed("x".repeat(121), "Amsterdam", "UTC"),
                        "Venue name cannot exceed 120 characters"),
                invalid("venue without city", () -> venueNamed("Ziggo", null, "UTC"), "City name cannot be blank"),
                invalid(
                        "venue city too long",
                        () -> venueNamed("Ziggo", "x".repeat(81), "UTC"),
                        "City cannot exceed 80 characters"),
                invalid(
                        "venue without timezone",
                        () -> venueNamed("Ziggo", "Amsterdam", ""),
                        "Timezone cannot be blank"),
                invalid(
                        "venue timezone too long",
                        () -> venueNamed("Ziggo", "Amsterdam", "x".repeat(41)),
                        "Timezone cannot exceed 40 characters"),
                invalid(
                        "venue with unknown timezone",
                        () -> venueNamed("Ziggo", "Amsterdam", "Mars/Olympus"),
                        "Invalid timezone: Mars/Olympus"),
                invalid(
                        "venue without layout",
                        () -> new Venue("Ziggo", "Amsterdam", "UTC", null),
                        "Layout cannot be null"),
                // Event
                invalid(
                        "event without venue",
                        () -> new Event(null, "Concert", null, null, STARTS, ENDS, SALE),
                        "Venue cannot be null"),
                invalid(
                        "event title too long",
                        () -> new Event(venue(), "x".repeat(201), null, null, STARTS, ENDS, SALE),
                        "Title cannot exceed 200 characters"),
                invalid(
                        "event ending before it starts",
                        () -> new Event(venue(), "Concert", null, null, ENDS, STARTS, SALE),
                        "Event end must be after event start"),
                invalid(
                        "sale starting after the event",
                        () -> new Event(venue(), "Concert", null, null, STARTS, ENDS, ENDS),
                        "Sale cannot start after the event starts"),
                invalid("status set to null", () -> event.changeStatus(null), "Status cannot be null"),
                // PriceTier
                invalid("tier without event", () -> new PriceTier(null, "VIP", 100, "EUR"), "Event cannot be null"),
                invalid("tier with blank name", () -> new PriceTier(event, " ", 100, "EUR"), "Name cannot be blank"),
                invalid(
                        "tier name too long",
                        () -> new PriceTier(event, "x".repeat(41), 100, "EUR"),
                        "Name cannot exceed 40 characters"),
                invalid(
                        "tier with negative price",
                        () -> new PriceTier(event, "VIP", -1, "EUR"),
                        "Price cannot be negative"),
                invalid(
                        "tier with unknown currency",
                        () -> new PriceTier(event, "VIP", 100, "ZZZ"),
                        "Invalid currency: ZZZ"),
                // Seat
                invalid("seat without event", () -> new Seat(null, "Floor", "A", 1, null), "Event cannot be null"),
                invalid(
                        "seat without section",
                        () -> new Seat(event, " ", "A", 1, null),
                        "Section path cannot be blank"),
                invalid(
                        "seat section too long",
                        () -> new Seat(event, "x".repeat(201), "A", 1, null),
                        "Section path cannot exceed 200 characters"),
                invalid("seat without row", () -> new Seat(event, "Floor", null, 1, null), "Row label cannot be blank"),
                invalid(
                        "seat row too long",
                        () -> new Seat(event, "Floor", "ABCDE", 1, null),
                        "Row label cannot exceed 4 characters"),
                invalid(
                        "seat number zero",
                        () -> new Seat(event, "Floor", "A", 0, null),
                        "Seat number must be positive"),
                invalid(
                        "seat with another event's tier",
                        () -> new Seat(event, "Floor", "A", 1, otherEventsTier),
                        "Price tier must belong to the same event"));
    }

    private static Arguments invalid(String description, ThrowingCallable call, String message) {
        return Arguments.of(description, call, message);
    }

    @ParameterizedTest(name = "rejects {0}")
    @MethodSource("invalidEntities")
    void shouldRejectInvalidData(String description, ThrowingCallable call, String message) {
        assertThatIllegalArgumentException().isThrownBy(call).withMessage(message);
    }

    @Test
    void shouldCreateValidEntities() {
        Event event = event();
        PriceTier tier = new PriceTier(event, "VIP", 10000, "eur");
        Seat seat = new Seat(event, "Floor", "A", 1, tier);

        assertThat(event.getId()).isNotNull();
        assertThat(event.getStatus()).isEqualTo(EventStatus.DRAFT);
        assertThat(event.getVenue().getCity()).isEqualTo("Amsterdam");
        assertThat(tier.getCurrency()).as("normalised to upper case").isEqualTo("EUR");
        assertThat(seat.getTier()).isSameAs(tier);
    }

    @Test
    void shouldDefaultTheCurrencyToEuro() {
        assertThat(new PriceTier(event(), "Regular", 5000, null).getCurrency()).isEqualTo("EUR");
    }

    @Test
    void shouldChangeStatus() {
        Event event = event();

        event.changeStatus(EventStatus.ON_SALE);

        assertThat(event.getStatus()).isEqualTo(EventStatus.ON_SALE);
    }
}

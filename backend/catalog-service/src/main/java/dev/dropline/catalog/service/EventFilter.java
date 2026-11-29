package dev.dropline.catalog.service;

import dev.dropline.catalog.domain.entity.EventStatus;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * All parameters of the event list query, normalised so that equivalent requests are equal and produce
 * the same {@link #cacheKey()}.
 *
 * <p>{@code from == null} means "upcoming". The current time is applied in the query, not here: putting
 * {@code Instant.now()} in the filter would make every cache key unique and the list cache would never hit.
 *
 * @param city exact city name, or {@code null} for any city (blank → {@code null}, stripped)
 * @param from inclusive start, or {@code null} for "from now"
 * @param to exclusive end, or {@code null} for no end
 * @param statuses defaults to {@link #DEFAULT_STATUSES} when {@code null} or empty
 * @param sort already validated by the controller; defaults to {@link #DEFAULT_SORT}
 */
public record EventFilter(
        String city, Instant from, Instant to, Set<EventStatus> statuses, int page, int size, Sort sort) {

    public static final Set<EventStatus> DEFAULT_STATUSES = Set.of(EventStatus.ON_SALE, EventStatus.PUBLISHED);
    public static final Sort DEFAULT_SORT = Sort.by("startsAt");

    /** Compact constructor (Java 16): runs before the fields are assigned, so it can replace the arguments. */
    public EventFilter {
        city = city == null || city.isBlank() ? null : city.strip();
        // Set.copyOf (Java 10): immutable copy, so the caller can't change the filter (or its key) afterwards
        statuses = statuses == null || statuses.isEmpty() ? DEFAULT_STATUSES : Set.copyOf(statuses);
        sort = sort == null || sort.isUnsorted() ? DEFAULT_SORT : sort;

        if (page < 0) {
            throw new IllegalArgumentException("page must not be negative: " + page);
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be positive: " + size);
        }
    }

    public Pageable pageable() {
        return PageRequest.of(page, size, sort);
    }

    /**
     * Deterministic Redis key, e.g. {@code Barcelona|null|null|[PUBLISHED, ON_SALE]|0|12|startsAt,ASC}.
     * Statuses are sorted because a {@link Set} has no order: {ON_SALE, PUBLISHED} and {PUBLISHED, ON_SALE}
     * must give the same key.
     */
    public String cacheKey() {
        return Stream.<Object>of(city, from, to, statuses.stream().sorted().toList(), page, size, sortKey())
                .map(String::valueOf)
                .collect(Collectors.joining("|"));
    }

    private String sortKey() {
        return sort.stream()
                .map(order -> order.getProperty() + "," + order.getDirection())
                .collect(Collectors.joining(";"));
    }
}

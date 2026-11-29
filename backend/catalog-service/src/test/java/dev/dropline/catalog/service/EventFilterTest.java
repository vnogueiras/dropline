package dev.dropline.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import dev.dropline.catalog.domain.entity.EventStatus;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class EventFilterTest {

    private static final Instant FROM = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2027-01-01T00:00:00Z");

    private static EventFilter filter(String city, Set<EventStatus> statuses) {
        return new EventFilter(city, FROM, TO, statuses, 0, 12, Sort.by("startsAt"));
    }

    @Test
    void shouldGiveSameKeyForStatusesInDifferentOrder() {
        var onSaleFirst = new LinkedHashSet<>(List.of(EventStatus.ON_SALE, EventStatus.PUBLISHED));
        var publishedFirst = new LinkedHashSet<>(List.of(EventStatus.PUBLISHED, EventStatus.ON_SALE));

        assertThat(filter("Barcelona", onSaleFirst).cacheKey())
                .isEqualTo(filter("Barcelona", publishedFirst).cacheKey());
    }

    @Test
    void shouldBuildReadableKey() {
        assertThat(filter("Barcelona", Set.of(EventStatus.ON_SALE)).cacheKey())
                .isEqualTo("Barcelona|2026-12-01T00:00:00Z|2027-01-01T00:00:00Z|[ON_SALE]|0|12|startsAt,ASC");
    }

    @Test
    void shouldGiveDifferentKeysForDifferentFilters() {
        assertThat(filter("Barcelona", null).cacheKey())
                .isNotEqualTo(filter("Amsterdam", null).cacheKey());
        assertThat(new EventFilter(null, null, null, null, 0, 12, null).cacheKey())
                .isNotEqualTo(new EventFilter(null, null, null, null, 1, 12, null).cacheKey());
    }

    @Test
    void shouldNormaliseCity() {
        assertThat(filter("  Barcelona ", null).city()).isEqualTo("Barcelona");
        assertThat(filter("   ", null).city()).isNull();
        assertThat(filter(" Barcelona", null).cacheKey())
                .isEqualTo(filter("Barcelona", null).cacheKey());
    }

    @Test
    void shouldDefaultStatusesWhenNullOrEmpty() {
        assertThat(filter(null, null).statuses()).isEqualTo(EventFilter.DEFAULT_STATUSES);
        assertThat(filter(null, Set.of()).statuses()).isEqualTo(EventFilter.DEFAULT_STATUSES);
    }

    @Test
    void shouldCopyStatusesSoTheCallerCannotChangeTheFilter() {
        Set<EventStatus> statuses = EnumSet.of(EventStatus.ON_SALE);
        EventFilter filter = filter(null, statuses);
        String keyBefore = filter.cacheKey();

        statuses.add(EventStatus.SOLD_OUT);

        assertThat(filter.statuses()).containsExactly(EventStatus.ON_SALE);
        assertThat(filter.cacheKey()).isEqualTo(keyBefore);
    }

    @Test
    void shouldDefaultSortToStartsAtAscending() {
        EventFilter filter = new EventFilter(null, null, null, null, 0, 12, Sort.unsorted());

        assertThat(filter.sort()).isEqualTo(EventFilter.DEFAULT_SORT);
        assertThat(filter.sort().getOrderFor("startsAt").isAscending()).isTrue();
    }

    @Test
    void shouldKeepTheKeyStableOverTime() {
        // `from = null` means "from now": the filter itself must not contain the current time,
        // otherwise two requests a second apart would never share a cache entry
        EventFilter first = new EventFilter(null, null, null, null, 0, 12, null);
        EventFilter later = new EventFilter(null, null, null, null, 0, 12, null);

        assertThat(first.from()).isNull();
        assertThat(first.cacheKey()).isEqualTo(later.cacheKey());
    }

    @Test
    void shouldBuildPageable() {
        Pageable pageable =
                new EventFilter(null, null, null, null, 2, 5, Sort.by(Sort.Direction.DESC, "title")).pageable();

        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(5);
        assertThat(pageable.getSort().getOrderFor("title").isDescending()).isTrue();
    }

    @Test
    void shouldRejectInvalidPaging() {
        assertThatIllegalArgumentException().isThrownBy(() -> new EventFilter(null, null, null, null, -1, 12, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new EventFilter(null, null, null, null, 0, 0, null));
    }
}

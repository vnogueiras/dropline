package dev.dropline.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.dropline.catalog.api.controller.EventController;
import dev.dropline.catalog.api.dto.EventDetailDto;
import dev.dropline.catalog.api.dto.EventPageDto;
import dev.dropline.catalog.persistence.repository.EventRepository;
import dev.dropline.catalog.support.AbstractIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * P1-08 acceptance criteria against real Postgres and Redis: the second call is served from Redis (no SQL),
 * and the values in Redis are readable JSON. Uses the demo data from DemoDataSeeder (local profile).
 *
 * <p>SQL is counted with Hibernate statistics instead of spying on the repository.
 */
class EventCachingIT extends AbstractIntegrationTest {

    @Autowired
    private EventService eventService;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private EventController eventController;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private EventController eventController;

    private Statistics statistics;

    private UUID eventId;

    @BeforeEach
    void setUp() {
        // Start every test with an empty cache by deleting the keys directly, with a plain blocking DEL.
        // Not cache.clear()/invalidate(): Spring Data Redis may run those deferred, and a late clear would then
        // delete the entries the test is about to create, so the "second call" randomly became a miss.
        Set<String> keys = redisTemplate.keys("catalog::*");
        if (!keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
        assertThat(redisTemplate.keys("catalog::*"))
                .as("cache is empty before the test")
                .isEmpty();
        eventId = eventRepository
                .findAll(PageRequest.of(0, 1))
                .getContent()
                .getFirst()
                .getId();
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    /** Number of SQL statements the call sent to the database. */
    private long sqlStatementsDuring(Supplier<?> call) {
        statistics.clear();
        call.get();
        return statistics.getPrepareStatementCount();
    }

    @Test
    void shouldServeTheSecondDetailRequestFromRedis() {
        assertThat(sqlStatementsDuring(() -> eventService.findDetailedEvent(eventId)))
                .as("first call hits the database")
                .isPositive();

        assertThat(sqlStatementsDuring(() -> eventService.findDetailedEvent(eventId)))
                .as("second call is a cache hit")
                .isZero();
    }

    @Test
    void shouldReturnTheSameDetailFromTheCache() {
        // proves the JSON round trip: a record read back from Redis equals the one from the database
        EventDetailDto fromDatabase = eventService.findDetailedEvent(eventId).orElseThrow();
        EventDetailDto fromCache = eventService.findDetailedEvent(eventId).orElseThrow();

        assertThat(fromCache).isEqualTo(fromDatabase);
    }

    @Test
    void shouldStoreReadableJsonUnderThePrefixedKey() {
        EventDetailDto detail = eventService.findDetailedEvent(eventId).orElseThrow();

        String json = redisTemplate.opsForValue().get("catalog::events:detail::" + eventId);

        assertThat(json).contains("\"title\":\"" + detail.title() + "\"").doesNotContain("@class");
        assertThat(redisTemplate.getExpire("catalog::events:detail::" + eventId))
                .as("TTL in seconds")
                .isBetween(1L, 300L);
    }

    @Test
    void shouldNotCacheUnknownEvents() {
        UUID unknown = UUID.randomUUID();

        assertThat(eventService.findDetailedEvent(unknown)).isEmpty();
        assertThat(redisTemplate.hasKey("catalog::events:detail::" + unknown)).isFalse();
    }

    @Test
    void shouldServeTheSecondListRequestFromRedis() {
        EventFilter filter = new EventFilter(null, null, null, null, 0, 12, null);

        EventPageDto fromDatabase = eventService.findEvents(filter);
        long statements = sqlStatementsDuring(() -> eventService.findEvents(filter));
        EventPageDto fromCache = eventService.findEvents(filter);

        assertThat(statements).isZero();
        assertThat(fromCache).isEqualTo(fromDatabase);
        assertThat(redisTemplate.hasKey("catalog::events:list::" + filter.cacheKey()))
                .isTrue();
    }

    @Test
    void shouldCacheCities() {
        List<String> fromDatabase = eventService.findCities();

        assertThat(sqlStatementsDuring(eventService::findCities)).isZero();
        assertThat(eventService.findCities()).isEqualTo(fromDatabase);
    }

    @Test
    void shouldEvictDetailAndAllListPages() {
        eventService.findDetailedEvent(eventId);
        eventService.findEvents(new EventFilter(null, null, null, null, 0, 12, null));
        eventService.findEvents(new EventFilter(null, null, null, null, 1, 12, null));

        eventService.evictEvent(eventId);

        assertThat(redisTemplate.keys("catalog::events:*")).isEmpty();
    }

    // ---------- metrics (P1-09) ----------

    /** Current value of cache_gets_total for one cache and result ("hit" or "miss"). */
    private double cacheGets(String cache, String result) {
        return meterRegistry
                .get("cache.gets")
                .tag("cache", cache)
                .tag("result", result)
                .functionCounter()
                .count();
    }

    @Test
    void shouldCountCacheHitsAndMisses() {
        // counters are cumulative for the whole test run, so compare before/after
        double hitsBefore = cacheGets("events:detail", "hit");
        double missesBefore = cacheGets("events:detail", "miss");

        eventService.findDetailedEvent(eventId); // miss: loaded from the database
        eventService.findDetailedEvent(eventId); // hit
        eventService.findDetailedEvent(eventId); // hit

        assertThat(cacheGets("events:detail", "miss") - missesBefore).isEqualTo(1);
        assertThat(cacheGets("events:detail", "hit") - hitsBefore).isEqualTo(2);
    }

    @Test
    void shouldTimeTheDetailEndpoint() {
        // @Timed creates one timer per tag combination: successful calls are tagged exception="none", a 404
        // (NotFoundException, e.g. from EventApiIT in the same context) gets its own timer. Count only
        // successful calls, and compare before/after because other tests share the registry.
        long before = successfulDetailCalls();

        // called through the Spring proxy, so TimedAspect records it (hits and misses alike)
        eventController.getEvent(eventId);
        eventController.getEvent(eventId);

        assertThat(successfulDetailCalls() - before).isEqualTo(2);
    }

    private long successfulDetailCalls() {
        var timer = meterRegistry
                .find("catalog.events.detail")
                .tag("exception", "none")
                .timer();
        return timer == null ? 0 : timer.count();
    }
}

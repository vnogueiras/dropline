package dev.dropline.catalog.config;

import dev.dropline.catalog.api.dto.EventDetailDto;
import dev.dropline.catalog.api.dto.EventPageDto;
import dev.dropline.catalog.calendar.CalendarMonth;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.TypeFactory;

/**
 * Redis cache-aside for the catalog (P1-08).
 *
 * <ul>
 *   <li>Keys: {@code catalog::<cache>::<key>}, e.g. {@code catalog::events:detail::3f2c9e1a-...}
 *   <li>Values: plain JSON (one typed serializer per cache, so no {@code @class} noise and records
 *       deserialize to the right type), readable with {@code redis-cli GET}
 *   <li>Optional: if Redis is down, {@link #errorHandler()} logs a warning and the method runs against the DB
 * </ul>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    static final String KEY_PREFIX = "catalog::";

    /** TTL and the type stored in each cache. */
    private record CacheSpec(Duration ttl, JavaType type) {}

    @Bean
    RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory, JsonMapper jsonMapper) {
        TypeFactory types = jsonMapper.getTypeFactory();

        // Map.of (Java 9) + Duration (java.time)
        Map<String, CacheSpec> caches = Map.of(
                CacheNames.EVENTS_DETAIL,
                new CacheSpec(Duration.ofMinutes(5), types.constructType(EventDetailDto.class)),
                CacheNames.EVENTS_LIST,
                new CacheSpec(Duration.ofSeconds(60), types.constructType(EventPageDto.class)),
                CacheNames.CITIES,
                new CacheSpec(Duration.ofHours(1), types.constructCollectionType(List.class, String.class)),
                CacheNames.CALENDAR_MONTH,
                new CacheSpec(Duration.ofMinutes(5), types.constructType(CalendarMonth.class)));

        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith(KEY_PREFIX)
                // Optional.empty / null results are not cached (see `unless` on @Cacheable)
                .disableCachingNullValues();

        Map<String, RedisCacheConfiguration> perCache = caches.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> defaults.entryTtl(entry.getValue().ttl())
                                .serializeValuesWith(SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(
                                        jsonMapper, entry.getValue().type())))));

        RedisCacheWriter writer = RedisCacheWriter.create(
                connectionFactory,
                writerConfig -> writerConfig
                        // With Lettuce (a reactive-capable driver), Spring Data Redis writes cache entries
                        // asynchronously
                        // by default: put() returns before the value is in Redis, so a request right after a miss can
                        // miss again. Immediate writes make a put visible before the method returns. The only cost is
                        // blocking, which a Spring MVC request thread does anyway.
                        .immediateWrites()
                        // SCAN instead of KEYS for @CacheEvict(allEntries = true): KEYS blocks Redis while it walks
                        // every key
                        .batchStrategy(BatchStrategies.scan(100)));

        return RedisCacheManager.builder(writer)
                .cacheDefaults(defaults)
                .withInitialCacheConfigurations(perCache)
                // a cache name without a spec above is a bug (it would get JDK serialization and no TTL)
                .disableCreateOnMissingCache()
                // hit/miss counters for Micrometer (cache_gets_total{result="hit|miss"}, P1-09). The property
                // spring.cache.redis.enable-statistics only applies to Boot's own cache manager, not this one.
                .enableStatistics()
                .build();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new RedisDownErrorHandler();
    }

    /**
     * Makes the cache optional: a failing Redis call is logged and treated as a miss, so the annotated
     * method simply runs against the database. (Spring's own {@code LoggingCacheErrorHandler} does the same;
     * this one keeps the log to one line per failure.)
     */
    static class RedisDownErrorHandler implements CacheErrorHandler {

        @Override
        public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
            log.warn(
                    "Cache get failed on {} for key {}, falling back to the database: {}",
                    cache.getName(),
                    key,
                    exception.getMessage());
        }

        @Override
        public void handleCachePutError(RuntimeException exception, Cache cache, Object key, @Nullable Object value) {
            log.warn("Cache put failed on {} for key {}: {}", cache.getName(), key, exception.getMessage());
        }

        @Override
        public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
            log.warn("Cache evict failed on {} for key {}: {}", cache.getName(), key, exception.getMessage());
        }

        @Override
        public void handleCacheClearError(RuntimeException exception, Cache cache) {
            log.warn("Cache clear failed on {}: {}", cache.getName(), exception.getMessage());
        }
    }
}

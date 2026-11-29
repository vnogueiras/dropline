package dev.dropline.catalog.config;

import io.micrometer.core.aop.TimedAspect;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Custom metrics (P1-09). Cache hit/miss metrics come from the cache manager, see {@link CacheConfig}. */
@Configuration(proxyBeanMethods = false)
public class MetricsConfig {

    /**
     * Makes {@code @Timed} work: Micrometer only provides the annotation, this aspect records the timer.
     * Without it, {@code @Timed} on a Spring bean method is silently ignored.
     */
    @Bean
    TimedAspect timedAspect(MeterRegistry registry) {
        return new TimedAspect(registry);
    }
}

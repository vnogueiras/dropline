package dev.dropline.catalog.config;

/** Cache names, shared by {@link CacheConfig} (TTLs, serializers) and the {@code @Cacheable} annotations. */
public final class CacheNames {

    public static final String EVENTS_DETAIL = "events:detail";
    public static final String EVENTS_LIST = "events:list";
    public static final String CITIES = "cities";
    public static final String CALENDAR_MONTH = "calendar:month";

    private CacheNames() {}
}

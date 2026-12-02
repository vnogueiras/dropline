# 0005. Cache event reads in Redis (cache-aside with Spring Cache) and degrade to the database

- **Status:** Accepted
- **Date:** 2026-12-02
- **Phase / card:** P1-19 (implemented in P1-08, measured in P1-09)

## Context
Before a drop, thousands of people refresh the same event page and the same first page of the event list. The data
behind them changes rarely (an admin edit, a status change), but each request costs PostgreSQL a few queries with joins
and aggregates. The database must stay free for the writes that matter (holds, orders).

Options considered:

- **A. No cache, scale reads with Postgres read replicas:** no staleness at all, but more infrastructure, and the same
  expensive query runs thousands of times.
- **B. In-process cache (Caffeine):** fastest, but every instance has its own copy; with several pods, an eviction on
  one pod leaves the others stale.
- **C. HTTP caching only (ETag / Cache-Control):** helps repeat visits from one browser, but every new visitor still
  reaches the database.
- **D. Shared Redis cache, cache-aside, through Spring's cache abstraction:** read from Redis, on a miss load from the
  database and store the result with a TTL.

## Decision
We will use **cache-aside in Redis via Spring Cache** (`@Cacheable` / `@CacheEvict`) for event detail, event list
pages and cities, configured in one `RedisCacheManager`
([`CacheConfig`](../../backend/catalog-service/src/main/java/dev/dropline/catalog/config/CacheConfig.java)):

- **Readable JSON values**, one typed Jackson serializer per cache: `redis-cli` shows plain JSON, and a class rename
  doesn't break old entries the way JDK serialization would.
- **Per-cache TTLs** (detail 5 min, list 60 s, cities 1 h) and a `catalog::` key prefix. List keys come from
  `EventFilter.cacheKey()`, which is deterministic regardless of the order of the filter values.
- **Graceful degradation:** a `CacheErrorHandler` logs Redis failures and lets the method run against the database,
  with 500 ms Redis timeouts so a dead Redis costs milliseconds, not a minute.
- **Explicit eviction** (`evictEvent`, immediate writes and `beforeInvocation = true`), so tests and admin updates
  never race an asynchronous cache write.
- ETags (`ShallowEtagHeaderFilter`) stay on top, saving bandwidth for repeat visits.

## Consequences
- ✅ Hot pages are served from memory; the Grafana dashboard (P1-09) shows the hit ratio rising above 90% under
  repeated reads.
- ✅ Redis is an optimisation, not a dependency: with Redis stopped the API still returns 200, only slower
  (a P1-08 acceptance check).
- ✅ Caching is declared on the service methods; no Redis code in controllers or repositories.
- ⚠️ Data can be stale for up to one TTL unless something evicts it. Every write path must evict, which is easy to
  forget. Example: the event status job (tech-debt card) has to evict after its bulk update.
- ⚠️ Spring Cache hides the Redis calls: multi-key operations, pipelines or Lua (needed for seat holds in Phase 2) are
  out of its reach. Those use `RedisTemplate` / Lua scripts directly; this ADR covers read caching only.
- 🔁 Revisit if staleness becomes a product problem (then: evict on Kafka `catalog-events`), or if a single Redis
  becomes a bottleneck (Memorystore cluster or a near-cache in front of Redis).

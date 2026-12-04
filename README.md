<div align="center">

<img src="docs/assets/dropline-thumbnail.png" alt="Dropline: flash-sale ticketing, thousands of buyers, zero oversells" width="100%"/>

# Dropline

**A ticket flash-sale platform where thousands of people grab a few seats at the same second, and nobody is ever double-sold.**

![Status](https://img.shields.io/badge/status-work%20in%20progress-ffb347?style=flat-square)
[![Backend CI](https://img.shields.io/github/actions/workflow/status/vnogueiras/dropline/backend-ci.yml?branch=main&style=flat-square&label=backend%20CI&logo=githubactions&logoColor=white)](https://github.com/vnogueiras/dropline/actions/workflows/backend-ci.yml)
[![Frontend CI](https://img.shields.io/github/actions/workflow/status/vnogueiras/dropline/frontend-ci.yml?branch=main&style=flat-square&label=frontend%20CI&logo=githubactions&logoColor=white)](https://github.com/vnogueiras/dropline/actions/workflows/frontend-ci.yml)
[![Last commit](https://img.shields.io/github/last-commit/vnogueiras/dropline?style=flat-square)](https://github.com/vnogueiras/dropline/commits/main)

![Java](https://img.shields.io/badge/Java-25-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![Angular](https://img.shields.io/badge/Angular-Signals-DD0031?style=flat-square&logo=angular&logoColor=white)
![Kafka](https://img.shields.io/badge/Kafka-KRaft-231F20?style=flat-square&logo=apachekafka&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![Kubernetes](https://img.shields.io/badge/Kubernetes-GKE-326CE5?style=flat-square&logo=kubernetes&logoColor=white)
![Angular Material](https://img.shields.io/badge/Angular%20Material-M3-3F51B5?style=flat-square&logo=angular&logoColor=white)
![Tailwind CSS](https://img.shields.io/badge/Tailwind%20CSS-4-06B6D4?style=flat-square&logo=tailwindcss&logoColor=white)

[Phase 1](#phase-1-browse-events) · [Architecture](docs/architecture.md) · [Decisions](docs/adr/) · [Roadmap](#roadmap) · [Run it locally](#run-it-locally)

</div>

---

> 🚧 **Work in progress.** Dropline is being built in public, phase by phase. The checklist in the [roadmap](#roadmap) shows exactly what works today.

## The problem

At 10:00 a concert goes on sale. 200 seats, 5,000 people, all clicking **Hold** in the same second.

A naive system oversells, locks up its database, or shows people seats that are already gone. Dropline is a small product built around that one hard moment:

- 🔒 **No double booking**: seats are held atomically in Redis (all or none) and guarded again by a PostgreSQL unique index.
- 🔁 **A checkout that survives failure**: hold → order → payment → confirm or release, coordinated as a saga over Kafka with a transactional outbox.
- ⚡ **Live for everyone**: when a seat is taken, every open browser sees it turn grey within a second (Kafka → Server-Sent Events → Angular signals).
- 📈 **Built for the spike**: Redis caching and per-user rate limiting at the edge, and autoscaling on Kubernetes.

The goal: a load test with **2,000 virtual users, 200 seats → exactly 200 sold, 0 oversold.**

## Architecture

```mermaid
flowchart LR
    web["Angular SPA"] -->|HTTPS + SSE| gw["api-gateway"]
    gw --> idn["identity"] & cat["catalog"] & res["reservation"] & ord["order"] & live["live"]
    res <--> redis[("Redis")]
    cat <--> redis
    idn & cat & res & ord & pay["payment"] --> pg[("PostgreSQL<br/>DB per service")]
    res -->|seat-events| kafka[("Kafka")]
    ord <-->|orders and payments| kafka
    pay <--> kafka
    kafka -->|live updates| live
```

| Service | Responsibility |
|---|---|
| **api-gateway** | Single entry point: routing, JWT check, rate limiting |
| **identity-service** | Users, roles, hashed passwords, issues JWTs (Spring Authorization Server) |
| **catalog-service** | Events, venues, price tiers, events calendar |
| **reservation-service** | Atomic seat holds with a 5-minute expiry |
| **order-service** | Orders and the checkout saga (transactional outbox) |
| **payment-service** | Mock payment provider that is sometimes slow and sometimes fails, on purpose |
| **live-service** | Pushes seat and order updates to browsers |

👉 Full design, checkout sequence diagram, Kafka topics and Redis patterns: **[docs/architecture.md](docs/architecture.md)**. Why things are the way they are: **[docs/adr/](docs/adr/)**.

## Tech stack

| Layer | Tech |
|---|---|
| **Backend** | Java 25 · Spring Boot 4 · Spring Data JPA · Spring Kafka · Spring Security + Authorization Server · Maven multi-module |
| **Frontend** | Angular (standalone, zoneless) · Signals + `httpResource` · Angular Material · Tailwind CSS |
| **Data** | PostgreSQL 17 (database per service, Flyway) · Redis (holds, cache, rate limiting, pub/sub) |
| **Messaging** | Apache Kafka in KRaft mode · transactional outbox · dead-letter topics |
| **Infra** | Docker Compose · Kubernetes (GKE) · Helm · Strimzi · Terraform |
| **GCP** | GKE · Cloud Storage · Cloud Run functions · Secret Manager · Cloud Scheduler · Cloud Logging/Trace |
| **Quality** | JUnit 5 · Testcontainers · jqwik · ArchUnit · Vitest · Playwright · k6 · GitHub Actions |

### Things worth a closer look

- ☕ **Modern Java on purpose:** records, sealed types, pattern matching for `switch`, record patterns, sequenced collections, virtual threads, text blocks. The [Java 9 → 25 features map](#java-9--25-features-map) links every feature to the line that uses it.
- 🌳 **A hand-written persistent AVL tree** (recursive insert/delete/range queries, property-tested against `TreeMap`) powers the in-memory event timeline behind the calendar.
- 🗓️ **Time zones done right:** `java.time` end to end, DST-tested month calendars, `.ics` export.
- 🧯 **One error format everywhere:** every 4xx/5xx is an RFC 9457 `application/problem+json` response. Domain errors are a sealed exception hierarchy mapped with an exhaustive pattern-matching `switch` (no `default`: adding an exception type doesn't compile until it's mapped). The OpenAPI spec is exported to [`docs/openapi/catalog.json`](docs/openapi/catalog.json) on every build.

### Errors and debugging

An error response looks like this:

```json
{
  "type": "https://dropline.dev/problems/validation-failed",
  "title": "Validation Failed",
  "status": 400,
  "detail": "The request has 1 invalid value(s)",
  "instance": "/api/events",
  "errors": [{ "field": "size", "message": "must be less than or equal to 50" }]
}
```

Unexpected errors return a generic 500 with no internal details; the full stack trace is only in the server log.

**Helpful NullPointerExceptions (Java 14+, on by default).** The JVM names exactly which part of an expression was
`null`, so a log line like this needs no debugger to explain:

```
java.lang.NullPointerException: Cannot invoke "dev.dropline.catalog.domain.entity.Venue.getCity()"
    because the return value of "dev.dropline.catalog.domain.entity.Event.getVenue()" is null
```

Before Java 14 the same line only said `java.lang.NullPointerException`, and with a chain like
`event.getVenue().getCity()` you had to guess which call returned `null`. Local variable names appear in the message
only when the code is compiled with `-g` (Maven compiles with debug info by default).

## Roadmap

| Phase | What | Status |
|---|---|---|
| 0 | Repo, toolchain, Docker Compose infra, Kafka topics as code, architecture and ADRs | ✅ done |
| 1 | Catalog + browsing: events API, Redis cache, calendar, AVL timeline, Angular list/detail/calendar | 🟡 in progress |
| 2 | Seat holds: Redis Lua scripts, concurrency tests, seat map UI | ⚪ |
| 3 | Kafka + live updates over SSE | ⚪ |
| 4 | Orders, payments and the saga (outbox, idempotency, DLT) | ⚪ |
| 5 | Security: identity-service, Spring Authorization Server, JWT everywhere, gateway | ⚪ |
| 6 | Kubernetes locally: Helm, Strimzi, autoscaling, Grafana | ⚪ |
| 7 | GCP: Terraform, GKE, Cloud Storage, Cloud Run functions, CI/CD | ⚪ |
| 8 | Polish: load-test results, demo video, hardening | ⚪ |

## Phase 1: browse events

**What works today:** browse upcoming events by city and date range (paged, filters kept in the URL), open an event
to see its price tiers, a live sale countdown and its status, all served by one Spring Boot service with a Redis cache
in front of PostgreSQL. One command (`make app`) runs the whole thing.

<!-- Demo GIF goes here once recorded (P1-19): filter events → open detail → calendar → Grafana hit ratio.
     <img src="docs/assets/phase1-demo.gif" alt="Filtering events, opening one, and the cache hit ratio in Grafana" width="100%"/> -->

```mermaid
flowchart LR
    browser["Browser"] --> fe["frontend<br/>nginx + Angular SPA"]
    fe -->|"/api/**"| cat["catalog-service<br/>Spring Boot 4 · Java 25"]
    cat -.->|module dependency| alg["algorithms<br/>persistent AVL tree"]
    cat <-->|"cache-aside, JSON values"| redis[("Redis")]
    cat -->|"JPA · Flyway"| pg[("PostgreSQL<br/>catalog database")]
    prom["Prometheus"] -->|"scrapes /actuator/prometheus"| cat
    graf["Grafana"] --> prom
```

| Area | What's in it |
|---|---|
| **API** | `GET /api/events` (filters, paging, whitelisted sorting), `/api/events/{id}`, `/api/events/{id}/layout`, `/api/cities` · ETags · [OpenAPI spec](docs/openapi/catalog.json) + Swagger UI |
| **Errors** | Every 4xx/5xx is RFC 9457 `application/problem+json`, from a sealed exception hierarchy ([below](#errors-and-debugging)) |
| **Data** | Flyway schema; the venue layout is a recursive JSONB tree walked with sealed types and pattern matching; demo data seeder |
| **Cache** | Redis cache-aside with per-cache TTLs, falls back to the database when Redis is down ([ADR-0005](docs/adr/0005-redis-cache-aside-with-graceful-degradation.md)) |
| **Observability** | Micrometer → Prometheus → a provisioned Grafana dashboard: cache hit ratio, request rate, p95 latency |
| **Frontend** | Zoneless Angular, signals + `httpResource` store ([ADR-0006](docs/adr/0006-signals-and-httpresource-instead-of-ngrx.md)), Material + Tailwind ([ADR-0007](docs/adr/0007-angular-material-components-tailwind-layout.md)), types generated from the OpenAPI spec |
| **Tests** | JUnit 5 + Testcontainers (real Postgres and Redis), JaCoCo gate ≥ 80% per package, Vitest + Material test harnesses |
| **Run** | Jib image (190 MB) + nginx image, Compose with health checks, `make app` |

**Next in Phase 1:** the hand-written persistent AVL tree (P1-20) and the month calendar with `.ics` export built on it
(P1-21).

## Run it locally

### Just run it: Docker only, no Java or Node needed

```bash
git clone https://github.com/vnogueiras/dropline.git
cd dropline
make app
```

Then open **http://localhost:4200**. The first run takes a few minutes: it builds both images (the backend inside a
JDK 25 container, the frontend in a multi-stage Docker build), starts Postgres, Redis and Kafka, migrates the database
and seeds demo events. Later runs take seconds.

| Command | What it does |
|---|---|
| `make` | List all commands |
| `make app` | Everything: infra + catalog-service + frontend |
| `make infra` | Infra only, to run the services from your IDE |
| `make stop-app` | Stop the two app containers, keep the infra (back to the IDE) |
| `make image-backend` | Rebuild the catalog-service image after backend changes (`make app` rebuilds the frontend itself) |
| `make ps` / `make logs s=catalog-service` | Status and health / follow logs |
| `make reset-db` | Fresh Postgres + Redis: the next start migrates and seeds again |
| `make down` | Stop and remove the containers (data is kept) |

| What | Where |
|---|---|
| **Dropline** | http://localhost:4200 |
| API + Swagger UI | http://localhost:8081/swagger-ui.html |
| Grafana | http://localhost:3000 (catalog dashboard on the home page, no login needed) |
| Prometheus | http://localhost:9090 (scrapes catalog-service in Docker or on your machine) |
| Kafka UI | http://localhost:8090 |
| PostgreSQL / Redis | `localhost:5432` (one database per service) / `localhost:6379` |

**Images**
- `dropline/catalog-service`: built with Jib on `eclipse-temurin:25-jre`, **190 MB** (compressed size; Docker Desktop's
  `docker images` shows ~670 MB "disk usage", which counts the layers twice). Runs as a non-root user.
- `dropline/frontend`: nginx serving the Angular build. It proxies `/api` to catalog-service and falls back to
  `index.html` for client-side routes.

### Develop: services from your IDE

> `./scripts/doctor.sh` checks the toolchain (JDK 25, Node 24, Docker) and tells you how to install anything missing.

```bash
make infra                                  # Postgres, Redis, Kafka, Prometheus, Grafana
(cd frontend && npm ci && npm start)        # http://localhost:4200, /api proxied to :8081
```
Start the backend by running `CatalogServiceApplication` in IntelliJ.

The app runs with the `local` profile (localhost connections, demo data) by default. The containers use
`docker,demo` instead: same image everywhere, the environment picks the profile.

> Not using `make`? Always pass `--env-file .env` to Compose: the compose file lives in `infra/`, but `.env` is in the
> repo root, so without the flag every `${...}` variable is empty. `docker compose -f infra/docker-compose.yml --env-file .env --profile app up -d`
> works once the backend image exists (`make image-backend`).

## Java 9 → 25 features map

Modern Java is used where it makes the code clearer, not as decoration. Every row links to the line that uses it.

| Feature | Java | Where | Why |
|---|---|---|---|
| `List.of`, `Map.of` | 9 | [`DemoDataSeeder`](backend/catalog-service/src/main/java/dev/dropline/catalog/config/DemoDataSeeder.java#L61) | Immutable seed data (venues, tiers, layouts) without builder noise |
| JPMS `module-info` | 9 | [`module-info.java`](backend/algorithms/src/main/java/module-info.java) | The algorithms module exports only its `avl` package |
| `Map.entry` | 9 | [`AvlTree`](backend/algorithms/src/main/java/dev/dropline/algorithms/avl/AvlTree.java) | Immutable key-value pairs returned by `floor`, `ceiling`, `range` and `stream` |
| `Set.copyOf`, `List.copyOf` | 10 | [`EventFilter`](backend/catalog-service/src/main/java/dev/dropline/catalog/service/EventFilter.java#L35) · [`EventPageDto`](backend/catalog-service/src/main/java/dev/dropline/catalog/api/dto/EventPageDto.java#L18) | Defensive immutable copies: nobody can change a filter after its cache key was computed |
| `var` | 10 | [`HttpCachingConfig`](backend/catalog-service/src/main/java/dev/dropline/catalog/config/HttpCachingConfig.java#L13) · [`AbstractIntegrationTest`](backend/catalog-service/src/test/java/dev/dropline/catalog/support/AbstractIntegrationTest.java#L56) | Only where the type is obvious from the right-hand side |
| `java.net.http.HttpClient` | 11 | [`AbstractIntegrationTest`](backend/catalog-service/src/test/java/dev/dropline/catalog/support/AbstractIntegrationTest.java#L37) · [`EtagIT`](backend/catalog-service/src/test/java/dev/dropline/catalog/api/EtagIT.java#L25) | Real HTTP in integration tests, e.g. `ETag` → `If-None-Match` → 304 with no Spring helpers |
| `String.strip()` | 11 | [`EventController`](backend/catalog-service/src/main/java/dev/dropline/catalog/api/controller/EventController.java#L80) | Unicode-aware trimming of the `sort` parameter (`trim()` only knows ASCII spaces) |
| `Collectors.teeing` | 12 | [`EventService`](backend/catalog-service/src/main/java/dev/dropline/catalog/service/EventService.java#L79) | Cheapest and most expensive price tier in one pass over the stream |
| Switch expressions | 14 | [`DemoDataSeeder`](backend/catalog-service/src/main/java/dev/dropline/catalog/config/DemoDataSeeder.java#L127) | City → venue seed as an expression: no fall-through, no forgotten `break` |
| Helpful NullPointerExceptions | 14 | [Errors and debugging](#errors-and-debugging) | The JVM names the exact `null` in a call chain; on by default |
| Text blocks | 15 | [`EventRepository`](backend/catalog-service/src/main/java/dev/dropline/catalog/persistence/repository/EventRepository.java#L18) · [`FlywayMigrationIT`](backend/catalog-service/src/test/java/dev/dropline/catalog/persistence/FlywayMigrationIT.java#L39) | Readable multi-line JPQL/SQL and expected JSON bodies in tests |
| `String.formatted` | 15 | [`EventApiIT`](backend/catalog-service/src/test/java/dev/dropline/catalog/api/EventApiIT.java#L36) | Fill a text-block JSON template with test values |
| Records + compact constructors | 16 | [`EventFilter`](backend/catalog-service/src/main/java/dev/dropline/catalog/service/EventFilter.java#L25) · [`EventSummaryDto`](backend/catalog-service/src/main/java/dev/dropline/catalog/api/dto/EventSummaryDto.java#L14) | All DTOs and value objects; defaults and validation live in the compact constructor |
| Pattern matching for `instanceof` | 16 | [`GlobalExceptionHandler`](backend/catalog-service/src/main/java/dev/dropline/catalog/api/exception/GlobalExceptionHandler.java#L134) | Test and cast in one step (`error instanceof FieldError fieldError`) |
| `Stream.toList()` | 16 | [`EventService`](backend/catalog-service/src/main/java/dev/dropline/catalog/service/EventService.java#L71) | Unmodifiable result, shorter than `collect(Collectors.toList())` |
| Sealed classes and interfaces | 17 | [`DroplineException`](backend/catalog-service/src/main/java/dev/dropline/catalog/api/exception/DroplineException.java#L3) · [`LayoutNode`](backend/catalog-service/src/main/java/dev/dropline/catalog/domain/layout/LayoutNode.java#L8) | Closed hierarchies: the compiler knows every subtype |
| Pattern matching for `switch` | 21 | [`ProblemMapper`](backend/catalog-service/src/main/java/dev/dropline/catalog/api/exception/ProblemMapper.java#L21) · [`LayoutWalker`](backend/catalog-service/src/main/java/dev/dropline/catalog/domain/layout/LayoutWalker.java#L9) | Exhaustive switches over sealed types, no `default`: a new exception or layout node type doesn't compile until it is handled |
| Sequenced collections | 21 | [`EventService`](backend/catalog-service/src/main/java/dev/dropline/catalog/service/EventService.java#L75) | `getFirst()` instead of `get(0)` |

**Coming with the next cards:** `LocalDate.datesUntil`, `Stream.takeWhile`/`dropWhile`, `Optional.or`/`stream` and the
rest of `java.time` (calendar, P1-21); record patterns; virtual threads (`spring.threads.virtual.enabled`), not
switched on yet.

## Algorithms

**A hand-written, generic, persistent AVL tree** ([`AvlTree`](backend/algorithms/src/main/java/dev/dropline/algorithms/avl/AvlTree.java)) in the plain-Java
[`algorithms`](backend/algorithms) module (no dependencies, JPMS module). It will index events by start time for the
calendar (P1-21).

- **Persistent:** `put` and `remove` return a new tree and copy only the O(log n) nodes on the changed path; everything
  else is shared. Readers never lock and never see a half-done change.
- **Recursion everywhere:** insert and delete rebuild and rebalance on the way back up, delete uses the in-order
  successor, `floor`/`ceiling` search recursively, and `range` walks in order while **pruning** subtrees outside the
  range (O(log n + k)). Depth is bounded by ~1.44·log₂(n), so no stack overflow.
- **Rotations** (LL, RR, LR, RL) picked with a switch expression on the balance factor; each rebuilds only two nodes.
- **Tested** against `TreeMap` in 1,000 seeded random runs with every invariant checked after each operation, plus one
  test per rotation case with the tree drawn in a text block; 100% line coverage is enforced.
- **Honest trade-off:** `TreeMap` is faster (about 1.5–2.3× in a first measurement); the tree is a learning choice, and
  [ADR-0008](docs/adr/0008-own-persistent-avl-tree-for-the-event-timeline.md) says so. JMH benchmark:
  `./mvnw -P bench -pl algorithms-bench -am package -DskipTests && java -jar algorithms-bench/target/benchmarks.jar`
  (results table coming here).

Recursion is also used in [`LayoutWalker`](backend/catalog-service/src/main/java/dev/dropline/catalog/domain/layout/LayoutWalker.java#L9),
which walks the venue layout tree (any depth of sections) to count seats and flatten it into seat positions with
paths like `Arena/Balcony/Left`.

## Repository layout

```
dropline/
├── backend/        Maven multi-module: services + shared modules
├── frontend/       Angular app
├── infra/          Docker Compose, Kafka topics, Postgres init (later Helm, Terraform)
├── load-tests/k6/  "The drop" load test
├── docs/           architecture.md, ADRs, assets
└── scripts/        doctor.sh and dev helpers
```

## Contributing / conventions

- Commits follow [Conventional Commits](https://www.conventionalcommits.org/) (`feat(catalog): ...`), enforced by lefthook + commitlint.
- Every non-trivial decision gets a short ADR in [`docs/adr/`](docs/adr/) (template: [`0000-template.md`](docs/adr/0000-template.md)).

---

<div align="center">

Built by **Victor Nogueira da Silva** · Java & Angular developer

</div>

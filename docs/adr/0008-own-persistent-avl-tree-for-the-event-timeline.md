# 0008. Use our own persistent AVL tree for the in-memory event timeline

- **Status:** Accepted
- **Date:** 2026-12-04
- **Phase / card:** P1-20 (used by P1-21)

## Context
The calendar (P1-21) asks "which events start between X and Y?" and "what is the next event after X?" on every
request, so catalog-service keeps an in-memory index of events ordered by start time. The index is read by many request
threads at once and changed rarely (an event is created, moved or cancelled).

Options considered:

- **A. An indexed SQL range query** (`WHERE starts_at >= ? AND starts_at < ?`, index on `starts_at`): the pragmatic
  default. Always fresh, no memory, no code to maintain, and Redis already caches the month result.
- **B. `java.util.TreeMap`** (a mutable red-black tree) behind a `ReadWriteLock`, or rebuilt and swapped on change:
  fast, battle-tested, `subMap`/`ceilingEntry` give exactly the queries needed.
- **C. `ConcurrentSkipListMap`:** lock-free sorted map from the JDK, concurrent reads and writes.
- **D. Our own generic, persistent (immutable) AVL tree** in the plain-Java `algorithms` module, held in an
  `AtomicReference`: a writer builds a new version (copying only the O(log n) path it changes) and swaps the reference;
  readers keep whatever version they started with.

## Decision
We will build and use **option D, our own persistent AVL tree**
([`AvlTree`](../../backend/algorithms/src/main/java/dev/dropline/algorithms/avl/AvlTree.java)).

To be honest about why: **this is a learning and portfolio choice.** A, B or C would be the right call in a production
codebase. Writing the tree shows recursion (insert, delete with in-order successor, rotations, pruned range walks),
generics (`K extends Comparable<? super K>`), immutability and structural sharing, and property-style testing against
`TreeMap`, all things a reviewer can read in one file.

The persistent design is still a good fit for the workload: reads vastly outnumber writes, every reader gets a
consistent snapshot without locks, and the change history of the index is free (old versions stay valid).

## Consequences
- ✅ Lock-free, always-consistent reads: a calendar response is built from one version of the index even while it
  changes.
- ✅ Zero dependencies, no Spring; JPMS `module-info` exports only `dev.dropline.algorithms.avl`.
- ✅ Tested hard: every rotation case, 1,000 seeded random runs compared with `TreeMap` (invariants checked after
  every operation), and a 100% line-coverage gate.
- ⚠️ **Slower than `TreeMap`.** A first, rough measurement (plain timing loop, best of 15 runs, JDK 21 on a cloud VM;
  JMH numbers will replace it in the README) on 100,000 random keys:

  | Workload | AvlTree | TreeMap |
  |---|---|---|
  | 100k inserts | ~70 ms | ~30 ms |
  | 100k lookups | ~45 ms | ~27 ms |
  | 10k range queries (100 keys wide) | ~54 ms | ~36 ms |

  Inserts allocate ~log₂(n) new nodes each (the price of immutability) and lookups wrap results in `Optional`. For a
  few thousand events changed a few times a day, these differences are microseconds per request.
- ⚠️ Our code to maintain and to trust; a JDK collection has decades of use behind it.
- ⚠️ The index lives in one JVM: with several replicas, each keeps its own copy and must be updated from the same event
  stream (Kafka `catalog-events`, Phase 5), or rebuilt from the database on start.
- 🔁 Revisit if the index ever needs to hold far more data than memory comfortably allows (go back to option A), or if
  write volume grows enough that copying paths shows up in profiles (`ConcurrentSkipListMap`).

## Notes
- **Why not jqwik** (named on the card): jqwik 1.10 is built on JUnit Platform 1.x, while Spring Boot 4.2 brings JUnit 6;
  its release notes say a JUnit 6 version will come "if ever realised". The property is tested with a seeded
  `@ParameterizedTest` (1,000 runs) instead.

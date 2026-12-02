# 0006. Manage frontend state with signals and `httpResource` instead of NgRx

- **Status:** Accepted
- **Date:** 2026-12-02
- **Phase / card:** P1-19 (implemented in P1-12, P1-13)

## Context
The Angular app (zoneless, Angular 22) needs state for event browsing: the filter (city, dates, page), synced with the
URL, the current page of results, loading and error states, and the list of cities. Later phases add live seat
updates over SSE and a checkout flow.

Options considered:

- **A. NgRx Store (actions, reducers, effects, selectors):** the established choice for large apps, with devtools and
  strict unidirectional flow, but a lot of ceremony for a handful of state values, and RxJS-first while the framework
  moves to signals.
- **B. NgRx SignalStore:** signal-based and lighter, but still an extra library with its own concepts to learn and
  upgrade.
- **C. Plain Angular:** a `providedIn: 'root'` service with private `signal`s for state, `computed` for derived values,
  `httpResource` for data loading (it refetches when the signals in its request change) and `linkedSignal` where a
  value depends on another but can also be set.

## Decision
We will use **plain Angular signals in small store services**, with **`httpResource`** for every GET. The store owns
the state and exposes read-only signals and named action methods
([`EventStore`](../../frontend/src/app/features/events/pages/events/data/event.store.ts)); components read signals and
call actions. URL ↔ state sync lives in the page component. No NgRx.

## Consequences
- ✅ No extra dependency; the code reads like plain Angular, and every concept is in the official docs.
- ✅ Fits zoneless change detection: a signal change re-renders only the templates that read it.
- ✅ `httpResource` removes the usual subscribe/unsubscribe and loading/error bookkeeping, and cancels the old request
  when the filter changes.
- ⚠️ No Redux devtools or time travel; conventions (private writable signals, public read-only ones, actions as
  methods) are enforced by review, not by the library.
- ⚠️ `httpResource` is for reading. Writes (holds, orders in later phases) use `HttpClient` directly from the store.
- 🔁 Revisit if several features need to share and coordinate a lot of state (for example checkout + live seat map +
  cart): NgRx SignalStore would then add structure without leaving signals.

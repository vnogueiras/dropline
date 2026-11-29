import { httpResource } from '@angular/common/http';
import { computed, Injectable, linkedSignal, signal } from '@angular/core';
import { citiesUrl, eventsUrl, type EventsFilter } from '@core/api/catalog-api';
import type { EventSummary, Page } from '@core/api/models';

/** Page size used when the URL doesn't say otherwise (matches the backend default). */
export const DEFAULT_PAGE_SIZE = 12;

/**
 * Starting filter. `from` is left out on purpose: the backend then shows upcoming events, which is also
 * the cache-friendly request (P1-08: no date in the Redis key) and avoids time-zone questions about "today".
 */
export const DEFAULT_FILTER: EventsFilter = { page: 0, size: DEFAULT_PAGE_SIZE };

/** What the filter bar edits: city and date range (dates as `yyyy-MM-dd`). */
export interface FilterSelection {
  city?: string;
  from?: string;
  to?: string;
}

/** The filter values that live in the URL (`/events?city=Barcelona&page=2`). All strings, as in a URL. */
export interface EventsQueryParams {
  city?: string;
  from?: string;
  to?: string;
  page?: string;
}

/**
 * Owns the event browsing state: filters, page, results, loading and errors. Plain signals, no NgRx.
 *
 * `providedIn: 'root'`: one instance for the whole app, so the filter survives navigation
 * (open an event, press Back, and the city and page are still selected).
 */
@Injectable({ providedIn: 'root' })
export class EventStore {
  /**
   * The current query. Typed with the generated `EventsFilter`, so it follows the backend's query
   * parameters after `npm run gen:api`. Only the actions below change it.
   *
   * `equal: sameFilter`: setting an equivalent filter (e.g. the URL sync applying what is already there)
   * doesn't notify, so it doesn't send a second, identical request.
   */
  private readonly _filter = signal<EventsFilter>(DEFAULT_FILTER, { equal: sameFilter });
  readonly filter = this._filter.asReadonly();

  // ---------- resources: refetch automatically when the signals they read change ----------

  readonly eventsRes = httpResource<Page<EventSummary>>(() => eventsUrl(this._filter()));
  readonly citiesRes = httpResource<string[]>(() => citiesUrl());

  // ---------- derived state ----------

  /**
   * The page to show. While a new page loads, the resource's value is `undefined`; this keeps the
   * previous page instead, so the list doesn't flash empty on every filter change. On an error it's
   * cleared. (Reading `eventsRes.value()` in the error state would throw, hence `hasValue()`.)
   */
  private readonly shownPage = linkedSignal<
    { status: string; page: Page<EventSummary> | undefined },
    Page<EventSummary> | undefined
  >({
    source: () => ({
      status: this.eventsRes.status(),
      page: this.eventsRes.hasValue() ? this.eventsRes.value() : undefined,
    }),
    computation: ({ status, page }, previous) =>
      page ?? (status === 'loading' || status === 'reloading' ? previous?.value : undefined),
  });

  readonly events = computed(() => this.shownPage()?.content ?? []);
  readonly total = computed(() => this.shownPage()?.page.totalElements ?? 0);
  readonly totalPages = computed(() => this.shownPage()?.page.totalPages ?? 0);
  readonly loading = this.eventsRes.isLoading;
  readonly error = this.eventsRes.error;

  readonly cities = computed(() => (this.citiesRes.hasValue() ? this.citiesRes.value() : []));

  // ---------- actions: every filter change goes back to the first page ----------

  setCity(city: string | undefined): void {
    this._filter.update((filter) => ({ ...filter, city: blankToUndefined(city), page: 0 }));
  }

  /** Dates as `yyyy-MM-dd` (what the API expects). `to` is inclusive. */
  setDateRange(from: string | undefined, to: string | undefined): void {
    this._filter.update((filter) => ({
      ...filter,
      from: blankToUndefined(from),
      to: blankToUndefined(to),
      page: 0,
    }));
  }

  /** City and dates at once (the filter bar), back to page 0: one update, one request. */
  setFilters(selection: FilterSelection): void {
    this._filter.update((filter) => ({
      ...filter,
      city: blankToUndefined(selection.city),
      from: blankToUndefined(selection.from),
      to: blankToUndefined(selection.to),
      page: 0,
    }));
  }

  setPage(page: number): void {
    this._filter.update((filter) => ({ ...filter, page: validPage(page) }));
  }

  /** Back to the defaults (no city, no dates, first page). */
  reset(): void {
    this._filter.set(DEFAULT_FILTER);
  }

  /**
   * Replaces the filter with what the URL says, in one update (one request). Missing or invalid values
   * fall back to the defaults, so `?page=abc` shows page 0 instead of an error.
   */
  applyQueryParams(params: EventsQueryParams): void {
    this._filter.set({
      ...DEFAULT_FILTER,
      city: blankToUndefined(params.city),
      from: blankToUndefined(params.from),
      to: blankToUndefined(params.to),
      page: validPage(Number(params.page ?? 0)),
    });
  }
}

/**
 * The URL query parameters for a filter: defaults and empty values become `null`, which tells
 * `router.navigate` to remove them, so the URL stays short (`/events?city=Barcelona`).
 */
export function toQueryParams(
  filter: EventsFilter,
): Record<keyof EventsQueryParams, string | number | null> {
  return {
    city: filter.city ?? null,
    from: filter.from ?? null,
    to: filter.to ?? null,
    page: filter.page ? filter.page : null,
  };
}

function sameFilter(a: EventsFilter, b: EventsFilter): boolean {
  const keys = new Set([...Object.keys(a), ...Object.keys(b)] as (keyof EventsFilter)[]);
  return [...keys].every((key) => a[key] === b[key]);
}

function blankToUndefined(value: string | undefined): string | undefined {
  const trimmed = value?.trim();
  return trimmed ? trimmed : undefined;
}

function validPage(page: number): number {
  return Number.isInteger(page) && page > 0 ? page : 0;
}

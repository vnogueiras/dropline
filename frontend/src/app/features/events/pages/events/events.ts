import { Component, computed, effect, inject, input } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatPaginatorModule, type PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { ActivatedRoute, Router } from '@angular/router';
import { EventCard } from '@features/events/components/event-card/event-card';
import { EventFilters } from '@features/events/components/event-filters/event-filters';
import {
  DEFAULT_PAGE_SIZE,
  EventStore,
  type FilterSelection,
  toQueryParams,
} from './data/event.store';

/**
 * The event list page ("smart" component): owns the store and the URL, and passes plain data down to the
 * presentational EventFilters and EventCard components.
 *
 * Keeps the store's filter and the URL in sync, so `/events?city=Barcelona&page=2` can be
 * shared and survives a reload.
 *
 * The sync lives here, not in the root store: the store outlives this page, and an effect there would
 * also rewrite the URL of other pages (e.g. `/events/:id`).
 */
@Component({
  imports: [EventCard, EventFilters, MatButtonModule, MatPaginatorModule, MatProgressBarModule],
  selector: 'app-events',
  styleUrl: './events.css',
  templateUrl: './events.html',
})
export class Events {
  protected readonly store = inject(EventStore);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  // query parameters, bound by withComponentInputBinding() (undefined when absent)
  readonly city = input<string>();
  readonly from = input<string>();
  readonly to = input<string>();
  readonly page = input<string>();

  /** Set once the URL has been applied: until then, the store may still hold a previous visit's filter. */
  private urlApplied = false;

  constructor() {
    // URL → store: on load, and whenever the query changes (browser Back/Forward, a shared link)
    effect(() => {
      this.store.applyQueryParams({
        city: this.city(),
        from: this.from(),
        to: this.to(),
        page: this.page(),
      });
      this.urlApplied = true;
    });

    // store → URL: after every filter change (city picked, next page...)
    effect(() => {
      const queryParams = toQueryParams(this.store.filter());
      if (!this.urlApplied) return; // don't overwrite the incoming URL with an old filter

      // navigating to the URL we're already on is a no-op, so URL → store → URL doesn't loop
      void this.router.navigate([], {
        relativeTo: this.route,
        queryParams,
        queryParamsHandling: 'merge',
        replaceUrl: true, // no history entry per filter click
      });
    });
  }

  /** Six grey cards while the first page loads. */
  protected readonly placeholders = [1, 2, 3, 4, 5, 6];

  /**
   * Skeleton only on a load with nothing to show yet. When paging, the store keeps the previous page on
   * screen (dimmed) instead, so the grid doesn't jump.
   */
  protected readonly showSkeleton = computed(
    () => this.store.loading() && this.store.events().length === 0,
  );

  /** What the filter bar shows: the filter bar only knows city and dates, not paging. */
  protected readonly selection = computed<FilterSelection>(() => {
    const { city, from, to } = this.store.filter();
    return { city, from, to };
  });

  protected readonly pageSize = computed(() => this.store.filter().size ?? DEFAULT_PAGE_SIZE);

  protected onFilterChange(selection: FilterSelection): void {
    this.store.setFilters(selection);
  }

  protected onPage(event: PageEvent): void {
    this.store.setPage(event.pageIndex);
  }
}

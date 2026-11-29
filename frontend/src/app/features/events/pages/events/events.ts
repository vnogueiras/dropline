import { Component, effect, inject, input } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { EventStore, toQueryParams } from './data/event.store';

/**
 * The event list. Keeps the store's filter and the URL in sync, so `/events?city=Barcelona&page=2` can be
 * shared and survives a reload.
 *
 * The sync lives here, not in the root store: the store outlives this page, and an effect there would
 * also rewrite the URL of other pages (e.g. `/events/:id`).
 */
@Component({
  imports: [RouterLink],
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

  protected onCityChange(event: Event): void {
    const city = (event.target as HTMLSelectElement).value;
    this.store.setCity(city || undefined);
  }
}

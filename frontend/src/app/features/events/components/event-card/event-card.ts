import { DatePipe, formatDate, NgOptimizedImage } from '@angular/common';
import { Component, computed, inject, input, LOCALE_ID } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { EventStatus, EventSummary } from '@core/api/models';
import { formatPrice } from '@shared/format/format-price';

interface StatusBadge {
  label: string;
  /** Tailwind classes; light background + dark text keeps the contrast above WCAG AA. */
  classes: string;
}

/**
 * The badge per status. A `Record<EventStatus, …>` must have a key for every status: if the backend adds
 * one (and `npm run gen:api` updates the type), this stops compiling until you decide how to show it.
 * `null` = no badge.
 */
const BADGES: Record<EventStatus, StatusBadge | null> = {
  ON_SALE: { label: 'On sale', classes: 'bg-green-100 text-green-800' },
  SOLD_OUT: { label: 'Sold out', classes: 'bg-gray-200 text-gray-700' },
  PUBLISHED: { label: 'Coming soon', classes: 'bg-blue-100 text-blue-800' }, // or "Sale starts …", see below
  DRAFT: null, // never in the public list
  FINISHED: null,
};

/**
 * One event in the grid. Presentational ("dumb"): it only renders its input, no store, no router state.
 * The whole card is a single link, so it's keyboard-focusable and opens with Enter, middle-click, etc.
 */
@Component({
  selector: 'app-event-card',
  imports: [RouterLink, DatePipe, NgOptimizedImage],
  templateUrl: './event-card.html',
  styleUrl: './event-card.css',
})
export class EventCard {
  readonly event = input.required<EventSummary>();

  private readonly locale = inject(LOCALE_ID);

  /**
   * Recomputed only when the event input changes. A published event whose sale opens in the future shows
   * the date instead of "Coming soon".
   */
  protected readonly badge = computed<StatusBadge | null>(() => {
    const { status, saleStartsAt } = this.event();
    const badge = BADGES[status];
    if (status === 'PUBLISHED' && badge && saleStartsAt && new Date(saleStartsAt) > new Date()) {
      return { ...badge, label: `Sale starts ${formatDate(saleStartsAt, 'd MMM', this.locale)}` };
    }
    return badge;
  });

  /** "from € 50,00", or nothing when the event has no prices yet. */
  protected readonly fromPrice = computed(() => {
    const { minPriceCents, currency } = this.event();
    return minPriceCents === null || !currency
      ? null
      : `from ${formatPrice(minPriceCents, currency)}`;
  });
}

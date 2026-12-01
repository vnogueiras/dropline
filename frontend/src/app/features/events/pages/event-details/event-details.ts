import { DatePipe, NgOptimizedImage } from '@angular/common';
import { HttpErrorResponse, httpResource } from '@angular/common/http';
import { Component, computed, inject, input } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { eventUrl } from '@core/api/catalog-api';
import { skipErrorSnackbar } from '@core/api/error.interceptor';
import type { EventDetail, EventStatus } from '@core/api/models';
import { SaleCountdown } from '@features/events/components/sale-countdown/sale-countdown';
import { formatPrice } from '@shared/format/format-price';
import { EventStore, toQueryParams } from '../events/data/event.store';

interface StatusBanner {
  text: string;
  /** Material Symbols name */
  icon: string;
  classes: string;
}

/**
 * Banner per status. PUBLISHED has none: it shows the sale countdown instead. A Record must cover every
 * status, so a new backend status fails the build here until it's handled.
 */
const BANNERS: Record<EventStatus, StatusBanner | null> = {
  ON_SALE: {
    text: 'Tickets on sale',
    icon: 'confirmation_number',
    classes: 'bg-green-100 text-green-800',
  },
  SOLD_OUT: { text: 'Sold out', icon: 'block', classes: 'bg-gray-200 text-gray-800' },
  FINISHED: {
    text: 'This event has ended',
    icon: 'event_busy',
    classes: 'bg-gray-200 text-gray-800',
  },
  PUBLISHED: null,
  DRAFT: null,
};

/**
 * One event. Its data is local to this page (an httpResource here, not in the store): it's created with
 * the page and thrown away with it.
 */
@Component({
  imports: [
    RouterLink,
    NgOptimizedImage,
    DatePipe,
    MatTableModule,
    MatButtonModule,
    MatIconModule,
    SaleCountdown,
  ],
  selector: 'app-event-details',
  styleUrl: './event-details.css',
  templateUrl: './event-details.html',
})
export class EventDetails {
  /** From the route `events/:id`, bound by withComponentInputBinding(). */
  readonly id = input.required<string>();

  protected readonly timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;

  /** Columns of the tiers table, in display order (mat-table renders only the ones listed here). */
  protected readonly displayedColumns = ['name', 'price', 'seats'];

  private readonly store = inject(EventStore);

  protected readonly backQueryParams = computed(() => toQueryParams(this.store.filter()));
  /**
   * Refetches when the id changes (e.g. navigating from one event to another).
   * `skipErrorSnackbar()`: this page shows its own "not found" view instead of the global snackbar.
   */
  protected readonly eventRes = httpResource<EventDetail>(() => ({
    url: eventUrl(this.id()),
    context: skipErrorSnackbar(),
  }));

  protected readonly event = computed(() =>
    this.eventRes.hasValue() ? this.eventRes.value() : undefined,
  );

  protected readonly notFound = computed(() => {
    const error = this.eventRes.error();
    return error instanceof HttpErrorResponse && error.status === 404;
  });

  protected readonly formatPrice = formatPrice;

  protected readonly banner = computed(() => {
    const event = this.event();
    return event ? BANNERS[event.status] : null;
  });

  /**
   * Seat selection arrives in Phase 2 (seat holds), so the button is always disabled for now. Then it
   * becomes: on sale and not sold out.
   */
  protected readonly canChooseSeats = computed(() => false);

  /** The countdown hit zero: reload, the backend may report the event as on sale now. */
  protected onSaleStarted(): void {
    this.eventRes.reload();
  }
}

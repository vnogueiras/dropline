import { HttpErrorResponse, httpResource } from '@angular/common/http';
import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { eventUrl } from '@core/api/catalog-api';
import { skipErrorSnackbar } from '@core/api/error.interceptor';
import type { EventDetail } from '@core/api/models';
import { formatPrice } from '@shared/format/format-price';

/**
 * One event. Its data is local to this page (an httpResource here, not in the store): it's created with
 * the page and thrown away with it.
 */
@Component({
  imports: [RouterLink],
  selector: 'app-event-details',
  styleUrl: './event-details.css',
  templateUrl: './event-details.html',
})
export class EventDetails {
  /** From the route `events/:id`, bound by withComponentInputBinding(). */
  readonly id = input.required<string>();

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
}

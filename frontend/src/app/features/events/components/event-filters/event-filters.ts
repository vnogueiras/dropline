import { Component, computed, effect, input, output } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MatButtonModule } from '@angular/material/button';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import type { FilterSelection } from '../../pages/events/data/event.store';

/**
 * The filter bar: city and date range. Presentational ("dumb"): it shows the `filter` it receives and
 * emits `filterChange` with the full new selection; the page decides what to do with it (the store).
 *
 * Dates: the API wants `yyyy-MM-dd`, Material's datepicker works with `Date` objects. The conversion uses
 * the *local* calendar date on purpose (see toIsoDate).
 */
@Component({
  selector: 'app-event-filters',
  imports: [
    ReactiveFormsModule,
    MatFormFieldModule,
    MatSelectModule,
    MatDatepickerModule,
    MatButtonModule,
  ],
  // the datepicker needs a DateAdapter; the native one uses JS Date (no extra library)
  providers: [provideNativeDateAdapter()],
  templateUrl: './event-filters.html',
})
export class EventFilters {
  readonly cities = input.required<string[]>();
  readonly filter = input.required<FilterSelection>();
  readonly filterChange = output<FilterSelection>();

  /** Reactive Forms for the range picker: mat-date-range-input binds its two inputs to a FormGroup. */
  protected readonly dates = new FormGroup({
    start: new FormControl<Date | null>(null),
    end: new FormControl<Date | null>(null),
  });

  protected readonly hasFilters = computed(() => {
    const { city, from, to } = this.filter();
    return Boolean(city || from || to);
  });

  constructor() {
    // input → form: when the filter changes from outside (URL, "Clear filters"), show it in the picker.
    // emitEvent: false, so updating the form doesn't count as a user change.
    effect(() => {
      const { from, to } = this.filter();
      this.dates.setValue({ start: fromIsoDate(from), end: fromIsoDate(to) }, { emitEvent: false });
    });
  }

  protected onCityChange(city: string | null): void {
    this.filterChange.emit({ ...this.filter(), city: city ?? undefined });
  }

  /** Called when the picker closes or an end date is typed: only a complete (or empty) range is applied. */
  protected onDatesChange(): void {
    const { start, end } = this.dates.getRawValue();
    if (Boolean(start) !== Boolean(end)) return; // half a range: wait for the other date

    const from = toIsoDate(start);
    const to = toIsoDate(end);
    if (from === this.filter().from && to === this.filter().to) return; // nothing changed

    this.filterChange.emit({ ...this.filter(), from, to });
  }

  protected clearDates(): void {
    this.dates.setValue({ start: null, end: null }, { emitEvent: false });
    this.filterChange.emit({ ...this.filter(), from: undefined, to: undefined });
  }

  protected clearAll(): void {
    this.filterChange.emit({});
  }
}

/**
 * `Date` → `yyyy-MM-dd` using the local calendar date. Not `toISOString()`: that converts to UTC first, so
 * midnight on 1 December in Amsterdam (UTC+1) would become "2026-11-30".
 */
export function toIsoDate(date: Date | null): string | undefined {
  if (!date) return undefined;
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
}

/** `yyyy-MM-dd` → local midnight `Date` (`new Date('2026-12-01')` would be UTC midnight instead). */
export function fromIsoDate(value: string | undefined): Date | null {
  const match = value ? /^(\d{4})-(\d{2})-(\d{2})$/.exec(value) : null;
  return match ? new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3])) : null;
}

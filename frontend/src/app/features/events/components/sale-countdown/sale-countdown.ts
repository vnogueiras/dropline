import {
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

/**
 * "Sale starts in 02d 04h 13m 09s", ticking every second.
 *
 * Its own component on purpose: the app is zoneless, so a signal change only re-renders the templates that
 * read that signal. `now` is read here and nowhere else, so every tick updates this text and nothing else
 * on the page (the card's acceptance criterion). The same timer in the page component would re-check the
 * whole page every second.
 */
@Component({
  selector: 'app-sale-countdown',
  template: `
    @if (remaining() > 0) {
      <!-- role="timer": screen readers don't announce every tick (implicit aria-live="off") -->
      <p role="timer" class="text-lg font-medium tabular-nums">
        Sale starts in <span class="font-semibold">{{ label() }}</span>
      </p>
    }
  `,
})
export class SaleCountdown {
  /** ISO instant from the API, e.g. "2027-05-15T19:00:00Z". */
  readonly saleStartsAt = input.required<string>();

  /**
   * Emitted once when the countdown reaches zero (the page can reload the event: its status may change).
   * Not emitted when the sale had already started when the countdown was created.
   */
  readonly saleStarted = output<void>();

  /** The current time, as a signal so `remaining` recomputes when it changes. */
  private readonly now = signal(Date.now());

  /** Milliseconds until the sale starts; 0 once it has started. */
  protected readonly remaining = computed(() =>
    Math.max(0, Date.parse(this.saleStartsAt()) - this.now()),
  );

  protected readonly label = computed(() => formatRemaining(this.remaining()));

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    const stop = () => clearInterval(timer);

    // the timer must not outlive the component (navigating away would leak it otherwise)
    inject(DestroyRef).onDestroy(stop);

    // Emit only when the countdown *reaches* zero while it is shown, not when it starts at zero.
    // A sale that started before the page loaded (the event's status just hasn't changed yet) would
    // otherwise emit right away -> the page reloads the event -> a new countdown emits again -> an
    // endless request loop.
    let counting = false;
    let done = false;
    effect(() => {
      if (this.remaining() > 0) {
        counting = true;
        return;
      }
      if (!done) {
        done = true;
        stop(); // nothing left to count
        if (counting) {
          this.saleStarted.emit();
        }
      }
    });
  }
}

/** 186_789_000 ms → "02d 03h 53m 09s". Days are left out when there are none: "04h 13m 09s". */
export function formatRemaining(ms: number): string {
  const totalSeconds = Math.floor(Math.max(0, ms) / 1000);
  const days = Math.floor(totalSeconds / 86_400);
  const hours = Math.floor((totalSeconds % 86_400) / 3_600);
  const minutes = Math.floor((totalSeconds % 3_600) / 60);
  const seconds = totalSeconds % 60;

  const pad = (value: number) => String(value).padStart(2, '0');
  const time = `${pad(hours)}h ${pad(minutes)}m ${pad(seconds)}s`;
  return days > 0 ? `${pad(days)}d ${time}` : time;
}

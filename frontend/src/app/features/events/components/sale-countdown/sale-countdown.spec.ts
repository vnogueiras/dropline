import { ComponentFixture, TestBed } from '@angular/core/testing';
import { formatRemaining, SaleCountdown } from './sale-countdown';

const NOW = new Date('2026-12-01T10:00:00Z');

describe('SaleCountdown', () => {
  let fixture: ComponentFixture<SaleCountdown>;
  let started: number;

  beforeEach(() => {
    // fake timers also fake Date.now(), so "now" is fixed and setInterval only runs when we advance time
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
  });

  afterEach(() => vi.useRealTimers());

  function create(saleStartsAt: string): HTMLElement {
    fixture = TestBed.createComponent(SaleCountdown);
    fixture.componentRef.setInput('saleStartsAt', saleStartsAt);
    started = 0;
    fixture.componentInstance.saleStarted.subscribe(() => started++);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function advance(ms: number): void {
    vi.advanceTimersByTime(ms);
    fixture.detectChanges();
  }

  it('shows the time left until the sale', () => {
    const element = create('2026-12-03T14:13:09Z'); // 2 days, 4 h, 13 min, 9 s later

    expect(element.textContent).toContain('Sale starts in 02d 04h 13m 09s');
  });

  it('ticks every second', () => {
    const element = create('2026-12-01T10:01:00Z');

    advance(1000);
    expect(element.textContent).toContain('00h 00m 59s');

    advance(1000);
    expect(element.textContent).toContain('00h 00m 58s');
  });

  it('disappears and emits once when the sale starts', () => {
    const element = create('2026-12-01T10:00:02Z');

    advance(2000);
    expect(element.querySelector('[role="timer"]')).toBeNull();
    expect(started).toBe(1);

    advance(5000);
    expect(started).toBe(1); // the timer stopped: no second event
  });

  it('shows nothing when the sale already started', () => {
    const element = create('2026-11-01T10:00:00Z');

    expect(element.querySelector('[role="timer"]')).toBeNull();
  });

  it('does not emit (and stops its timer) when the sale already started', () => {
    // the page reloads the event on saleStarted: emitting here would make the page reload forever
    // while the backend still reports the event as PUBLISHED
    create('2026-11-01T10:00:00Z');

    advance(5000);

    expect(started).toBe(0);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('stops the timer when the component is destroyed', () => {
    create('2026-12-02T10:00:00Z');
    expect(vi.getTimerCount()).toBe(1);

    fixture.destroy();

    expect(vi.getTimerCount()).toBe(0);
  });
});

describe('formatRemaining', () => {
  it.each([
    [0, '00h 00m 00s'],
    [999, '00h 00m 00s'],
    [61_000, '00h 01m 01s'],
    [3_600_000, '01h 00m 00s'],
    [86_400_000 + 3_723_000, '01d 01h 02m 03s'],
    [-5_000, '00h 00m 00s'],
  ])('%i ms → %s', (ms, expected) => {
    expect(formatRemaining(ms)).toBe(expected);
  });
});

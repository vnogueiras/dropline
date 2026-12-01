import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import type { EventDetail } from '@core/api/models';
import { EventStore } from '../events/data/event.store';
import { EventDetails } from './event-details';

const ID = '3f2c9e1a-5b7d-4c11-9a0e-2d8f6b4c1e77';

const concert: EventDetail = {
  id: ID,
  title: 'Electronic Nights',
  description: 'Experience Electronic Nights at Ziggo Dome.',
  imageUrl: '/images/events/electronic-nights.jpg',
  startsAt: '2027-06-15T19:00:00Z',
  endsAt: '2027-06-15T22:00:00Z',
  saleStartsAt: '2027-05-16T19:00:00Z',
  status: 'ON_SALE',
  venue: { id: 'v1', name: 'Ziggo Dome', city: 'Amsterdam', timezone: 'Europe/Amsterdam' },
  priceTiers: [
    { id: 't1', name: 'Standard', priceCents: 5000, currency: 'EUR', seatCount: 100 },
    { id: 't2', name: 'Premium', priceCents: 8500, currency: 'EUR', seatCount: 40 },
    { id: 't3', name: 'VIP', priceCents: 12000, currency: 'EUR', seatCount: 20 },
  ],
  cheapestTier: 'Standard',
  priceRange: { min: 5000, max: 12000 },
  totalSeats: 160,
  sections: { Floor: 100, Balcony: 60 },
};

describe('EventDetails', () => {
  let fixture: ComponentFixture<EventDetails>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
      imports: [EventDetails],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => fixture?.destroy()); // stops the countdown's timer

  function create(): HTMLElement {
    fixture = TestBed.createComponent(EventDetails);
    fixture.componentRef.setInput('id', ID);
    // not whenStable(): the page's httpResource keeps a request open, so the app never becomes stable
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  /** Answers the detail request and lets Angular apply the response. */
  async function respond(body: object, status = 200): Promise<void> {
    TestBed.tick();
    const request = http.expectOne((req) => req.url === `/api/events/${ID}`);
    request.flush(body, { status, statusText: status === 200 ? 'OK' : 'Error' });
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
  }

  async function showEvent(event: EventDetail = concert): Promise<HTMLElement> {
    const page = create();
    await respond(event);
    return page;
  }

  it('should create', () => {
    create();
    expect(fixture.componentInstance).toBeTruthy();
  });

  // ---------- step 1: hero, description, date ----------

  it('shows title, venue and description', async () => {
    const page = await showEvent();

    expect(page.querySelector('h1')?.textContent).toContain('Electronic Nights');
    expect(page.textContent).toContain('Ziggo Dome · Amsterdam');
    expect(page.textContent).toContain('Experience Electronic Nights at Ziggo Dome.');
  });

  it('falls back when there is no description', async () => {
    const page = await showEvent({ ...concert, description: null });

    expect(page.textContent).toContain('No description available.');
  });

  it("shows the date as <time> with the user's time zone", async () => {
    const page = await showEvent();
    const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;

    expect(page.querySelector('time')?.getAttribute('datetime')).toBe(concert.startsAt);
    expect(page.textContent).toContain(`${timeZone} time`);
  });

  // ---------- step 2: tiers ----------

  it('lists every price tier with its formatted price and seats', async () => {
    const page = await showEvent();
    const rows = [...page.querySelectorAll('tr[mat-row]')].map((row) =>
      [...row.querySelectorAll('td')].map((cell) => cell.textContent?.replace(/\s/g, ' ').trim()),
    );

    expect(rows).toHaveLength(3);
    expect(rows[2]?.[0]).toBe('VIP');
    expect(rows[2]?.[1]).toMatch(/120[.,]00/);
    expect(rows[2]?.[2]).toBe('20');
  });

  // ---------- steps 3 + 4: countdown, banner, button ----------

  it('shows the countdown for a published event whose sale is still to come', async () => {
    const page = await showEvent({
      ...concert,
      status: 'PUBLISHED',
      saleStartsAt: '2099-01-01T10:00:00Z',
    });

    expect(page.querySelector('[role="timer"]')?.textContent).toContain('Sale starts in');
  });

  it('shows no countdown for an event already on sale', async () => {
    const page = await showEvent();

    expect(page.querySelector('[role="timer"]')).toBeNull();
    expect(page.textContent).toContain('Tickets on sale');
  });

  it('shows a sold-out banner', async () => {
    const page = await showEvent({ ...concert, status: 'SOLD_OUT' });

    expect(page.textContent).toContain('Sold out');
  });

  it('keeps "Choose seats" disabled until seat selection exists (Phase 2)', async () => {
    const page = await showEvent();
    const button = [...page.querySelectorAll('button')].find((b) =>
      b.textContent?.includes('Choose seats'),
    );

    expect(button?.disabled).toBe(true);
    expect(button?.getAttribute('aria-describedby')).toBe('choose-seats-hint');
  });

  // ---------- step 5: back link ----------

  it("links back to the list with the list's current filter", () => {
    // same root store instance the list page uses: set its filter before the page is created
    TestBed.inject(EventStore).setFilters({ city: 'Barcelona' });
    TestBed.inject(EventStore).setPage(1);

    const back = create().querySelector('a[href^="/events"]');

    expect(back?.getAttribute('href')).toBe('/events?city=Barcelona&page=1');
  });

  it('links back to the plain list when no filter is set', () => {
    const back = create().querySelector('a[href^="/events"]');

    expect(back?.getAttribute('href')).toBe('/events');
  });

  // ---------- errors ----------

  it('shows "Event not found" for a 404', async () => {
    const page = create();
    await respond({ status: 404, title: 'Event Not Found' }, 404);

    expect(page.querySelector('h1')?.textContent).toContain('Event not found');
    expect(page.querySelector('[role="alert"]')).toBeNull();
  });

  it('shows a generic error for other failures', async () => {
    const page = create();
    await respond({ status: 500, title: 'Internal Server Error' }, 500);

    expect(page.querySelector('[role="alert"]')?.textContent).toContain("Couldn't load this event");
  });
});

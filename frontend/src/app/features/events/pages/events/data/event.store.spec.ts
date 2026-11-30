import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  type TestRequest,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import type { EventSummary, Page } from '@core/api/models';
import { DEFAULT_FILTER, EventStore, toQueryParams } from './event.store';

const concert: EventSummary = {
  id: '3f2c9e1a-5b7d-4c11-9a0e-2d8f6b4c1e77',
  title: 'Electronic Nights',
  imageUrl: '/images/events/electronic-nights.jpg',
  startsAt: '2027-06-15T19:00:00Z',
  status: 'ON_SALE',
  venueName: 'Ziggo Dome',
  city: 'Amsterdam',
  saleStartsAt: '2027-05-15T19:00:00Z',
  minPriceCents: 5000,
  currency: 'EUR',
};

function pageOf(
  content: EventSummary[],
  number = 0,
  totalElements = content.length,
): Page<EventSummary> {
  return {
    content,
    page: { size: 12, number, totalElements, totalPages: Math.ceil(totalElements / 12) },
  };
}

describe('EventStore', () => {
  let store: EventStore;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    store = TestBed.inject(EventStore);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  /**
   * Lets the resources react: send pending requests / apply flushed responses.
   * Not `whenStable()`: an open HTTP request keeps the app "unstable", so it would wait forever.
   */
  async function settle(): Promise<void> {
    TestBed.tick();
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();
  }

  /** The (single) pending events request; fails if there are zero or several. */
  function eventsRequest(): TestRequest {
    return http.expectOne((req) => req.url === '/api/events');
  }

  /** Starts the store: answers the cities request and returns the first events request. */
  async function start(): Promise<TestRequest> {
    await settle();
    http.expectOne('/api/cities').flush(['Amsterdam', 'Barcelona']);
    return eventsRequest();
  }

  it('requests the first page with the default size and no filters', async () => {
    const req = await start();

    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('12');
    expect(req.request.params.has('city')).toBe(false);
    expect(req.request.params.has('from')).toBe(false);
    req.flush(pageOf([]));
  });

  it('exposes events, totals and cities after loading', async () => {
    (await start()).flush(pageOf([concert], 0, 30));
    await settle();

    expect(store.events()).toEqual([concert]);
    expect(store.total()).toBe(30);
    expect(store.totalPages()).toBe(3);
    expect(store.loading()).toBe(false);
    expect(store.cities()).toEqual(['Amsterdam', 'Barcelona']);
  });

  it('goes back to page 0 when the city changes, with exactly one request', async () => {
    (await start()).flush(pageOf([concert], 0, 30));

    store.setPage(2);
    await settle();
    const pageTwo = eventsRequest();
    expect(pageTwo.request.params.get('page')).toBe('2');
    pageTwo.flush(pageOf([concert], 2, 30));

    store.setCity('Barcelona');
    await settle();
    const byCity = eventsRequest(); // expectOne: a second request would fail here
    expect(byCity.request.params.get('city')).toBe('Barcelona');
    expect(byCity.request.params.get('page')).toBe('0');
    byCity.flush(pageOf([]));
  });

  it('resets the page when the date range changes', async () => {
    (await start()).flush(pageOf([concert], 0, 30));
    store.setPage(1);
    await settle();
    eventsRequest().flush(pageOf([concert], 1, 30));

    store.setDateRange('2026-12-01', '2026-12-31');
    await settle();
    const req = eventsRequest();
    expect(req.request.params.get('from')).toBe('2026-12-01');
    expect(req.request.params.get('to')).toBe('2026-12-31');
    expect(req.request.params.get('page')).toBe('0');
    req.flush(pageOf([]));
  });

  it('applies city and dates from the filter bar in one request, back on page 0', async () => {
    (await start()).flush(pageOf([concert], 0, 30));
    store.setPage(2);
    await settle();
    eventsRequest().flush(pageOf([concert], 2, 30));

    store.setFilters({ city: 'Budapest', from: '2026-12-01', to: '2026-12-31' });
    await settle();

    const req = eventsRequest();
    expect(req.request.params.get('city')).toBe('Budapest');
    expect(req.request.params.get('from')).toBe('2026-12-01');
    expect(req.request.params.get('to')).toBe('2026-12-31');
    expect(req.request.params.get('page')).toBe('0');
    req.flush(pageOf([]));
  });

  it('keeps showing the previous page while the next one loads', async () => {
    (await start()).flush(pageOf([concert], 0, 30));
    await settle();
    // signals are lazy: the "previous" page is the one that was last read (in the app, by the template)
    expect(store.events()).toEqual([concert]);

    store.setPage(1);
    await settle();

    expect(store.loading()).toBe(true);
    expect(store.events()).toEqual([concert]); // not an empty list while loading
    eventsRequest().flush(pageOf([], 1, 30));
    await settle();
    expect(store.events()).toEqual([]);
  });

  it('exposes the error and an empty list when loading fails', async () => {
    (await start()).flush(
      { status: 500, title: 'Internal Server Error' },
      { status: 500, statusText: 'Error' },
    );
    await settle();

    expect(store.error()).toBeDefined();
    expect(store.loading()).toBe(false);
    expect(store.events()).toEqual([]); // reading the list must not throw in the error state
    expect(store.total()).toBe(0);
  });

  it('does not send a request when the same filter is applied again', async () => {
    (await start()).flush(pageOf([concert]));

    store.applyQueryParams({}); // equals DEFAULT_FILTER
    await settle();

    http.expectNone((req) => req.url === '/api/events');
  });

  it('applies query params in one update and ignores an invalid page', async () => {
    (await start()).flush(pageOf([]));

    store.applyQueryParams({ city: ' Budapest ', page: 'abc' });
    await settle();

    const req = eventsRequest();
    expect(req.request.params.get('city')).toBe('Budapest');
    expect(req.request.params.get('page')).toBe('0');
    req.flush(pageOf([]));
  });

  it('restores a page from the query params', async () => {
    (await start()).flush(pageOf([]));

    store.applyQueryParams({ city: 'Budapest', page: '1' });
    await settle();

    expect(store.filter()).toEqual({ ...DEFAULT_FILTER, city: 'Budapest', page: 1 });
    eventsRequest().flush(pageOf([], 1, 20));
  });
});

describe('toQueryParams', () => {
  it('leaves defaults out of the URL', () => {
    expect(toQueryParams(DEFAULT_FILTER)).toEqual({ city: null, from: null, to: null, page: null });
  });

  it('puts the filter values in the URL', () => {
    expect(
      toQueryParams({ ...DEFAULT_FILTER, city: 'Barcelona', from: '2026-12-01', page: 2 }),
    ).toEqual({
      city: 'Barcelona',
      from: '2026-12-01',
      to: null,
      page: 2,
    });
  });
});

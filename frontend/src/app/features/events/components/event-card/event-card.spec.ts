import {
  ComponentFixture,
  DeferBlockBehavior,
  DeferBlockState,
  TestBed,
} from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import type { EventStatus, EventSummary } from '@core/api/models';
import { EventCard } from './event-card';

const concert: EventSummary = {
  id: '3f2c9e1a-5b7d-4c11-9a0e-2d8f6b4c1e77',
  title: 'Electronic Nights',
  imageUrl: '/images/events/electronic-nights.jpg',
  startsAt: '2027-06-15T19:00:00Z',
  status: 'ON_SALE',
  venueName: 'Ziggo Dome',
  city: 'Amsterdam',
  saleStartsAt: '2020-05-15T19:00:00Z', // in the past: a published event shows "Coming soon"
  minPriceCents: 5000,
  currency: 'EUR',
};

describe('EventCard', () => {
  let fixture: ComponentFixture<EventCard>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EventCard],
      providers: [provideRouter([])],
      // @defer (on viewport) needs IntersectionObserver, which jsdom doesn't have: keep the image deferred
      deferBlockBehavior: DeferBlockBehavior.Manual,
    });
    fixture = TestBed.createComponent(EventCard);
  });

  function render(event: EventSummary): HTMLElement {
    fixture.componentRef.setInput('event', event);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows title, venue and city', () => {
    const card = render(concert);

    expect(card.querySelector('h2')?.textContent).toContain('Electronic Nights');
    expect(card.textContent).toContain('Ziggo Dome · Amsterdam');
  });

  it('is one link to the detail page', () => {
    const link = render(concert).querySelector('a');

    expect(link?.getAttribute('href')).toBe(`/events/${concert.id}`);
  });

  it('marks up the date as a <time> with the ISO value', () => {
    const time = render(concert).querySelector('time');

    expect(time?.getAttribute('datetime')).toBe(concert.startsAt);
    expect(time?.textContent?.trim()).toMatch(/^\w{3} \d{1,2} \w{3}, \d{2}:\d{2}$/); // e.g. "Tue 15 Jun, 21:00"
  });

  it.each<[EventStatus, string, string]>([
    ['ON_SALE', 'On sale', 'bg-green-100'],
    ['SOLD_OUT', 'Sold out', 'bg-gray-200'],
    ['PUBLISHED', 'Coming soon', 'bg-blue-100'],
  ])('shows a badge for %s', (status, label, color) => {
    const badge = render({ ...concert, status }).querySelector('[data-testid="status-badge"]');

    expect(badge?.textContent).toContain(label);
    expect(badge?.classList).toContain(color);
  });

  it('shows the cheapest price', () => {
    // formatPrice uses the browser language: compare loosely (€ 50,00 / €50.00)
    expect(render(concert).textContent).toMatch(/from €\s?50[.,]00/);
  });

  it('shows no price when the event has no price tiers', () => {
    expect(render({ ...concert, minPriceCents: null, currency: null }).textContent).not.toContain(
      'from',
    );
  });

  it('shows when the sale starts for a published event', () => {
    const card = render({ ...concert, status: 'PUBLISHED', saleStartsAt: '2099-03-01T10:00:00Z' });

    expect(card.textContent).toContain('Sale starts 1 Mar');
  });

  it('says "Coming soon" when the sale date has passed or is unknown', () => {
    expect(render({ ...concert, status: 'PUBLISHED', saleStartsAt: null }).textContent).toContain(
      'Coming soon',
    );
  });

  it('shows no badge for a finished event', () => {
    expect(
      render({ ...concert, status: 'FINISHED' }).querySelector('[data-testid="status-badge"]'),
    ).toBeNull();
  });

  it('renders the image with an empty alt once it is in view', async () => {
    render(concert);
    const [imageBlock] = await fixture.getDeferBlocks();
    await imageBlock.render(DeferBlockState.Complete);

    const image = (fixture.nativeElement as HTMLElement).querySelector('img');
    expect(image?.getAttribute('alt')).toBe('');
  });

  it('renders no image without an imageUrl', () => {
    expect(render({ ...concert, imageUrl: null }).querySelector('img')).toBeNull();
  });
});

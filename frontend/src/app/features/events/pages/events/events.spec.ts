import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Events } from './events';

describe('Events', () => {
  let component: Events;
  let fixture: ComponentFixture<Events>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
      imports: [Events],
    }).compileComponents();

    fixture = TestBed.createComponent(Events);
    component = fixture.componentInstance;
    // not whenStable(): the page's httpResource keeps a request open, so the app never becomes stable
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  /** Answers the page's requests and lets Angular apply the responses. */
  async function respond(events: unknown[]): Promise<void> {
    const http = TestBed.inject(HttpTestingController);
    TestBed.tick();
    http.match('/api/cities').forEach((req) => req.flush(['Amsterdam']));
    http
      .match((req) => req.url === '/api/events')
      .forEach((req) =>
        req.flush({
          content: events,
          page: { size: 12, number: 0, totalElements: events.length, totalPages: 1 },
        }),
      );
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
  }

  it('shows 6 skeleton cards while the first page loads', () => {
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelectorAll('.animate-pulse')).toHaveLength(6);
  });

  it('shows the empty state with "Clear filters" when nothing matches', async () => {
    await respond([]);
    const page = fixture.nativeElement as HTMLElement;

    expect(page.textContent).toContain('No events match your filters.');
    expect(page.querySelectorAll('.animate-pulse')).toHaveLength(0);
  });
});

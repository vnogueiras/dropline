import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatButtonHarness } from '@angular/material/button/testing';
import { MatSelectHarness } from '@angular/material/select/testing';
import type { FilterSelection } from '../../pages/events/data/event.store';
import { EventFilters, fromIsoDate, toIsoDate } from './event-filters';

describe('EventFilters', () => {
  let fixture: ComponentFixture<EventFilters>;
  let emitted: FilterSelection[];

  function create(filter: FilterSelection): void {
    fixture = TestBed.createComponent(EventFilters);
    fixture.componentRef.setInput('cities', ['Amsterdam', 'Barcelona', 'Budapest']);
    fixture.componentRef.setInput('filter', filter);
    emitted = [];
    fixture.componentInstance.filterChange.subscribe((value) => emitted.push(value));
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [EventFilters] });
  });

  it('emits the chosen city and keeps the dates', async () => {
    create({ from: '2026-12-01', to: '2026-12-31' });
    const select = await TestbedHarnessEnvironment.loader(fixture).getHarness(MatSelectHarness);

    await select.open();
    await select.clickOptions({ text: 'Barcelona' });

    expect(emitted).toEqual([{ city: 'Barcelona', from: '2026-12-01', to: '2026-12-31' }]);
  });

  it('emits no city for "All cities"', async () => {
    create({ city: 'Barcelona' });
    const select = await TestbedHarnessEnvironment.loader(fixture).getHarness(MatSelectHarness);

    await select.open();
    await select.clickOptions({ text: 'All cities' });

    expect(emitted).toEqual([{ city: undefined }]);
  });

  it('shows "Clear filters" only when something is filtered', async () => {
    create({});
    const loader = TestbedHarnessEnvironment.loader(fixture);
    expect(
      await loader.getAllHarnesses(MatButtonHarness.with({ text: 'Clear filters' })),
    ).toHaveLength(0);

    fixture.componentRef.setInput('filter', { city: 'Budapest' });
    const clear = await loader.getHarness(MatButtonHarness.with({ text: 'Clear filters' }));
    await clear.click();

    expect(emitted).toEqual([{}]);
  });

  it('clears only the dates', async () => {
    create({ city: 'Amsterdam', from: '2026-12-01', to: '2026-12-31' });
    const clearDates = await TestbedHarnessEnvironment.loader(fixture).getHarness(
      MatButtonHarness.with({ text: 'Clear dates' }),
    );

    await clearDates.click();

    expect(emitted).toEqual([{ city: 'Amsterdam', from: undefined, to: undefined }]);
  });
});

describe('date conversion', () => {
  it('uses the local calendar date, not UTC', () => {
    // local midnight: toISOString() would shift this to the previous day east of UTC
    expect(toIsoDate(new Date(2026, 11, 1))).toBe('2026-12-01');
  });

  it('round-trips yyyy-MM-dd', () => {
    expect(toIsoDate(fromIsoDate('2027-02-28'))).toBe('2027-02-28');
  });

  it('handles empty and invalid values', () => {
    expect(toIsoDate(null)).toBeUndefined();
    expect(fromIsoDate(undefined)).toBeNull();
    expect(fromIsoDate('not-a-date')).toBeNull();
  });
});

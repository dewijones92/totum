import { describe, expect, it } from 'vitest';
import {
  addDays,
  addMonths,
  daysBetween,
  isMonthEnd,
  judgeManual,
  londonDay,
  londonDayOf,
} from '../src/index.ts';

describe('londonDay', () => {
  it('counts the hour after midnight in summer as the new day', () => {
    expect(londonDay(new Date('2026-07-01T22:59:59Z'))).toBe('2026-07-01');
    expect(londonDay(new Date('2026-07-01T23:00:00Z'))).toBe('2026-07-02');
  });

  it('is the UTC day in winter', () => {
    expect(londonDay(new Date('2026-12-31T23:59:59Z'))).toBe('2026-12-31');
    expect(londonDay(new Date('2027-01-01T00:00:00Z'))).toBe('2027-01-01');
  });

  it('switches at the clock change itself', () => {
    expect(londonDay(new Date('2026-03-28T23:30:00Z'))).toBe('2026-03-28');
    expect(londonDay(new Date('2026-03-29T23:30:00Z'))).toBe('2026-03-30');
    expect(londonDay(new Date('2026-10-24T23:30:00Z'))).toBe('2026-10-25');
    expect(londonDay(new Date('2026-10-25T23:30:00Z'))).toBe('2026-10-25');
  });
});

describe('londonDayOf', () => {
  it('reads an instant in any offset, and leaves a plain day or local time as it is', () => {
    expect(londonDayOf('2026-07-01T23:30:00.123Z')).toBe('2026-07-02');
    expect(londonDayOf('2026-07-02T01:30:00+03:00')).toBe('2026-07-01');
    expect(londonDayOf('2026-07-01')).toBe('2026-07-01');
    expect(londonDayOf('2026-07-01T23:30:00')).toBe('2026-07-01');
  });
});

describe('day arithmetic', () => {
  it('counts whole days across a clock change', () => {
    expect(addDays('2026-03-28', 2)).toBe('2026-03-30');
    expect(addDays('2026-01-01', -1)).toBe('2025-12-31');
    expect(daysBetween('2026-10-24', '2026-10-26')).toBe(2);
  });

  it('adds calendar months, stopping at the end of a short one', () => {
    expect(addMonths('2026-10-05', 1)).toBe('2026-11-05');
    expect(addMonths('2026-12-05', 1)).toBe('2027-01-05');
    expect(addMonths('2027-01-31', 1)).toBe('2027-02-28');
    expect(addMonths('2028-01-31', 1)).toBe('2028-02-29');
    expect(addMonths('2027-02-28', 1, 31)).toBe('2027-03-31');
    expect(addMonths('2028-02-29', 12)).toBe('2029-02-28');
  });

  it('knows the last day of a month', () => {
    expect(isMonthEnd('2026-02-28')).toBe(true);
    expect(isMonthEnd('2028-02-28')).toBe(false);
  });
});

describe('the age of a typed balance', () => {
  it('is counted in London days', () => {
    expect(judgeManual('2026-07-01', new Date('2026-07-11T23:30:00Z'), 10)).toEqual({
      state: 'warn',
      reasons: [{ code: 'manual-stale', days: 11 }],
    });
  });
});

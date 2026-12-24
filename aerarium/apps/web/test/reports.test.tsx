import type { WeeklyReport } from '@aerarium/shared';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { ReportsPage } from '../src/reports/ReportsPage.tsx';
import { strings } from '../src/strings.ts';
import { fakeServer } from './fake-server.ts';

const report: WeeklyReport = {
  weekStart: '2026-10-26',
  weekEnd: '2026-11-01',
  netWorthStart: null,
  netWorthEnd: null,
  netWorthChange: null,
  income: 0,
  spending: 3_500,
  saved: -3_500,
  interest: 0,
  markets: 0,
  debtPaidDown: 0,
  unexplained: null,
  usualWeeklySpending: null,
  topCategories: [],
  yearToDateChange: null,
  projection12Months: null,
  savingsRatePercent: null,
  taxYearStart: '2026-04-06',
  interestOutsideIsaThisTaxYear: 0,
  personalSavingsAllowance: 100_000,
};
const note = strings.reports.updated('2026-11-04');

describe('a report that late spending changed', () => {
  it('says which day it was updated', async () => {
    fakeServer({ 'GET /api/reports': () => ({ body: [{ ...report, updatedOn: '2026-11-04' }] }) });
    render(<ReportsPage />);
    expect(await screen.findByText(note)).toBeVisible();
  });

  it('has no such note when nothing changed', async () => {
    fakeServer({ 'GET /api/reports': () => ({ body: [report] }) });
    render(<ReportsPage />);
    expect(await screen.findByTestId('report')).toBeVisible();
    expect(screen.queryByText(note)).toBeNull();
  });
});

import type { Dashboard, HealthReport } from '@aerarium/shared';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from '../src/App.tsx';
import { ConnectionsPage } from '../src/connections/ConnectionsPage.tsx';
import { DashboardPage } from '../src/dashboard/DashboardPage.tsx';
import { RemindersPage } from '../src/reminders/RemindersPage.tsx';
import { ReportsPage } from '../src/reports/ReportsPage.tsx';
import { strings } from '../src/strings.ts';
import { broken, fakeServer } from './fake-server.ts';

const nothing = () => undefined;

const healthy = (): HealthReport => ({
  overall: 'ok',
  sources: [],
  manual: [],
  app: {
    state: 'ok',
    reasons: [{ code: 'healthy' }],
    version: 't',
    schedulerLastTickAt: null,
    databaseBytes: 0,
    lastSnapshotDay: null,
  },
});

const worth = (household: number) => ({
  netWorth: {
    household,
    yours: household,
    assets: household,
    liabilities: 0,
    counted: 1,
    leftOut: [],
  } as unknown as Dashboard['netWorth'],
  accounts: [],
  history: [],
});

const noNudges = {
  reminders: [],
  isa: {
    taxYearStart: '2026-04-06',
    taxYearEnd: '2027-04-05',
    allowanceMinor: 2_000_000,
    cashCapMinor: null,
    usedMinor: 0,
    cashUsedMinor: 0,
    leftMinor: 2_000_000,
    daysLeft: 100,
    detected: [],
    manual: [],
  },
};

beforeEach(() => {
  window.history.pushState(null, '', '/');
});

describe('when Aerarium cannot be reached', () => {
  it('says so in red on the page, and stops once it answers again', async () => {
    const server = fakeServer({
      'GET /api/health': broken('HTTP 502 from the gate'),
      'GET /api/dashboard': () => ({ body: worth(12_300) }),
      'GET /api/nudges': () => ({ body: noNudges }),
    });
    render(<App />);
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent(strings.health.unreachable);
    expect(alert).toHaveTextContent('HTTP 502 from the gate');

    server.set('GET /api/health', () => ({ body: healthy() }));
    fireEvent.click(screen.getByRole('button', { name: strings.common.retry }));
    await waitFor(() => {
      expect(screen.queryByRole('alert')).toBeNull();
    });
  });
});

describe('the overview', () => {
  it('is read again each time health is, and keeps its numbers if that fails', async () => {
    const server = fakeServer({
      'GET /api/dashboard': () => ({ body: worth(12_300) }),
      'GET /api/nudges': () => ({ body: noNudges }),
    });
    const { rerender } = render(<DashboardPage health={healthy()} />);
    expect(await screen.findByTestId('net-worth')).toHaveTextContent('£123.00');

    server.set('GET /api/dashboard', () => ({ body: worth(45_600) }));
    rerender(<DashboardPage health={healthy()} />);
    await waitFor(() => {
      expect(screen.getByTestId('net-worth')).toHaveTextContent('£456.00');
    });

    server.set('GET /api/dashboard', broken('it fell over'));
    rerender(<DashboardPage health={healthy()} />);
    expect(await screen.findByText(strings.common.error('it fell over'))).toBeVisible();
    expect(screen.getByTestId('net-worth')).toHaveTextContent('£456.00');
  });
});

describe('an action or page that fails', () => {
  it('says so when Reminders cannot load', async () => {
    fakeServer({
      'GET /api/nudges': broken('no reminders'),
      'GET /api/key-dates': () => ({ body: [] }),
    });
    render(<RemindersPage />);
    expect(await screen.findByText(strings.common.error('no reminders'))).toBeVisible();
  });

  it('says so when a report cannot be made', async () => {
    fakeServer({
      'GET /api/reports': () => ({ body: [] }),
      'POST /api/reports/run': broken('no report'),
    });
    render(<ReportsPage />);
    fireEvent.click(screen.getByRole('button', { name: strings.reports.makeNow }));
    expect(await screen.findByText(strings.common.error('no report'))).toBeVisible();
  });

  const connections = {
    'GET /api/connections': () => ({
      body: [
        {
          id: 'c1',
          kind: 'fake',
          label: 'Example Bank',
          consentExpiresAt: null,
          lastRun: null,
          lastOkAt: null,
        },
      ],
    }),
    'GET /api/eb/status': () => ({ body: { configured: false } }),
    'GET /api/monzo/status': () => ({
      body: { available: false, configured: false, redirectUrl: null },
    }),
  };

  it('says so when Disconnect fails', async () => {
    vi.stubGlobal('confirm', () => true);
    fakeServer({ ...connections, 'DELETE /api/connections/c1': broken('still there') });
    render(<ConnectionsPage onChange={nothing} />);
    fireEvent.click(await screen.findByRole('button', { name: strings.connections.remove }));
    expect(await screen.findByText(strings.common.error('still there'))).toBeVisible();
  });

  it('says so when the sync after approving Monzo cannot start, and lets you press again', async () => {
    window.history.pushState(null, '', '/connections?connected=Monzo&approve=monzo&id=m1');
    fakeServer({ ...connections, 'POST /api/connections/m1/sync': broken('not now') });
    render(<ConnectionsPage onChange={nothing} />);
    const approved = { name: strings.connections.monzoApproved };
    fireEvent.click(screen.getByRole('button', approved));
    expect(await screen.findByText(strings.common.error('not now'))).toBeVisible();
    expect(screen.getByRole('button', approved)).toBeEnabled();
  });
});

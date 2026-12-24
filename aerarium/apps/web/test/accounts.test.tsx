import { addDays, londonDay } from '@aerarium/shared';
import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AccountsPage } from '../src/accounts/AccountsPage.tsx';
import { strings } from '../src/strings.ts';
import { fakeServer } from './fake-server.ts';

const nothing = () => undefined;

describe('typing in a balance', () => {
  it('refuses a date after today, before anything is sent', async () => {
    const server = fakeServer({ 'GET /api/accounts': () => ({ body: [] }) });
    render(<AccountsPage onChange={nothing} />);
    const asOf = screen.getByLabelText(strings.accounts.asOf);
    expect(asOf).toHaveAttribute('max', londonDay(new Date()));
    fireEvent.change(screen.getByLabelText(strings.accounts.name), {
      target: { value: 'Example savings' },
    });
    fireEvent.change(screen.getByLabelText(strings.accounts.balance), { target: { value: '10' } });
    fireEvent.change(asOf, { target: { value: addDays(londonDay(new Date()), 1) } });
    fireEvent.submit(asOf.closest('form')!);
    expect(await screen.findByText(strings.accounts.futureDate)).toBeVisible();
    expect(server.calls.map((c) => c.method)).toEqual(['GET']);
  });
});

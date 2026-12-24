import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { strings } from '../src/strings.ts';
import { TransactionsPage } from '../src/transactions/TransactionsPage.tsx';
import { fakeServer } from './fake-server.ts';

describe('searching transactions', () => {
  it('asks the server once for a word, not once for every letter', async () => {
    const server = fakeServer({
      'GET /api/accounts': () => ({ body: [] }),
      'GET /api/transactions': () => ({ body: [] }),
    });
    render(<TransactionsPage />);
    const box = screen.getByLabelText(strings.transactions.search);
    for (const value of ['e', 'en', 'ene', 'ener', 'energ', 'energy'])
      fireEvent.change(box, { target: { value } });
    const searches = () => server.calls.filter((c) => c.path.includes('q='));
    await waitFor(() => {
      expect(searches()).toHaveLength(1);
    });
    expect(searches()[0]!.path).toContain('q=energy');
  });
});

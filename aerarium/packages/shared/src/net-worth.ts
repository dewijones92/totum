import { LIABILITY_KINDS, type Account, type LeftOutReason } from './domain.ts';
import { minor, money, type Minor, type Money } from './money.ts';

export interface NetWorth {
  household: Minor;
  yours: Minor;
  assets: Minor;
  liabilities: Minor;
  counted: number;
  leftOut: { accountId: string; reason: LeftOutReason }[];
}

export function signedBalance(account: Account): number {
  if (!account.balance) return 0;
  const v = account.balance.minor;
  return LIABILITY_KINDS.has(account.kind) ? -Math.abs(v) : v;
}

export function displayBalance(account: Account): Money | null {
  if (!account.balance) return null;
  return money(signedBalance(account), account.balance.currency);
}

export function leftOutReason(account: Account, currency = 'GBP'): LeftOutReason | null {
  if (!account.includeInNetWorth) return 'excluded';
  if (account.missingSince !== null) return 'missing';
  if (!account.balance) return 'no-balance';
  if (account.balance.currency !== currency) return 'other-currency';
  return null;
}

export function computeNetWorth(accounts: readonly Account[], currency = 'GBP'): NetWorth {
  let household = 0;
  let yours = 0;
  let assets = 0;
  let liabilities = 0;
  let counted = 0;
  const leftOut: NetWorth['leftOut'] = [];
  for (const a of accounts) {
    const reason = leftOutReason(a, currency);
    if (reason) {
      leftOut.push({ accountId: a.id, reason });
      continue;
    }
    const v = signedBalance(a);
    counted++;
    household += v;
    yours += a.owner === 'joint' ? Math.round(v / 2) : v;
    if (v >= 0) assets += v;
    else liabilities += v;
  }
  return {
    household: minor(household),
    yours: minor(yours),
    assets: minor(assets),
    liabilities: minor(liabilities),
    counted,
    leftOut,
  };
}

import { vi } from 'vitest';

export interface Call {
  method: string;
  path: string;
}

type Answer = () => { status?: number; body?: unknown };

export function fakeServer(answers: Record<string, Answer>) {
  const calls: Call[] = [];
  vi.stubGlobal('fetch', (path: string, init: RequestInit = {}) => {
    const method = init.method ?? 'GET';
    calls.push({ method, path });
    const answer = answers[`${method} ${path.split('?')[0] ?? path}`];
    if (!answer) return Promise.reject(new TypeError(`no answer for ${method} ${path}`));
    const { status = 200, body } = answer();
    return Promise.resolve(
      new Response(body === undefined ? null : JSON.stringify(body), { status }),
    );
  });
  return { calls, set: (key: string, answer: Answer) => (answers[key] = answer) };
}

export const broken = (error: string) => () => ({ status: 500, body: { error } });
